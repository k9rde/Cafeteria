package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CafeteriaDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.model.CurrencyOption
import com.example.data.model.TableStatus
import com.example.data.model.formatPrice
import com.example.data.repository.CafeteriaRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: CafeteriaDatabase
    private lateinit var repository: CafeteriaRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, CafeteriaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = CafeteriaRepository(db.cafeDao(), SettingsDataStore(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `app name matches Cafeteria Arabic title`() {
        val appName = context.getString(R.string.app_name)
        assertEquals("كافتيريا", appName)
    }

    @Test
    fun `initial seeding populates tables categories and menu items`() = runTest {
        repository.ensureSeeded()
        val tables = repository.tablesFlow.first()
        val categories = repository.categoriesFlow.first()
        val items = repository.menuItemsFlow.first()

        assertEquals(12, tables.size)
        assertEquals(4, categories.size)
        assertTrue(items.size >= 20)
    }

    @Test
    fun `order addition transfer and checkout flow updates daily summary`() = runTest {
        repository.ensureSeeded()
        val tables = repository.tablesFlow.first()
        val menuItems = repository.menuItemsFlow.first()
        val table1 = tables[0]
        val table2 = tables[1]
        val shisha = menuItems.first()

        // Add item to table 1
        repository.addMenuItemToTable(table1.id, shisha)
        repository.addMenuItemToTable(table1.id, shisha)

        var updatedTables = repository.tablesFlow.first()
        assertEquals(TableStatus.OCCUPIED, updatedTables.first { it.id == table1.id }.statusEnum)

        // Transfer from table 1 to table 2
        val transferred = repository.transferTable(table1.id, table2.id)
        assertTrue(transferred)

        updatedTables = repository.tablesFlow.first()
        assertEquals(TableStatus.AVAILABLE, updatedTables.first { it.id == table1.id }.statusEnum)
        assertEquals(TableStatus.OCCUPIED, updatedTables.first { it.id == table2.id }.statusEnum)

        // Checkout table 2
        val checkedOut = repository.checkoutAndClearTable(table2.id)
        assertTrue(checkedOut)

        updatedTables = repository.tablesFlow.first()
        assertEquals(TableStatus.AVAILABLE, updatedTables.first { it.id == table2.id }.statusEnum)

        val sales = repository.closedSalesFlow.first()
        assertEquals(1, sales.size)
        assertEquals(shisha.price * 2, sales.first().grandTotal, 0.01)

        // Reset shift
        repository.resetDailyShift()
        assertEquals(0, repository.closedSalesFlow.first().size)
    }

    @Test
    fun `currency formatting formats IQD and USD properly`() {
        assertEquals("6,000 د.ع", formatPrice(6000.0, CurrencyOption.IQD))
        assertEquals("$12.50", formatPrice(12.5, CurrencyOption.USD))
    }

    @Test
    fun `adding table after deletion avoids duplicate names and formats decimal discounts`() = runTest {
        repository.ensureSeeded()
        val initialTables = repository.tablesFlow.first()
        val table3 = initialTables.first { it.name == "ميز 3" }

        repository.deleteTable(table3.id)
        repository.addTable()

        val afterAdd = repository.tablesFlow.first()
        assertEquals(12, afterAdd.size)
        assertEquals(12, afterAdd.map { it.name }.distinct().size)
        assertTrue(afterAdd.any { it.name == "ميز 3" })
        assertEquals("10", com.example.data.model.formatDiscountPercent(10.0))
        assertEquals("12.5", com.example.data.model.formatDiscountPercent(12.5))
    }

    @Test
    fun `semantic version comparison detects updates even when versionCode matches`() {
        val manager = com.example.data.updater.AppUpdateManager
        assertTrue(manager.isNewerVersion(remoteCode = 2, remoteName = "1.1.1", localCode = 2, localName = "1.1.0"))
        assertTrue(manager.isNewerVersion(remoteCode = 0, remoteName = "v1.2.0", localCode = 2, localName = "1.1.0"))
        assertTrue(!manager.isNewerVersion(remoteCode = 2, remoteName = "1.1.0", localCode = 2, localName = "1.1.0"))
        assertTrue(!manager.isNewerVersion(remoteCode = 1, remoteName = "1.0.9", localCode = 2, localName = "1.1.0"))

        val bustedUrl = manager.appendCacheBustParam("https://k9rde.github.io/Cafeteria/version.json", 123456L)
        assertEquals("https://k9rde.github.io/Cafeteria/version.json?t=123456", bustedUrl)
    }

    @Test
    fun `json and csv backup export and import preserve tables orders with notes and sales`() = runTest {
        repository.ensureSeeded()
        val table1 = repository.tablesFlow.first().first()
        val menuItem = repository.menuItemsFlow.first().first()
        repository.addMenuItemToTable(table1.id, menuItem)
        val orderItem = repository.allOrderItemsFlow.first().first()
        repository.updateOrderItemNote(orderItem.id, "بدون سكر, مع نعناع \"زيادة\"")

        val jsonBackup = repository.exportBackupJson()
        val csvBackup = repository.exportBackupCsv()

        // Wipe sales/tables via reset or mutate, then restore from JSON and CSV
        repository.checkoutAndClearTable(table1.id)
        assertEquals(0, repository.allOrderItemsFlow.first().size)

        val jsonResult = repository.importBackupJson(jsonBackup)
        assertTrue(jsonResult.isSuccess)
        val restoredJsonOrders = repository.allOrderItemsFlow.first()
        assertEquals(1, restoredJsonOrders.size)
        assertEquals("بدون سكر, مع نعناع \"زيادة\"", restoredJsonOrders.first().note)

        repository.checkoutAndClearTable(table1.id)
        val csvResult = repository.importBackupCsv(csvBackup)
        assertTrue(csvResult.isSuccess)
        val restoredCsvOrders = repository.allOrderItemsFlow.first()
        assertEquals(1, restoredCsvOrders.size)
        assertEquals("بدون سكر, مع نعناع \"زيادة\"", restoredCsvOrders.first().note)
    }

    @Test
    fun `autoCheckUpdates setting persists toggling`() = runTest {
        assertTrue(repository.settingsFlow.first().autoCheckUpdates)
        repository.updateAutoCheckUpdates(false)
        assertTrue(!repository.settingsFlow.first().autoCheckUpdates)
        repository.updateAutoCheckUpdates(true)
        assertTrue(repository.settingsFlow.first().autoCheckUpdates)
    }

    @Test
    fun `reserved table stores customer name preserves on transfer clears on cancel or checkout and backs up`() = runTest {
        repository.ensureSeeded()
        val tables = repository.tablesFlow.first()
        val table1 = tables[0]
        val table2 = tables[1]
        val item = repository.menuItemsFlow.first().first()

        // Reserve table with customer name
        repository.reserveTable(table1.id, "  أبو علي  ")
        var updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        assertEquals(TableStatus.RESERVED, updated1.statusEnum)
        assertEquals("أبو علي", updated1.reservedForName)

        // JSON and CSV backup preserve reservedForName
        val jsonBackup = repository.exportBackupJson()
        val csvBackup = repository.exportBackupCsv()

        // Cancel reservation back to AVAILABLE clears name
        repository.cancelReservation(table1.id)
        updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        assertEquals(TableStatus.AVAILABLE, updated1.statusEnum)
        assertEquals("", updated1.reservedForName)

        // Restore from JSON and CSV restores reservedForName
        assertTrue(repository.importBackupJson(jsonBackup).isSuccess)
        updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        assertEquals(TableStatus.RESERVED, updated1.statusEnum)
        assertEquals("أبو علي", updated1.reservedForName)

        repository.cancelReservation(table1.id)
        assertTrue(repository.importBackupCsv(csvBackup).isSuccess)
        updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        assertEquals(TableStatus.RESERVED, updated1.statusEnum)
        assertEquals("أبو علي", updated1.reservedForName)

        // Adding menu item moves table to OCCUPIED while keeping reservedForName
        repository.addMenuItemToTable(table1.id, item)
        updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        assertEquals(TableStatus.OCCUPIED, updated1.statusEnum)
        assertEquals("أبو علي", updated1.reservedForName)

        // Receipt includes customer name
        val orderItems = repository.allOrderItemsFlow.first().filter { it.tableId == table1.id }
        val receipt = repository.buildReceiptText(updated1, orderItems, CurrencyOption.IQD)
        assertTrue(receipt.contains("باسم: أبو علي"))

        // Transferring table moves reservedForName to destination and clears source
        assertTrue(repository.transferTable(table1.id, table2.id))
        updated1 = repository.tablesFlow.first().first { it.id == table1.id }
        val updated2 = repository.tablesFlow.first().first { it.id == table2.id }
        assertEquals("", updated1.reservedForName)
        assertEquals("أبو علي", updated2.reservedForName)

        // Checkout clears reservedForName
        assertTrue(repository.checkoutAndClearTable(table2.id))
        val cleared2 = repository.tablesFlow.first().first { it.id == table2.id }
        assertEquals(TableStatus.AVAILABLE, cleared2.statusEnum)
        assertEquals("", cleared2.reservedForName)
    }

    @Test
    fun `app update manager singleton retains postponed update state across calls`() {
        val m1 = com.example.data.updater.AppUpdateManager.getInstance(context)
        val m2 = com.example.data.updater.AppUpdateManager.getInstance(context)
        assertTrue(m1 === m2)

        // Calling postponeUpdate on Idle keeps state clean and dialog hidden
        m1.postponeUpdate()
        assertTrue(!m1.isDialogVisible.value)
        assertTrue(m1.extractJarSignerDigests(java.io.File(context.cacheDir, "nonexistent.apk")).isEmpty())
    }
}
