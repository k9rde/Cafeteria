package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.updater.AppUpdateInfo
import com.example.data.updater.AppUpdateState
import com.example.ui.components.GlassCard
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.AmberGold
import com.example.ui.theme.StatusAvailableGreen
import com.example.ui.theme.StatusBillRed
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

private enum class UpdateDialogStep {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    NEEDS_PERMISSION,
    READY_TO_INSTALL,
    SIGNATURE_MISMATCH,
    ERROR
}

private fun AppUpdateState.toDialogStep(): UpdateDialogStep = when (this) {
    AppUpdateState.Idle -> UpdateDialogStep.IDLE
    AppUpdateState.Checking -> UpdateDialogStep.CHECKING
    AppUpdateState.UpToDate -> UpdateDialogStep.UP_TO_DATE
    is AppUpdateState.Available -> UpdateDialogStep.AVAILABLE
    is AppUpdateState.Downloading -> UpdateDialogStep.DOWNLOADING
    is AppUpdateState.NeedsInstallPermission -> UpdateDialogStep.NEEDS_PERMISSION
    is AppUpdateState.ReadyToInstall -> UpdateDialogStep.READY_TO_INSTALL
    is AppUpdateState.SignatureMismatch -> UpdateDialogStep.SIGNATURE_MISMATCH
    is AppUpdateState.Error -> UpdateDialogStep.ERROR
}

