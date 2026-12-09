package com.example.data.backup

import com.example.data.local.CafeTableEntity
import com.example.data.local.ClosedSaleEntity
import com.example.data.local.MenuCategoryEntity
import com.example.data.local.MenuItemEntity
import com.example.data.local.OrderItemEntity
import com.example.data.local.SoldItemLogEntity
import com.example.data.model.TableStatus
import org.json.JSONArray
import org.json.JSONObject

data class CafeBackupSnapshot(
    val tables: List<CafeTableEntity>,
    val categories: List<MenuCategoryEntity>,
    val menuItems: List<MenuItemEntity>,
    val orderItems: List<OrderItemEntity>,
    val closedSales: List<ClosedSaleEntity>,
    val soldItemLogs: List<SoldItemLogEntity>
) {
    val totalRecordCount: Int
        get() = tables.size + categories.size + menuItems.size + orderItems.size + closedSales.size + soldItemLogs.size
}

object BackupManager {

    private const val BACKUP_FORMAT = "cafeteria_pos_backup_v1"

    fun encodeJson(snapshot: CafeBackupSnapshot): String {
        val root = JSONObject().apply {
            put("format", BACKUP_FORMAT)
            put("exportedAtMillis", System.currentTimeMillis())

            put("tables", JSONArray().apply {
                snapshot.tables.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                        put("sortOrder", t.sortOrder)
                        put("status", t.status)
                        if (t.occupiedSinceMillis != null) put("occupiedSinceMillis", t.occupiedSinceMillis)
                        put("discountPercent", t.discountPercent)
                        put("serviceCharge", t.serviceCharge)
                        put("reservedForName", t.reservedForName)
                    })
                }
            })

            put("categories", JSONArray().apply {
                snapshot.categories.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("iconKey", c.iconKey)
                        put("colorHex", c.colorHex)
                        put("sortOrder", c.sortOrder)
                    })
                }
            })

            put("menuItems", JSONArray().apply {
                snapshot.menuItems.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("categoryId", m.categoryId)
                        put("name", m.name)
                        put("price", m.price)
                        put("iconKey", m.iconKey)
                        put("isAvailable", m.isAvailable)
                    })
                }
            })

            put("orderItems", JSONArray().apply {
                snapshot.orderItems.forEach { o ->
                    put(JSONObject().apply {
                        put("id", o.id)
                        put("tableId", o.tableId)
                        put("menuItemId", o.menuItemId)
                        put("itemName", o.itemName)
                        put("categoryName", o.categoryName)
                        put("iconKey", o.iconKey)
                        put("unitPrice", o.unitPrice)
                        put("quantity", o.quantity)
                        put("note", o.note)
                    })
                }
            })

            put("closedSales", JSONArray().apply {
                snapshot.closedSales.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("tableName", s.tableName)
                        put("subtotal", s.subtotal)
                        put("discountAmount", s.discountAmount)
                        put("serviceCharge", s.serviceCharge)
                        put("grandTotal", s.grandTotal)
                        put("closedAtMillis", s.closedAtMillis)
                    })
                }
            })

            put("soldItemLogs", JSONArray().apply {
                snapshot.soldItemLogs.forEach { l ->
                    put(JSONObject().apply {
                        put("id", l.id)
                        put("saleId", l.saleId)
                        put("itemName", l.itemName)
                        put("categoryName", l.categoryName)
                        put("quantity", l.quantity)
                        put("lineTotal", l.lineTotal)
                        put("closedAtMillis", l.closedAtMillis)
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun decodeJson(rawJson: String): CafeBackupSnapshot {
        val json = JSONObject(rawJson.trim())
        val hasKnownKey = json.has("tables") || json.has("categories") || json.has("menuItems") ||
            json.has("closedSales") || json.optString("format") == BACKUP_FORMAT
        require(hasKnownKey) { "ملف JSON لا يحتوي على بنية نسخ احتياطي صالحة" }

        val tables = jsonArrayList(json.optJSONArray("tables")) { obj ->
            CafeTableEntity(
                id = obj.optInt("id", 0),
                name = obj.optString("name", "ميز").ifBlank { "ميز" },
                sortOrder = obj.optInt("sortOrder", 0),
                status = obj.optString("status", TableStatus.AVAILABLE.name),
                occupiedSinceMillis = if (obj.has("occupiedSinceMillis") && !obj.isNull("occupiedSinceMillis")) {
                    obj.optLong("occupiedSinceMillis")
                } else {
                    null
                },
                discountPercent = obj.optDouble("discountPercent", 0.0),
                serviceCharge = obj.optDouble("serviceCharge", 0.0),
                reservedForName = obj.optString("reservedForName", "")
            )
        }

        val categories = jsonArrayList(json.optJSONArray("categories")) { obj ->
            MenuCategoryEntity(
                id = obj.optInt("id", 0),
                name = obj.optString("name", "قسم").ifBlank { "قسم" },
                iconKey = obj.optString("iconKey", "sparkles"),
                colorHex = obj.optLong("colorHex", 0xFFFF9F0A),
                sortOrder = obj.optInt("sortOrder", 0)
            )
        }

        val menuItems = jsonArrayList(json.optJSONArray("menuItems")) { obj ->
            MenuItemEntity(
                id = obj.optInt("id", 0),
                categoryId = obj.optInt("categoryId", 0),
                name = obj.optString("name", "صنف").ifBlank { "صنف" },
                price = obj.optDouble("price", 0.0),
                iconKey = obj.optString("iconKey", "sparkles"),
                isAvailable = obj.optBoolean("isAvailable", true)
            )
        }

        val orderItems = jsonArrayList(json.optJSONArray("orderItems")) { obj ->
            OrderItemEntity(
                id = obj.optInt("id", 0),
                tableId = obj.optInt("tableId", 0),
                menuItemId = obj.optInt("menuItemId", 0),
                itemName = obj.optString("itemName", "صنف"),
                categoryName = obj.optString("categoryName", "أخرى"),
                iconKey = obj.optString("iconKey", "sparkles"),
                unitPrice = obj.optDouble("unitPrice", 0.0),
                quantity = obj.optInt("quantity", 1),
                note = obj.optString("note", "")
            )
        }

        val closedSales = jsonArrayList(json.optJSONArray("closedSales")) { obj ->
            ClosedSaleEntity(
                id = obj.optInt("id", 0),
                tableName = obj.optString("tableName", "ميز"),
                subtotal = obj.optDouble("subtotal", 0.0),
                discountAmount = obj.optDouble("discountAmount", 0.0),
                serviceCharge = obj.optDouble("serviceCharge", 0.0),
                grandTotal = obj.optDouble("grandTotal", 0.0),
                closedAtMillis = obj.optLong("closedAtMillis", System.currentTimeMillis())
            )
        }

        val soldItemLogs = jsonArrayList(json.optJSONArray("soldItemLogs")) { obj ->
            SoldItemLogEntity(
                id = obj.optInt("id", 0),
                saleId = obj.optInt("saleId", 0),
                itemName = obj.optString("itemName", "صنف"),
                categoryName = obj.optString("categoryName", "أخرى"),
                quantity = obj.optInt("quantity", 1),
                lineTotal = obj.optDouble("lineTotal", 0.0),
                closedAtMillis = obj.optLong("closedAtMillis", System.currentTimeMillis())
            )
        }

        return CafeBackupSnapshot(
            tables = tables,
            categories = categories,
            menuItems = menuItems,
            orderItems = orderItems,
            closedSales = closedSales,
            soldItemLogs = soldItemLogs
        )
    }

    fun encodeCsv(snapshot: CafeBackupSnapshot): String {
        return buildString {
            append('\uFEFF')
            appendLine("section,c1,c2,c3,c4,c5,c6,c7,c8,c9")
            snapshot.tables.forEach { t ->
                appendCsvRow("TABLE", t.id, t.name, t.sortOrder, t.status, t.occupiedSinceMillis ?: "", t.discountPercent, t.serviceCharge, t.reservedForName)
            }
            snapshot.categories.forEach { c ->
                appendCsvRow("CATEGORY", c.id, c.name, c.iconKey, c.colorHex, c.sortOrder)
            }
            snapshot.menuItems.forEach { m ->
                appendCsvRow("MENU_ITEM", m.id, m.categoryId, m.name, m.price, m.iconKey, m.isAvailable)
            }
            snapshot.orderItems.forEach { o ->
                appendCsvRow("ORDER_ITEM", o.id, o.tableId, o.menuItemId, o.itemName, o.categoryName, o.iconKey, o.unitPrice, o.quantity, o.note)
            }
            snapshot.closedSales.forEach { s ->
                appendCsvRow("CLOSED_SALE", s.id, s.tableName, s.subtotal, s.discountAmount, s.serviceCharge, s.grandTotal, s.closedAtMillis)
            }
            snapshot.soldItemLogs.forEach { l ->
                appendCsvRow("SOLD_ITEM_LOG", l.id, l.saleId, l.itemName, l.categoryName, l.quantity, l.lineTotal, l.closedAtMillis)
            }
        }
    }

    fun decodeCsv(rawCsv: String): CafeBackupSnapshot {
        val cleaned = rawCsv.removePrefix("\uFEFF")
        val rows = parseCsvRows(cleaned)
        require(rows.isNotEmpty()) { "ملف CSV فارغ" }

        val tables = mutableListOf<CafeTableEntity>()
        val categories = mutableListOf<MenuCategoryEntity>()
        val menuItems = mutableListOf<MenuItemEntity>()
        val orderItems = mutableListOf<OrderItemEntity>()
        val closedSales = mutableListOf<ClosedSaleEntity>()
        val soldItemLogs = mutableListOf<SoldItemLogEntity>()

        var recognizedRows = 0

        for (cols in rows) {
            if (cols.isEmpty()) continue
            val section = cols[0].trim()
            if (section == "section" || section.isBlank()) continue

            when (section) {
                "TABLE" -> if (cols.size >= 8) {
                    tables += CafeTableEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        name = cols[2].ifBlank { "ميز" },
                        sortOrder = cols[3].toIntOrNull() ?: 0,
                        status = cols[4].ifBlank { TableStatus.AVAILABLE.name },
                        occupiedSinceMillis = cols[5].toLongOrNull(),
                        discountPercent = cols[6].toDoubleOrNull() ?: 0.0,
                        serviceCharge = cols[7].toDoubleOrNull() ?: 0.0,
                        reservedForName = cols.getOrNull(8)?.trim() ?: ""
                    )
                    recognizedRows++
                }
                "CATEGORY" -> if (cols.size >= 6) {
                    categories += MenuCategoryEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        name = cols[2].ifBlank { "قسم" },
                        iconKey = cols[3].ifBlank { "sparkles" },
                        colorHex = cols[4].toLongOrNull() ?: 0xFFFF9F0A,
                        sortOrder = cols[5].toIntOrNull() ?: 0
                    )
                    recognizedRows++
                }
                "MENU_ITEM" -> if (cols.size >= 7) {
                    menuItems += MenuItemEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        categoryId = cols[2].toIntOrNull() ?: 0,
                        name = cols[3].ifBlank { "صنف" },
                        price = cols[4].toDoubleOrNull() ?: 0.0,
                        iconKey = cols[5].ifBlank { "sparkles" },
                        isAvailable = cols[6].toBooleanStrictOrNull() ?: true
                    )
                    recognizedRows++
                }
                "ORDER_ITEM" -> if (cols.size >= 10) {
                    orderItems += OrderItemEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        tableId = cols[2].toIntOrNull() ?: 0,
                        menuItemId = cols[3].toIntOrNull() ?: 0,
                        itemName = cols[4],
                        categoryName = cols[5],
                        iconKey = cols[6],
                        unitPrice = cols[7].toDoubleOrNull() ?: 0.0,
                        quantity = cols[8].toIntOrNull() ?: 1,
                        note = cols[9]
                    )
                    recognizedRows++
                }
                "CLOSED_SALE" -> if (cols.size >= 8) {
                    closedSales += ClosedSaleEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        tableName = cols[2],
                        subtotal = cols[3].toDoubleOrNull() ?: 0.0,
                        discountAmount = cols[4].toDoubleOrNull() ?: 0.0,
                        serviceCharge = cols[5].toDoubleOrNull() ?: 0.0,
                        grandTotal = cols[6].toDoubleOrNull() ?: 0.0,
                        closedAtMillis = cols[7].toLongOrNull() ?: System.currentTimeMillis()
                    )
                    recognizedRows++
                }
                "SOLD_ITEM_LOG" -> if (cols.size >= 8) {
                    soldItemLogs += SoldItemLogEntity(
                        id = cols[1].toIntOrNull() ?: 0,
                        saleId = cols[2].toIntOrNull() ?: 0,
                        itemName = cols[3],
                        categoryName = cols[4],
                        quantity = cols[5].toIntOrNull() ?: 1,
                        lineTotal = cols[6].toDoubleOrNull() ?: 0.0,
                        closedAtMillis = cols[7].toLongOrNull() ?: System.currentTimeMillis()
                    )
                    recognizedRows++
                }
            }
        }

        require(recognizedRows > 0) { "لم يتم العثور على سجلات صالحة داخل ملف CSV" }

        return CafeBackupSnapshot(
            tables = tables,
            categories = categories,
            menuItems = menuItems,
            orderItems = orderItems,
            closedSales = closedSales,
            soldItemLogs = soldItemLogs
        )
    }

    private fun StringBuilder.appendCsvRow(vararg fields: Any?) {
        fields.forEachIndexed { index, value ->
            if (index > 0) append(',')
            append(escapeCsvField(value?.toString().orEmpty()))
        }
        append('\n')
    }

    private fun escapeCsvField(raw: String): String {
        val needsQuotes = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotBlank() }) {
                            rows.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    '\r' -> Unit
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotBlank() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }

    private inline fun <T> jsonArrayList(array: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        return buildList(array.length()) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                add(mapper(obj))
            }
        }
    }
}
