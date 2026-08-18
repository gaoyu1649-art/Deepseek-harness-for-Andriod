package com.prootbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.prootbox.app.lifecycle.EnvClient

/** 终端配色（类 xterm）。 */
private val TerminalBackground = Color(0xFF101418)
private val TerminalText = Color(0xFFD4D4D4)
private val TerminalAccent = Color(0xFF4EC9B0)

@Composable
fun MainScreen(viewModel: LinuxViewModel = viewModel()) {
    val env by viewModel.envState.collectAsState()
    val harness by viewModel.harnessState.collectAsState()
    val session by viewModel.sessionInfo.collectAsState()
    val mem by viewModel.memInfo.collectAsState()
    val output by viewModel.output.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(12.dp),
    ) {
        EnvStatusCard(
            env = env,
            mem = mem,
            onStart = viewModel::start,
            onStop = viewModel::stop,
            onDiagnostics = viewModel::runDiagnostics,
        )
        Spacer(Modifier.height(10.dp))
        HarnessCard(
            harness = harness,
            session = session,
            onStart = viewModel::harnessStart,
            onStop = viewModel::harnessStop,
            onOpenWeb = {
                // v1.5.0：外部浏览器方案 —— Web UI 由系统浏览器承载，
                // 应用只负责后台守护 dsh（无内置 WebView）
                val url = com.prootbox.app.harness.HarnessService.webUrl()
                if (url != null) {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    )
                } else {
                    android.widget.Toast.makeText(
                        context, "dsh 未运行，请先启动", android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
        )
        Spacer(Modifier.height(10.dp))
        ShizukuCard()
        Spacer(Modifier.height(10.dp))
        KeepAliveCard(onOomOptimize = viewModel::oomOptimize)
        Spacer(Modifier.height(10.dp))
        PermissionsCard()
        Spacer(Modifier.height(10.dp))
        var showTools by remember { mutableStateOf(false) }
        Row {
            OutlinedButton(
                onClick = { showTools = true },
                modifier = Modifier.weight(1f),
            ) { Text("插件 / 密钥 / 导入") }
        }
        if (showTools) {
            HarnessToolsDialog(
                harnessRunning = harness.running,
                onDismiss = { showTools = false },
            )
        }
        Spacer(Modifier.height(6.dp))
        VersionAndLogRow()
        Spacer(Modifier.height(10.dp))
        TerminalView(output = output, modifier = Modifier.weight(1f))
        Spacer(Modifier.height(10.dp))
        CommandInput(
            running = env.running,
            onSend = viewModel::sendCommand,
        )
    }
}

// ---------------------------------------------------------------- 环境状态卡片

@Composable
private fun EnvStatusCard(
    env: EnvClient.EnvState,
    mem: EnvClient.MemInfo,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDiagnostics: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dotColor = when {
                    env.error != null -> Color(0xFFF44336)
                    env.running -> Color(0xFF4CAF50)
                    env.initializing -> Color(0xFF2196F3)
                    else -> Color(0xFF9E9E9E)
                }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(dotColor, RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        env.error != null -> "环境异常"
                        env.running -> "环境运行中"
                        env.initializing -> "初始化中…"
                        else -> "环境已停止"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.weight(1f))
                if (mem.rssMb > 0) {
                    Text(
                        text = "内存 ${mem.rssMb}MB${if (mem.totalMb > 0) "/${mem.totalMb}MB" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (env.error != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    env.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!env.running) {
                    Button(onClick = onStart, enabled = !env.initializing) {
                        Text(if (env.initializing) "初始化中…" else "启动环境")
                    }
                } else {
                    OutlinedButton(
                        onClick = onStop,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text("停止环境") }
                }
                OutlinedButton(onClick = onDiagnostics, enabled = env.running) {
                    Text("环境自检")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Harness 卡片

@Composable
private fun HarnessCard(
    harness: EnvClient.HarnessState,
    session: EnvClient.SessionInfo,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dotColor = when {
                    harness.error != null -> Color(0xFFF44336)
                    harness.running -> Color(0xFF4CAF50)
                    else -> Color(0xFF9E9E9E)
                }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(dotColor, RoundedCornerShape(6.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        harness.running -> "Harness 运行中 · http://127.0.0.1:${harness.port}"
                        harness.error != null -> "Harness 失败"
                        else -> "DeepSeek Harness 未启动"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            // 会话恢复提示（来自 ~/.dsh/sessions 扫描）
            if (session.openSessionCount > 0 && !harness.running) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "🔁 检测到 ${session.openSessionCount} 个近期会话（${session.recentSessionId ?: "?"}），启动后可恢复",
                    style = MaterialTheme.typography.labelSmall,
                    color = TerminalAccent,
                )
            }

            if (harness.error != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    harness.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!harness.running) {
                    Button(onClick = onStart) { Text("启动 Harness") }
                } else {
                    OutlinedButton(onClick = onStop) {
                        Text("停止 Harness", color = MaterialTheme.colorScheme.error)
                    }
                }
                // DSH-first：Web UI 页面自带环境拉起逻辑，任意状态可进入
                OutlinedButton(onClick = onOpenWeb) {
                    Text("打开 Web UI")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 版本与日志（v1.1.0）

/** 版本徽标 + 升级状态 + 日志查看入口（正式版 v1.1.0 起）。 */
@Composable
private fun VersionAndLogRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val upgradePatches = remember {
        com.prootbox.app.harness.UpgradeManager.appliedPatchIds(context).size
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = buildString {
                append("正式版 ")
                append(com.prootbox.app.harness.UpgradeManager.versionName)
                if (upgradePatches > 0) {
                    append(" · 已应用补丁 ")
                    append(upgradePatches)
                }
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = {
                context.startActivity(
                    android.content.Intent(
                        context,
                        com.prootbox.app.ui.LogViewerActivity::class.java,
                    )
                )
            },
        ) { Text("日志") }
    }
}

// ---------------------------------------------------------------- 终端视图

@Composable
private fun TerminalView(output: List<String>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()

    LaunchedEffect(output.size) {
        if (output.isNotEmpty()) {
            listState.animateScrollToItem(output.size - 1)
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = TerminalBackground,
        shape = RoundedCornerShape(10.dp),
    ) {
        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (output.isEmpty()) {
                    item {
                        Text(
                            text = "Linux 环境终端\n点击「启动环境」开始",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = Color(0xFF6E7681),
                        )
                    }
                }
                itemsIndexed(output) { _, line ->
                    Text(
                        text = if (line.isEmpty()) " " else line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = TerminalText,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 命令输入

@Composable
private fun CommandInput(running: Boolean, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text("输入命令，回车执行（node -v / apt …）") },
            singleLine = true,
            enabled = running,
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (text.isNotBlank()) {
                        onSend(text.trim())
                        text = ""
                    }
                },
            ),
        )
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = {
                if (text.isNotBlank()) {
                    onSend(text.trim())
                    text = ""
                }
            },
            enabled = running,
        ) {
            Text("发送", color = if (running) TerminalAccent else Color.Gray)
        }
    }
}