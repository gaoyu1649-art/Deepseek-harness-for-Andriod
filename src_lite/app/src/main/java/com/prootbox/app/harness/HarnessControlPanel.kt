package com.prootbox.app.harness

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prootbox.app.core.AppLogger
import com.prootbox.app.ui.KeepAliveCard
import com.prootbox.app.ui.PermissionsCard
import com.prootbox.app.ui.ShizukuCard
import kotlinx.coroutines.delay

/**
 * v1.5.0：无 WebView 的 Harness 控制面板（外部浏览器方案）。
 *
 * 产品形态变化：应用不再内嵌 dsh Web UI（WebView 软件渲染在本设备有
 * 100vh 损坏 / tile 内存超限 / 按钮失效等缺陷），改由**外部浏览器**承载
 * UI。应用只负责：
 *   1. 赋予权限 —— Linux 沙盒（proot）部署、Shizuku 授权、电池保活等
 *   2. 监看沙盒 —— dsh 生命周期（状态流）、健康检查、日志
 *
 * 面板功能：
 *   - dsh 运行状态徽章（Stopped/Installing/Starting/Running/Failed）
 *   - “打开浏览器”：拉起系统浏览器访问 http://127.0.0.1:<port>/
 *   - “重启 dsh”：HarnessService.restart()
 *   - 最近日志（AppLogger app.log 尾部，3s 轮询）
 */
@Composable
fun HarnessControlPanel(
    onAdvanced: () -> Unit,
) {
    val context = LocalContext.current
    val state by HarnessService.state.collectAsState()

    var logText by remember { mutableStateOf("") }
    var logTick by remember { mutableStateOf(0) }

    // 应用启动即自动拉起 dsh（幂等：Running/Starting/Installing 时直接返回）；
    // 这是"应用守护沙盒"的核心 —— 外部浏览器只做前端，dsh 生命周期由应用保证
    LaunchedEffect(Unit) {
        HarnessService.start(context)
        // fix27c：状态修正轮询（跨进程双部署失步自愈：端口存活即修正 Running）
        HarnessService.startReconcile(context)
    }

    // 日志轮询（3s）：读 AppLogger 滚动文件尾部，随 tick 刷新
    LaunchedEffect(logTick) {
        logText = AppLogger.currentFile()?.readText()?.takeLast(4000) ?: "（无日志）"
        delay(3000)
        logTick++
    }

    // 打开浏览器（Web UI 由外部浏览器承载）
    fun openBrowser(url: String?) {
        if (url == null) {
            Toast.makeText(context, "dsh 未运行，无法打开", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(context, "没有可用浏览器：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ---------- 标题 ----------
        Text(
            "DeepSeek Harness 控制台",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            "沙盒由应用守护，Web UI 请在外部浏览器打开",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---------- 状态卡片 ----------
        Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val cur = state
                when (cur) {
                    is HarnessState.Running -> {
                        StatusDot(Color(0xFF2E7D32))
                        Text(
                            "运行中 · http://127.0.0.1:${cur.port}/ · pid=${cur.pid}",
                            Modifier.weight(1f),
                        )
                    }

                    is HarnessState.Starting -> {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("启动中…（健康检查）", Modifier.weight(1f))
                    }

                    is HarnessState.Installing -> {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "部署中：${cur.phase}（${cur.progress}%）",
                            Modifier.weight(1f),
                        )
                    }

                    is HarnessState.Restarting -> {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "崩溃重启（第 ${cur.attempt} 次）：${cur.reason}",
                            Modifier.weight(1f),
                        )
                    }

                    is HarnessState.Failed -> {
                        StatusDot(Color(0xFFC62828))
                        Text("启动失败：${cur.message}", Modifier.weight(1f))
                    }

                    else -> {
                        StatusDot(Color(0xFF757575))
                        Text("未启动", Modifier.weight(1f))
                    }
                }
            }
        }

        // ---------- 操作按钮 ----------
        Button(
            onClick = { openBrowser(HarnessService.webUrl()) },
            Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text("打开浏览器", fontSize = 17.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { HarnessService.restart(context) },
                Modifier.weight(1f),
            ) {
                Text("重启 dsh")
            }
            OutlinedButton(
                onClick = onAdvanced,
                Modifier.weight(1f),
            ) {
                Text("高级工具")
            }
        }

        // ---------- 授权提示条（v1.5.0：关键权限缺失时醒目提示） ----------
        PermissionBanner(onAdvanced)

        // ---------- 授权情况展示（v1.5.0 加回：复用高级工具页卡片） ----------
        Text(
            "授权情况",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        ShizukuCard()
        Spacer(Modifier.height(8.dp))
        KeepAliveCard(onOomOptimize = {
            com.prootbox.app.lifecycle.BatteryOptimizer.requestIgnore(context)
        })
        Spacer(Modifier.height(8.dp))
        PermissionsCard()

        // ---------- 日志 ----------
        Text(
            "最近日志",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            logText,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(10.dp),
        )
    }
}

@Composable
private fun StatusDot(color: Color) {
    Spacer(
        Modifier
            .padding(end = 10.dp)
            .size(12.dp)
            .background(color, CircleShape),
    )
}

/**
 * 授权提示条（v1.5.0 加回）：检测关键权限缺失（Shizuku 未授权 /
 * 所有文件访问未开启 / 电池优化白名单未加入），缺失时显示横幅，
 * 点击跳转高级工具页处理。
 */
@Composable
private fun PermissionBanner(onAdvanced: () -> Unit) {
    val context = LocalContext.current
    val shizukuStatus by com.prootbox.app.shizuku.ShizukuManager.status.collectAsState()
    val allFilesOk = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
        android.os.Environment.isExternalStorageManager()
    val batteryOk = com.prootbox.app.lifecycle.BatteryOptimizer.isIgnoringBatteryOptimizations(context)

    val missing = buildList {
        if (shizukuStatus != com.prootbox.app.shizuku.ShizukuManager.Status.GRANTED) add("Shizuku")
        if (!allFilesOk) add("文件访问")
        if (!batteryOk) add("电池白名单")
    }
    if (missing.isEmpty()) return

    Card(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFFFFF8E1)),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "⚠ ${missing.size} 项权限未配置（${missing.joinToString(" / ")}）",
                Modifier.weight(1f),
                color = Color(0xFF795548),
                fontSize = 13.sp,
            )
            androidx.compose.material3.TextButton(onClick = onAdvanced) {
                Text("去处理")
            }
        }
    }
}