@Composable
fun AppUpdateDialog(
    visible: Boolean,
    updateState: AppUpdateState,
    onStartDownload: (AppUpdateInfo) -> Unit,
    onPostpone: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (File, AppUpdateInfo) -> Unit,
    onSaveApkCopy: suspend (File, Uri) -> Boolean,
    onOpenPermissionSettings: () -> Unit,
    onRetryCheck: () -> Unit
) {
    val shouldShow = visible && updateState !is AppUpdateState.Idle
    var lastActiveState by remember { mutableStateOf(updateState) }
    if (updateState !is AppUpdateState.Idle) {
        lastActiveState = updateState
    }
    var lastAvailable by remember { mutableStateOf<AppUpdateState.Available?>(null) }
    var lastDownloading by remember { mutableStateOf<AppUpdateState.Downloading?>(null) }
    var lastReady by remember { mutableStateOf<AppUpdateState.ReadyToInstall?>(null) }
    var lastMismatch by remember { mutableStateOf<AppUpdateState.SignatureMismatch?>(null) }
    var lastError by remember { mutableStateOf<AppUpdateState.Error?>(null) }

    when (updateState) {
        is AppUpdateState.Available -> lastAvailable = updateState
        is AppUpdateState.Downloading -> lastDownloading = updateState
        is AppUpdateState.ReadyToInstall -> lastReady = updateState
        is AppUpdateState.SignatureMismatch -> lastMismatch = updateState
        is AppUpdateState.Error -> lastError = updateState
        else -> Unit
    }

    val renderState = if (updateState !is AppUpdateState.Idle) updateState else lastActiveState
    val currentStep = renderState.toDialogStep()

    BackHandler(enabled = shouldShow && updateState !is AppUpdateState.Downloading) {
        onPostpone()
    }

    AnimatedVisibility(
        visible = shouldShow,
        enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.94f, animationSpec = tween(220)),
        exit = fadeOut(tween(150))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.64f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* Absorb backdrop clicks so the prompt never dismisses accidentally */ }
                )
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            GlassCard(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("app_update_dialog"),
                shape = RoundedCornerShape(30.dp),
                opacityMultiplier = 1.28f,
                borderColor = AmberGold.copy(alpha = 0.55f)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                AnimatedContent(
                    targetState = currentStep,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "update_dialog_content"
                ) { targetStep ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        when (targetStep) {
                            UpdateDialogStep.CHECKING -> {
                                UpdateHeaderBanner(
                                    statusText = "جاري التحقق من التحديثات...",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(18.dp))
                                CircularProgressIndicator(color = AmberGold)
                                Spacer(Modifier.height(16.dp))
                                TextButton(onClick = onPostpone) {
                                    Text("إغلاق")
                                }
                            }

                            UpdateDialogStep.UP_TO_DATE -> {
                                UpdateHeaderBanner(
                                    statusText = "تطبيقك محدّث بالكامل",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(14.dp))
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = StatusAvailableGreen,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "أنت تستخدم أحدث إصدار متاح (v${BuildConfig.VERSION_NAME})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = onPostpone,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AmberGold,
                                        contentColor = Color(0xFF1A1104)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Text("حسناً")
                                }
                            }

                            UpdateDialogStep.AVAILABLE -> {
                                val state = (updateState as? AppUpdateState.Available) ?: lastAvailable ?: return@Column
                                UpdateHeaderBanner(
                                    statusText = "يتوفر تحديث جديد للتطبيق",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                UpdateMetadataChipsRow(info = state.info)
                                Spacer(Modifier.height(10.dp))
                                DataSafetyBadge()
                                Spacer(Modifier.height(12.dp))
                                ChangelogSection(items = state.info.changelogItems, fallback = state.info.releaseNotes)
                                Spacer(Modifier.height(18.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { onStartDownload(state.info) },
                                        shape = RoundedCornerShape(16.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = AmberGold,
                                            contentColor = Color(0xFF1A1104)
                                        ),
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .heightIn(min = 50.dp)
                                            .testTag("update_now_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            text = "التحديث الآن",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = onPostpone,
                                        shape = RoundedCornerShape(16.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("update_later_button")
                                    ) {
                                        Text(
                                            text = "التحديث لاحقاً",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            UpdateDialogStep.DOWNLOADING -> {
                                val state = (updateState as? AppUpdateState.Downloading) ?: lastDownloading ?: return@Column
                                UpdateHeaderBanner(
                                    statusText = "جاري تنزيل التحديث...",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                UpdateMetadataChipsRow(
                                    info = state.info,
                                    overrideTotalBytes = state.totalBytes
                                )
                                Spacer(Modifier.height(10.dp))
                                DataSafetyBadge()
                                Spacer(Modifier.height(14.dp))

                                val animatedProgress by animateFloatAsState(
                                    targetValue = if (state.progress >= 0f) state.progress else 0f,
                                    animationSpec = tween(durationMillis = 160),
                                    label = "apk_download_progress"
                                )

                                // Live 0%-100% Progress Card
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.42f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "جاري التحميل",
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = if (state.progress >= 0f) {
                                                    "${(animatedProgress * 100).toInt()}%"
                                                } else {
                                                    "..."
                                                },
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                color = AmberGold
                                            )
                                        }

                                        if (state.progress >= 0f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(12.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth(animatedProgress.coerceIn(0.02f, 1f))
                                                        .height(12.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            Brush.horizontalGradient(
                                                                listOf(AccentCyan, AmberGold)
                                                            )
                                                        )
                                                )
                                            }
                                        } else {
                                            LinearProgressIndicator(
                                                color = AmberGold,
                                                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(10.dp)
                                                    .clip(CircleShape)
                                            )
                                        }

                                        Text(
                                            text = formatArabicTransferBytes(
                                                downloaded = state.downloadedBytes,
                                                total = state.totalBytes,
                                                fallbackSizeMb = state.info.apkSizeMb
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }

                                Spacer(Modifier.height(12.dp))
                                ChangelogSection(
                                    items = state.info.changelogItems,
                                    fallback = state.info.releaseNotes
                                )
                                Spacer(Modifier.height(16.dp))

                                OutlinedButton(
                                    onClick = onCancelDownload,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, StatusBillRed.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("cancel_download_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = null,
                                        tint = StatusBillRed,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("إلغاء التنزيل", color = StatusBillRed)
                                }
                            }

                            UpdateDialogStep.NEEDS_PERMISSION -> {
                                UpdateHeaderBanner(
                                    statusText = "السماح بتثبيت التحديث",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = AmberGold,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "اكتمل تحميل التحديث بنجاح! يرجى تفعيل خيار «السماح بتثبيت التطبيقات من هذا المصدر» لإكمال التحديث مباشرة دون حذف أي بيانات.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = onOpenPermissionSettings,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AmberGold,
                                        contentColor = Color(0xFF1A1104)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                ) {
                                    Text(
                                        text = "منح الصلاحية والمتابعة",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = onPostpone) {
                                    Text("التحديث لاحقاً")
                                }
                            }

                            UpdateDialogStep.READY_TO_INSTALL -> {
                                val state = (updateState as? AppUpdateState.ReadyToInstall) ?: lastReady ?: return@Column
                                UpdateHeaderBanner(
                                    statusText = "التحديث جاهز للتثبيت",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                UpdateMetadataChipsRow(info = state.info)
                                Spacer(Modifier.height(10.dp))
                                DataSafetyBadge()
                                Spacer(Modifier.height(12.dp))
                                ChangelogSection(
                                    items = state.info.changelogItems,
                                    fallback = state.info.releaseNotes
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = { onInstallReady(state.apkFile, state.info) },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StatusAvailableGreen,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                ) {
                                    Icon(Icons.Rounded.InstallMobile, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "تثبيت التحديث الآن",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = onPostpone) {
                                    Text("التحديث لاحقاً")
                                }
                            }

                            UpdateDialogStep.SIGNATURE_MISMATCH -> {
                                val state = (updateState as? AppUpdateState.SignatureMismatch) ?: lastMismatch ?: return@Column
                                val scope = rememberCoroutineScope()
                                var savedSuccessfully by remember(state.apkFile.absolutePath) {
                                    mutableStateOf<Boolean?>(null)
                                }
                                val saveLauncher = rememberLauncherForActivityResult(
                                    contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
                                ) { destUri ->
                                    if (destUri != null) {
                                        scope.launch {
                                            savedSuccessfully = onSaveApkCopy(state.apkFile, destUri)
                                        }
                                    }
                                }

                                UpdateHeaderBanner(
                                    statusText = "يلزم توحيد توقيع التطبيق",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = AmberGold,
                                    modifier = Modifier.size(38.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "توقيع ملف التحديث الجديد (v${state.info.versionName}) يختلف عن توقيع النسخة المثبتة حالياً على جهازك، لذلك يرفض أندرويد التثبيت فوقها.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "احفظ ملف التحديث، ثم احذف النسخة الحالية وثبّت الملف المحفوظ لمرة واحدة فقط؛ بعدها ستعمل كل التحديثات القادمة تلقائياً.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (savedSuccessfully == true) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "تم حفظ ملف التحديث بنجاح! احذف النسخة الحالية ثم افتح الملف من التنزيلات لتثبيته.",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = StatusAvailableGreen,
                                        textAlign = TextAlign.Center
                                    )
                                } else if (savedSuccessfully == false) {
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "تعذر حفظ الملف، يرجى اختيار مجلد التنزيلات والمحاولة مجدداً.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StatusBillRed,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        saveLauncher.launch("Cafeteria-POS-v${state.info.versionName}.apk")
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AmberGold,
                                        contentColor = Color(0xFF1A1104)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .testTag("save_apk_copy_button")
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "حفظ ملف التحديث (APK)",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                TextButton(onClick = onPostpone) {
                                    Text("التحديث لاحقاً")
                                }
                            }

                            UpdateDialogStep.ERROR -> {
                                val state = (updateState as? AppUpdateState.Error) ?: lastError ?: return@Column
                                UpdateHeaderBanner(
                                    statusText = "تعذر إكمال التحديث",
                                    installedVersion = BuildConfig.VERSION_NAME
                                )
                                Spacer(Modifier.height(10.dp))
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = StatusBillRed,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val info = state.info
                                            if (info != null) {
                                                onStartDownload(info)
                                            } else {
                                                onRetryCheck()
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = AmberGold,
                                            contentColor = Color(0xFF1A1104)
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text("إعادة المحاولة")
                                    }
                                    OutlinedButton(
                                        onClick = onPostpone,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text("لاحقاً")
                                    }
                                }
                            }

                            UpdateDialogStep.IDLE -> Unit
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun UpdateHeaderBanner(
    statusText: String,
    installedVersion: String
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, AmberGold.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Image(
                    painter = painterResource(id = R.drawable.img_qissa_logo),
                    contentDescription = "شعار قصة كافيه",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .border(1.8.dp, AmberGold.copy(alpha = 0.85f), CircleShape)
                )
                Surface(
                    shape = CircleShape,
                    color = AmberGold,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                    modifier = Modifier.size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = Color(0xFF1A1104),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "الإصدار المثبت حالياً: v$installedVersion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpdateMetadataChipsRow(
    info: AppUpdateInfo,
    overrideTotalBytes: Long = -1L
) {
    val sizeText = when {
        overrideTotalBytes > 0L -> String.format(Locale.US, "%.1f MB", overrideTotalBytes / (1024f * 1024f))
        info.apkSizeMb.isNotBlank() -> info.apkSizeMb
        else -> null
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MetadataChip(
            icon = Icons.Rounded.AutoAwesome,
            label = "v${BuildConfig.VERSION_NAME} ← v${info.versionName}",
            accentColor = AmberGold
        )
        if (sizeText != null) {
            MetadataChip(
                icon = Icons.Rounded.SdStorage,
                label = sizeText,
                accentColor = AccentCyan
            )
        }
        if (info.releaseDate.isNotBlank()) {
            MetadataChip(
                icon = Icons.Rounded.CalendarToday,
                label = info.releaseDate,
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetadataChip(
    icon: ImageVector,
    label: String,
    accentColor: Color
) {
    Surface(
        shape = CircleShape,
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = accentColor
            )
        }
    }
}

@Composable
private fun ChangelogSection(
    items: List<String>,
    fallback: String
) {
    val bullets = items.ifEmpty { listOf(fallback) }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "ما تم إضافته أو تحديثه",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            bullets.forEach { entry ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = AmberGold
                    )
                    Text(
                        text = entry,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DataSafetyBadge() {
    Surface(
        shape = CircleShape,
        color = StatusAvailableGreen.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, StatusAvailableGreen.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = StatusAvailableGreen,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "آمن تماماً • لن يتم حذف أي طاولات أو فواتير",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = StatusAvailableGreen
            )
        }
    }
}

private fun formatArabicTransferBytes(
    downloaded: Long,
    total: Long,
    fallbackSizeMb: String
): String {
    val downMb = downloaded / (1024f * 1024f)
    return when {
        total > 0L -> {
            val totalMb = total / (1024f * 1024f)
            String.format(Locale.US, "تم تنزيل %.1f MB | الحجم الكلي: %.1f MB", downMb, totalMb)
        }
        fallbackSizeMb.isNotBlank() -> {
            String.format(Locale.US, "تم تنزيل %.1f MB | الحجم الكلي: %s", downMb, fallbackSizeMb)
        }
        else -> {
            String.format(Locale.US, "تم تنزيل %.1f MB", downMb)
        }
    }
}
