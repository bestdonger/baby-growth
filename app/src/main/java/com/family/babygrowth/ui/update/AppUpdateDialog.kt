package com.family.babygrowth.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.family.babygrowth.BuildConfig
import com.family.babygrowth.data.Formatters
import com.family.babygrowth.data.update.AppUpdateManager
import com.family.babygrowth.data.update.AppUpdatePolicy
import com.family.babygrowth.data.update.AppUpdateState
import com.family.babygrowth.data.update.ReadyAppUpdate
import kotlinx.coroutines.launch

@Composable
fun AppUpdateDialogHost(manager: AppUpdateManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by manager.state.collectAsState()

    var waitingInstallPermission by rememberSaveable { mutableStateOf(false) }
    var autoLaunchedApkPath by rememberSaveable { mutableStateOf<String?>(null) }
    var launchError by remember(state) { mutableStateOf<String?>(null) }

    fun launchInstaller(apkPath: java.io.File): Boolean {
        val ok = runCatching {
            context.startActivity(AppUpdateManager.buildInstallApkIntent(context, apkPath))
            true
        }.getOrDefault(false)
        launchError = if (ok) null else "无法调起系统安装器，请点击下方按钮重试或检查系统安装权限。"
        return ok
    }

    // 下载校验完毕后，如果已拥有「安装未知应用」权限，自动调起系统安装器一次
    LaunchedEffect(state, waitingInstallPermission) {
        val ready = state as? AppUpdateState.ReadyToInstall ?: run {
            autoLaunchedApkPath = null
            waitingInstallPermission = false
            return@LaunchedEffect
        }
        if (waitingInstallPermission) return@LaunchedEffect
        val path = ready.apkFile.absolutePath
        if (autoLaunchedApkPath != path && AppUpdateManager.canInstallPackages(context)) {
            autoLaunchedApkPath = path
            val verified = manager.prepareReadyInstall(
                ready = ReadyAppUpdate(ready.manifest, ready.apkFile),
                showDialogIfReady = true,
            )
            if (verified != null) launchInstaller(verified)
        }
    }

    // 用户从系统「允许安装未知应用」设置页返回后，重新校验并自动继续拉起安装器
    DisposableEffect(lifecycleOwner, state, waitingInstallPermission) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && waitingInstallPermission) {
                val ready = state as? AppUpdateState.ReadyToInstall
                if (ready != null && AppUpdateManager.canInstallPackages(context)) {
                    waitingInstallPermission = false
                    val targetPath = ready.apkFile.absolutePath
                    if (autoLaunchedApkPath != targetPath) {
                        autoLaunchedApkPath = targetPath
                        scope.launch {
                            val verified = manager.prepareReadyInstall(
                                ready = ReadyAppUpdate(ready.manifest, ready.apkFile),
                                showDialogIfReady = true,
                            )
                            if (verified != null) {
                                autoLaunchedApkPath = verified.absolutePath
                                launchInstaller(verified)
                            }
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when (val s = state) {
        AppUpdateState.Idle, AppUpdateState.Checking -> Unit

        is AppUpdateState.Available -> {
            val m = s.manifest
            val metaParts = buildList {
                add("当前 v${BuildConfig.VERSION_NAME}")
                val sizeStr = AppUpdatePolicy.formatSizeMb(m.sizeBytes)
                if (sizeStr.isNotEmpty()) add(sizeStr)
                if (m.publishedAt > 0L) add(Formatters.dateTime(m.publishedAt))
            }
            AlertDialog(
                onDismissRequest = { manager.dismissDialog() },
                title = { Text("发现新版本 v${m.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (m.releaseNotes.isNotBlank()) {
                            Text(
                                text = m.releaseNotes,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            text = "覆盖升级会完整保留宝宝的所有本地记录和照片。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    com.family.babygrowth.ui.components.KeepsakePrimaryButton(
                        onClick = { scope.launch { manager.downloadAndVerify(m) } },
                    ) { Text("立即下载更新") }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { manager.ignoreVersion(m.versionCode) }) {
                            Text("忽略此版")
                        }
                        TextButton(onClick = { manager.dismissDialog() }) {
                            Text("明天再提醒")
                        }
                    }
                },
            )
        }

        is AppUpdateState.Downloading -> {
            val pct = (s.progress * 100).toInt()
            val speedStr = AppUpdatePolicy.formatSpeed(s.speedBytesPerSec)
            val speedSuffix = if (speedStr.isNotEmpty()) " · $speedStr" else ""
            val progressText = if (s.totalBytes > 0L) {
                "已下载 ${AppUpdatePolicy.formatSizeMb(s.downloadedBytes)} / ${AppUpdatePolicy.formatSizeMb(s.totalBytes)} ($pct%)$speedSuffix"
            } else {
                "已下载 ${AppUpdatePolicy.formatSizeMb(s.downloadedBytes)}…$speedSuffix"
            }
            AlertDialog(
                onDismissRequest = {},
                title = { Text("正在下载 v${s.manifest.versionName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        if (s.totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { s.progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (s.routeLabel.isNotBlank()) {
                            Text(
                                text = "线路：${s.routeLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { manager.cancelDownload() }) {
                        Text("取消下载")
                    }
                },
            )
        }

        is AppUpdateState.ReadyToInstall -> {
            val canInstall = AppUpdateManager.canInstallPackages(context)
            AlertDialog(
                onDismissRequest = { manager.dismissDialog() },
                title = { Text("v${s.manifest.versionName} 已校验就绪") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (canInstall) {
                                "安装包已通过 SHA-256 完整性、包名、版本号与签名证书校验。如系统安装页未弹出，请点击下方按钮继续安装。"
                            } else {
                                "安装包已通过 SHA-256 完整性、包名、版本号与签名证书校验。\n首次应用内更新需在系统设置中开启「允许来自此来源的应用」，开启后返回本 App 即可自动安装。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "SHA-256 · 包名 · 版本 · 签名证书 校验通过",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        launchError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (AppUpdateManager.canInstallPackages(context)) {
                                scope.launch {
                                    val verified = manager.prepareReadyInstall(
                                        ready = ReadyAppUpdate(s.manifest, s.apkFile),
                                        showDialogIfReady = true,
                                    )
                                    if (verified != null) launchInstaller(verified)
                                }
                            } else {
                                val opened = runCatching {
                                    context.startActivity(AppUpdateManager.buildUnknownSourcesSettingsIntent(context))
                                    true
                                }.getOrDefault(false)
                                if (opened) {
                                    waitingInstallPermission = true
                                    launchError = null
                                } else {
                                    waitingInstallPermission = false
                                    launchError = "无法自动打开系统安装权限设置，请在系统「设置 → 应用 → 宝宝成长记 → 安装未知应用」中手动开启后重试。"
                                }
                            }
                        },
                    ) {
                        Text(if (canInstall) "立即安装" else "去开启安装权限")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { manager.dismissDialog() }) {
                        Text("稍后")
                    }
                },
            )
        }

        is AppUpdateState.Error -> {
            AlertDialog(
                onDismissRequest = { manager.dismissDialog() },
                title = { Text("更新未完成") },
                text = { Text(s.message, style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    val m = s.manifest
                    if (m != null) {
                        Button(onClick = { scope.launch { manager.downloadAndVerify(m) } }) {
                            Text("重试下载")
                        }
                    } else {
                        Button(onClick = { manager.dismissDialog() }) {
                            Text("知道了")
                        }
                    }
                },
                dismissButton = {
                    if (s.manifest != null) {
                        TextButton(onClick = { manager.dismissDialog() }) {
                            Text("取消")
                        }
                    }
                },
            )
        }
    }
}
