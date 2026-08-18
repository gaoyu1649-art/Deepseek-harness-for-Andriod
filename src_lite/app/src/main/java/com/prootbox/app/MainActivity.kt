package com.prootbox.app

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.prootbox.app.harness.HarnessControlPanel
import com.prootbox.app.harness.HarnessService
import com.prootbox.app.harness.HarnessState
import com.prootbox.app.ui.FirstRunGuideDialog
import com.prootbox.app.ui.theme.ProotBoxTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 应用主入口 = Harness 控制面板（v1.5.0 起，外部浏览器方案）。
 *
 * 产品形态（v1.5.0 变更）：不再内嵌 dsh Web UI（WebView 软件渲染在
 * 部分设备存在 100vh 损坏 / tile 内存超限黑屏 / 按钮失效等缺陷，外部
 * 浏览器可完整绕开）。应用只负责：
 *   - 赋予权限：Linux 沙盒部署、Shizuku、电池保活等（高级工具）
 *   - 监看沙盒：dsh 生命周期 + 健康检查（HarnessService）+ 日志
 * 界面为轻量控制面板；dsh 启动就绪后**自动拉起外部浏览器**打开 Web UI
 * （每次进程仅自动拉起一次，之后由面板“打开浏览器”按钮手动控制）。
 *
 * 生命周期约定：
 *   - 应用退到后台：Harness 服务由 PRootService（Foreground Service）
 *     持续运行，浏览器操作不受影响
 *   - 进程被系统杀死：PRootService.onDestroy -> HarnessService
 *     .onHostDestroyed() 对 dsh 发送 SIGTERM 优雅退出（保留 Session Log）
 */
class MainActivity : ComponentActivity() {
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    companion object {
        /** 首次启动引导已展示标记（fix17）。 */
        private const val PREFS = "prootbox_first_run"
        private const val KEY_GUIDE_SHOWN = "guide_shown"
    }

    private fun shouldShowFirstRunGuide(): Boolean {
        val sp: SharedPreferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (sp.getBoolean(KEY_GUIDE_SHOWN, false)) return false
        // 升级场景：老用户（已有环境数据）不打扰
        val hasEnv = getSharedPreferences("prootbox", MODE_PRIVATE)
            .getBoolean("env_configured", false)
        return !hasEnv
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v1.1.0：统一日志初始化（正式版）
        com.prootbox.app.core.AppLogger.init(this)
        com.prootbox.app.core.AppLogger.i(
            "App",
            "启动 ${com.prootbox.app.harness.UpgradeManager.displayVersion(this)}"
        )
        enableEdgeToEdge()
        setContent {
            ProotBoxTheme {
                val showGuide = remember { mutableStateOf(shouldShowFirstRunGuide()) }
                // v1.5.0：控制面板（无 WebView）；dsh 运行后自动拉起浏览器
                val harnessState by HarnessService.state.collectAsState()
                // fix27b（v1.5.1）：自动拉起浏览器 —— 状态进入 Running 即拉起
                // （每次 dsh 重启后都会触发），3s 防抖避免重复弹窗。原"每进程
                // 一次"在长驻进程（数小时不杀）dsh 重启后不再触发，用户看到
                // 控制面板但浏览器不弹出（实测 22:09 老进程状态失步）。ON_RESUME
                // 方案会因 DisposableEffect 注册晚于生命周期事件而错过，故用
                // 状态流驱动（部署完成 Running 必触发，与注册时序无关）。
                var lastAutoOpenAt by remember { mutableStateOf(0L) }
                LaunchedEffect(harnessState) {
                    val now = System.currentTimeMillis()
                    if (harnessState is HarnessState.Running &&
                        now - lastAutoOpenAt > 3000 &&
                        HarnessService.webUrl() != null
                    ) {
                        lastAutoOpenAt = now
                        delay(1200) // 等 dsh 首帧就绪，浏览器打开即见
                        try {
                            startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(HarnessService.webUrl()!!))
                            )
                        } catch (e: Exception) {
                            com.prootbox.app.core.AppLogger.w("App", "自动拉起浏览器失败: ${e.message}")
                        }
                    }
                }

                HarnessControlPanel(
                    onAdvanced = {
                        startActivity(Intent(this, com.prootbox.app.ui.AdvancedActivity::class.java))
                    },
                )
                if (showGuide.value) {
                    FirstRunGuideDialog(
                        onDismiss = {
                            getSharedPreferences(PREFS, MODE_PRIVATE)
                                .edit().putBoolean(KEY_GUIDE_SHOWN, true).apply()
                            showGuide.value = false
                        },
                    )
                }
            }
        }
        // Android 13+ 需要通知权限才能显示前台服务通知
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
