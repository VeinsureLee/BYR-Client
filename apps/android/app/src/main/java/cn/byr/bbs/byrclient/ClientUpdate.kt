package cn.byr.bbs.byrclient

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

internal data class ClientUpdate(val version: String, val downloadUrl: String)

internal data class ClientUpdateState(
    val checking: Boolean = false,
    val available: ClientUpdate? = null,
    val notice: String? = null,
)

@Composable
internal fun ClientUpdateDialog(update: ClientUpdate, dismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("发现客户端更新") },
        text = {
            Text("当前版本 ${BuildConfig.VERSION_NAME} · 最新版本 ${update.version}\n\n是否通过浏览器下载新版 APK？下载完成后可按系统提示安装。")
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("稍后") } },
        confirmButton = {
            TextButton(onClick = {
                dismiss()
                openExternalBrowser(context, update.downloadUrl)
            }) { Text("下载更新") }
        },
    )
}
