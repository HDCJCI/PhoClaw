package com.phoclaw.chat

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoclaw.chat.data.DataTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * 备份与迁移页。
 *
 * 这一页存在的直接原因：2.2.0 要换签名，老用户必须卸载重装。
 * 没有导出，重装就等于「换了个新手机」—— 会话、记忆、Key 全没了。
 *
 * 所以这一页的措辞刻意直白：导出的包里有什么、含不含 Key、
 * 导入会覆盖什么、旧数据去了哪里。这类操作出错代价太高，
 * 不适合用「一键迁移」这种听起来很轻松的词把风险盖过去。
 */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupSettingsPage(
    snackbarHost: SnackbarHostState,
    scope: CoroutineScope,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val transfer = remember { DataTransfer(context.applicationContext) }

    var summary by remember { mutableStateOf<DataTransfer.LocalSummary?>(null) }
    var busy by remember { mutableStateOf("") }
    var confirmImport by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<DataTransfer.ImportResult?>(null) }

    fun refresh() {
        summary = runCatching { transfer.localSummary() }.getOrNull()
    }

    LaunchedEffect(Unit) { refresh() }

    // 导出：让用户自己挑保存位置（下载目录、网盘同步目录都行）
    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在导出…"
            val result = runCatching { withContext(Dispatchers.IO) { transfer.export(uri) } }
            busy = ""
            result.fold(
                onSuccess = {
                    snackbarHost.showSnackbar(
                        "已导出 ${it.conversations} 个会话、${it.skills} 个技能、" +
                                "${formatBytes(it.bytes)}"
                    )
                },
                onFailure = { snackbarHost.showSnackbar("导出失败：${it.message ?: "未知错误"}") }
            )
        }
    }

    // 导入：不限 mime，部分文件管理器不会给 zip 打类型
    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "正在导入…"
            val result = runCatching { withContext(Dispatchers.IO) { transfer.import(uri) } }
            busy = ""
            result.fold(
                onSuccess = {
                    refresh()
                    importResult = it
                },
                onFailure = { snackbarHost.showSnackbar("导入失败：${it.message ?: "未知错误"}") }
            )
        }
    }

    SettingsPageScaffold(
        title = "备份与迁移",
        onBack = onBack,
        snackbarHost = snackbarHost
    ) {
        SectionLabel("导出")

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                val s = summary
                Text(
                    if (s == null) "正在统计…"
                    else "${s.conversations} 个会话 · ${s.attachments} 个附件 · " +
                            "${s.skills} 个技能 · ${s.automations} 个定时任务",
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                HintText(
                    if (s == null) " " else "长期记忆 ${s.memoryEntries} 条 · 模型档案 ${s.profiles} 份"
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { createLauncher.launch(transfer.suggestedFileName()) },
                    enabled = busy.isEmpty()
                ) {
                    Text("导出全部数据", fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                WarnText("包里含明文 API Key，请存在自己的设备上，不要发到群里或公开网盘。")
            }
        }

        SectionLabel("导入")

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("从备份包恢复", fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                HintText(
                    "会覆盖当前的会话、附件、技能、定时任务、长期记忆与全部设置。" +
                            "现有数据不会被删除，会先挪到应用私有的 backup 目录里留着。"
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { confirmImport = true },
                    enabled = busy.isEmpty()
                ) {
                    Text("选择备份文件", fontSize = 13.sp)
                }
            }
        }

        SectionLabel("不会被导出的内容")

        HintText(
            "工作区里的文件（那是你自己的目录，应用不复制）、shell 沙箱、以及当前选中的工作区授权。" +
                    "换设备后需要重新选一次工作区目录。"
        )

        if (busy.isNotEmpty()) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(busy, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text("覆盖当前数据？") },
            text = {
                Text(
                    "导入会用备份包里的内容替换现在的会话与设置。\n\n" +
                            "当前数据会先备份到应用私有目录，导入后如果发现不对，可以找我恢复。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    openLauncher.launch(arrayOf("*/*"))
                }) { Text("选择文件") }
            },
            dismissButton = {
                TextButton(onClick = { confirmImport = false }) { Text("取消") }
            }
        )
    }

    importResult?.let { r ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text("导入完成") },
            text = {
                Text(
                    "已恢复 ${r.conversations} 个会话、${r.attachments} 个附件、" +
                            "${r.skills} 个技能、${r.automations} 个定时任务、" +
                            "长期记忆 ${r.memoryEntries} 条、模型档案 ${r.profiles} 份。\n\n" +
                            "需要重启应用才能全部生效。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    importResult = null
                    restartApp(context)
                }) { Text("立即重启") }
            },
            dismissButton = {
                TextButton(onClick = { importResult = null }) { Text("稍后") }
            }
        )
    }
}

/** 重启到主界面：清掉任务栈再退出进程，避免残留的旧状态被复用。 */
private fun restartApp(context: Context) {
    val intent = Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
    context.startActivity(intent)
    Runtime.getRuntime().exit(0)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format("%.1f GB", bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1024.0 / 1024)
    bytes >= 1024 -> String.format("%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
