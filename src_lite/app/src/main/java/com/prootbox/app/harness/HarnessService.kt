package com.prootbox.app.harness

import android.content.Context
import android.util.Log
import com.prootbox.app.core.AppLogger
import com.prootbox.app.core.LinuxPaths
import com.prootbox.app.service.EnvBus
import com.prootbox.app.service.EnvState
import com.prootbox.app.service.PRootService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * DeepSeek Harness 管理器（不是 Android Service——dsh 进程属于 PRoot 会话，
 * 由 PRootService 的 ShellSession 驱动；独立 Service 反而引入多余的
 * 组件生命周期与跨进程状态同步成本）。
 *
 * 职责：
 *   1. 首次启动：释放脚本/配置 → JNI zstd 解压离线包 → install-harness.sh
 *      （初始化 profile、预置 cordis.patch.yml / credentials / settings）
 *   2. 启动：start-harness.sh（端口探测 3080→3089、后台运行、健康检查），
 *      解析 HARNESS_READY port=<port> pid=<pid>
 *   3. 监控：周期性健康检查（Android 侧直连 127.0.0.1:port 根路径 +
 *      __DSH_BOOT__ 特征），异常时自动重启（最多 3 次）
 *   4. 停止：stop-harness.sh（SIGTERM → 10s → SIGKILL）
 *
 * 脚本输出约定（start/install 脚本 stdout 重定向到
 *   $DSH_HOME/run/harness-script.log，Kotlin 从 Android 侧读文件，
 *   避免与 pty 终端输出混杂）。
 */
object HarnessService {

    private const val TAG = "HarnessService"
    private const val MAX_RESTARTS = 3
    private const val HEALTH_CHECK_INTERVAL_MS = 5_000L
    private const val HEALTH_TIMEOUT_MS = 4_000
    private const val BOOT_MARKER = "__DSH_BOOT__"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<HarnessState>(HarnessState.Stopped)
    val state: StateFlow<HarnessState> = _state

    private var monitorJob: Job? = null
    private var reconcileJob: Job? = null
    private var restartCount = 0
    private var lastPort: Int = 0

    /** 当前实际端口（供 WebView/UI 使用；0 = 未运行）。 */
    val port: StateFlow<Int> = _state.mapPort()

    // ---------- 对外操作 ----------

    fun start(context: Context) {
        val cur = _state.value
        if (cur is HarnessState.Installing ||
            cur is HarnessState.Starting ||
            cur is HarnessState.Running ||
            cur is HarnessState.Restarting
        ) {
            return // 幂等
        }
        restartCount = 0
        // fix27（v1.5.1）：同步占位状态，消除双部署竞态 —— 原实现先 launch
        // 再在协程内置状态，两次调用（控制面板 LaunchedEffect + PRootService
        // onHarnessStart 就绪回调）在协程调度前都通过 Stopped 检查 → 并发
        // 部署 → 两个 PRoot 竞争就绪信号 → 一个 60s 超时 Failed（实测
        // 22:10 双部署：一成功一 Failed"PRoot 环境启动超时"）。
        _state.value = HarnessState.Installing("等待 Linux 环境…", 0)
        scope.launch { deployAndStart(context) }
    }

    fun stop(context: Context) {
        monitorJob?.cancel()
        monitorJob = null
        scope.launch { runScript(context, "stop-harness.sh") }
        _state.value = HarnessState.Stopped
    }

    /** 供 UI 打开 WebView。 */
    fun webUrl(): String? {
        val p = port.value
        return if (p > 0) "http://127.0.0.1:$p/" else null
    }

    /**
     * 重启 dsh（v1.5.0 控制面板"重启"按钮）。
     * stop 异步执行 stop-harness.sh（杀旧进程），延迟 1.5s 等端口释放后再 start。
     */
    fun restart(context: Context) {
        stop(context)
        scope.launch {
            delay(1500)
            start(context)
        }
    }

    /** 会话摘要（来自 ~/.dsh/sessions 扫描）。 */
    data class SessionSummary(
        val recentId: String? = null,
        val recentTime: Long = 0L,
        val count: Int = 0,
    )

    /**
     * 扫描 dsh 会话目录（~/.dsh/sessions/，按 workdir 分子目录）。
     * 会话文件为 *.jsonl；"最近活跃"判定：修改时间在 24h 内。
     * （dsh web 没有 --resume 参数——实测 --help 确认；恢复会话在 Web UI 内完成，
     * 这里仅提供"是否有未关闭会话"的提示信息。）
     */
    fun scanSessions(context: Context): SessionSummary {
        val sessionsRoot = File(File(LinuxPaths.rootfsDir(context), "root/.dsh"), "sessions")
        if (!sessionsRoot.isDirectory) return SessionSummary()
        val cutoff = System.currentTimeMillis() - 24 * 3600 * 1000L
        var count = 0
        var recentId: String? = null
        var recentTime = 0L
        try {
            sessionsRoot.listFiles()?.forEach { dir ->
                if (!dir.isDirectory) return@forEach
                dir.listFiles { f -> f.extension == "jsonl" }?.forEach { f ->
                    if (f.lastModified() >= cutoff) count++
                    if (f.lastModified() > recentTime) {
                        recentTime = f.lastModified()
                        recentId = f.nameWithoutExtension
                    }
                }
            }
        } catch (t: Throwable) {
        }
        return SessionSummary(recentId, recentTime, count)
    }

    /** OOM Score 优化（需 Shizuku；shell 权限可能不足，失败返回错误）。 */
    fun optimizeOomScores(context: Context): String {
        return com.prootbox.app.shizuku.ShizukuManager.executeShellCommand(
            "for p in \$(pidof proot) \$(pidof node) \$(cat $HARNESS_RUN_FILE 2>/dev/null); do " +
                "echo -1000 > /proc/\$p/oom_score_adj 2>/dev/null && echo \"optimized \$p\"; done",
            10_000,
        ).let { r ->
            if (r.ok) "{\"ok\":true,\"detail\":\"${r.stdout.trim()}\"}"
            else "{\"ok\":false,\"error\":\"${r.stderr.ifBlank { "OOM 优化失败（可能需要 Root 版 Shizuku）" }}\"}"
        }
    }

    private val HARNESS_RUN_FILE = "/root/.dsh/run/dsh.pid"

    /**
     * 宿主进程被系统回收前的兜底清理（由 PRootService.onDestroy 调用）：
     * 直接对 dsh 进程发 SIGTERM，让 cordis 优雅关闭并保存 Session Log；
     * 2 秒后 SIGKILL 兜底（独立线程，不阻塞 onDestroy）。
     */
    fun onHostDestroyed(context: Context) {
        val pid = readIntFile(File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.PID)) ?: return
        Log.i(TAG, "进程销毁：向 dsh (pid=$pid) 发送 SIGTERM 优雅退出")
        AppLogger.i(TAG, "宿主销毁：向 dsh (pid=$pid) 发 SIGTERM")
        Thread {
            try {
                android.system.Os.kill(pid, android.system.OsConstants.SIGTERM)
                Thread.sleep(2000)
                // SIGTERM 未完成则强制
                try {
                    android.system.Os.kill(pid, android.system.OsConstants.SIGKILL)
                } catch (_: Exception) {
                }
            } catch (t: Throwable) {
                Log.w(TAG, "优雅停止失败（进程可能已退出）: ${t.message}")
            }
        }.start()
    }

    // ---------- 部署与启动 ----------

    private suspend fun deployAndStart(context: Context) {
        AppLogger.i(TAG, "开始部署与启动 Harness")
        try {
            // 1. 确保 PRoot 环境在运行
            if (EnvBus.state.value !is EnvState.Running) {
                _state.value = HarnessState.Installing("等待 Linux 环境…", 0)
                EnvBus.appendLine("[harness] 需要 Linux 环境，正在启动 PRoot…")
                AppLogger.i(TAG, "等待 PRoot 环境就绪")
                PRootService.start(context)
                // 首次安装 rootfs 解压耗时远超 60s，按 rootfs 就绪状态自适应超时
                val prootTimeoutMs = if (LinuxPaths.isRootfsReady(context)) 60_000L else 600_000L
                val failedReason = waitForProot(prootTimeoutMs)
                if (failedReason != null) {
                    EnvBus.appendLine("[harness] $failedReason")
                    _state.value = HarnessState.Failed(failedReason)
                    return
                }
            }

            // 2. 释放脚本与配置模板
            _state.value = HarnessState.Installing("释放 Harness 脚本", 0)
            HarnessScripts.releaseScripts(context)

            // 3. 首次部署：解压离线包 + install-harness.sh
            if (!HarnessScripts.isInstalled(context)) {
                _state.value = HarnessState.Installing("解压 dsh 离线包", 2)
                HarnessScripts.installOfflinePackage(context) { bytes, total ->
                    val pct = if (total > 0) (bytes * 100 / total).toInt().coerceIn(0, 60) else 0
                    _state.value = HarnessState.Installing("解压 dsh 离线包", 2 + pct * 58 / 100)
                }
            } else {
                _state.value = HarnessState.Installing("检测到已安装 dsh", 60)
            }

            // 4. install-harness.sh（初始化 profile + 预置配置 + 校验）
            _state.value = HarnessState.Installing("初始化配置", 62)
            val installOk = runScriptAndWait(context, "install-harness.sh", timeoutMs = 180_000)
            if (!installOk) {
                _state.value = HarnessState.Failed("install-harness.sh 执行失败，详见日志")
                return
            }

            // 4.1 安全：从 Android Keystore 注入 API Key 到 ~/.dsh/.credentials.yaml
            com.prootbox.app.security.ApiKeyManager.injectToHarness(
                context,
                File(LinuxPaths.rootfsDir(context), "root/.dsh"),
            )

            // 5. start-harness.sh（端口探测 + 启动 + 健康检查；启动前自动应用设备端升级补丁）
            startOnce(context)?.let { (port, pid) ->
                lastPort = port
                restartCount = 0
                _state.value = HarnessState.Running(port, pid)
                EnvBus.appendLine("[harness] DeepSeek Harness 运行中：http://127.0.0.1:$port/ (pid=$pid)")
                AppLogger.i(TAG, "Harness 运行中 http://127.0.0.1:$port/ pid=$pid")
                startMonitor(context)
            } ?: run {
            _state.value = HarnessState.Failed("dsh 启动失败：${extractCrashReason(context)}")
        }
        } catch (t: Throwable) {
            Log.e(TAG, "部署失败", t)
            AppLogger.e(TAG, "Harness 部署失败: ${t.message}")
            _state.value = HarnessState.Failed(t.message ?: "未知错误")
        }
    }

    /** 执行一次启动脚本；成功返回 (port, pid)。 */
    private suspend fun startOnce(context: Context): Pair<Int, Int>? {
        _state.value = HarnessState.Starting(lastPort)
        val ok = runScriptAndWait(context, "start-harness.sh", timeoutMs = 120_000)
        if (!ok) return null
        val port = readIntFile(File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.PORT)) ?: 0
        val pid = readIntFile(File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.PID)) ?: 0
        return if (port > 0 && pid > 0) port to pid else null
    }

    // ---------- 监控（崩溃自动重启 ≤3 次） ----------

    /**
     * 状态修正轮询（fix27c/v1.5.1）：跨进程双部署/状态失步自愈。
     * 背景：app 进程（控制面板 LaunchedEffect）与 :prroot 进程
     * （PRootService 就绪回调）各持独立 HarnessService 实例，并发部署时
     * 一个实例可能 60s PRoot 超时置 Failed，而另一个实例部署成功（dsh
     * 存活）→ UI 显示"启动失败"但 http://127.0.0.1:3080 实际 200（实测
     * 22:20 复现）。本轮询每 5s 读 run/dsh.port + 探测 HTTP，端口存活且
     * 状态非 Running 时强制修正为 Running（UI 与实际永不脱节，自动拉起
     * 浏览器也随之恢复）。
     */
    fun startReconcile(context: Context) {
        if (reconcileJob?.isActive == true) return
        reconcileJob = scope.launch {
            while (true) {
                delay(HEALTH_CHECK_INTERVAL_MS)
                try {
                    val fp = readIntFile(
                        File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.PORT)
                    ) ?: 0
                    if (fp > 0 && isHealthy(fp)) {
                        val cur = _state.value
                        if (cur !is HarnessState.Running) {
                            val pid = readIntFile(
                                File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.PID)
                            ) ?: 0
                            lastPort = fp
                            _state.value = HarnessState.Running(fp, pid)
                            EnvBus.appendLine("[harness] 状态修正：http://127.0.0.1:$fp/ 存活 (pid=$pid)")
                            AppLogger.i(TAG, "状态修正：探测到端口 $fp 存活 -> Running (pid=$pid)")
                        }
                    }
                } catch (e: Exception) {
                    // 探测失败静默，下一轮再试
                }
            }
        }
    }

    private fun startMonitor(context: Context) {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (true) {
                delay(HEALTH_CHECK_INTERVAL_MS)
                val p = port.value
                if (p <= 0) continue

                if (isHealthy(p)) continue

                // 健康检查失败：尝试重启（最多 3 次）
                restartCount++
                if (restartCount > MAX_RESTARTS) {
                    _state.value = HarnessState.Failed(
                        "连续崩溃 $MAX_RESTARTS 次：${extractCrashReason(context)}"
                    )
                    EnvBus.appendLine("[harness] 崩溃次数超限，停止自动重启")
                    monitorJob?.cancel()
                    break
                }
                _state.value = HarnessState.Restarting(restartCount, "健康检查失败")
                EnvBus.appendLine("[harness] 检测到异常（第 $restartCount 次），正在重启…")
                AppLogger.w(TAG, "健康检查失败，第 $restartCount 次重启")
                startOnce(context)?.let { (p, pid) ->
                    lastPort = p
                    _state.value = HarnessState.Running(p, pid)
                    EnvBus.appendLine("[harness] 重启成功：http://127.0.0.1:$p/ (pid=$pid)")
                    AppLogger.i(TAG, "Harness 重启成功 pid=$pid")
                } ?: run {
                    // 启动失败不立刻放弃，留给下一轮监控再试
                    _state.value = HarnessState.Restarting(restartCount, "重启失败，稍后重试")
                }
            }
        }
    }

    // ---------- 脚本执行（通过 PRootService 的 ShellSession） ----------

    /**
     * 在 PRoot 的 bash 会话中执行脚本并等待完成：
     *   - 脚本 stdout/stderr → $DSH_HOME/run/harness-script.log
     *   - 退出码 → $DSH_HOME/run/harness-script.exit（执行前先删除）
     * Kotlin 轮询 exit 文件（不解析 pty 终端流，避免历史输出误匹配）。
     * 返回 exitcode == 0。
     */
    private suspend fun runScriptAndWait(context: Context, script: String, timeoutMs: Long): Boolean {
        val session = PRootService.activeSession ?: run {
            Log.e(TAG, "PRoot 会话不可用")
            return false
        }
        val runDir = HarnessScripts.runDir(context)
        runDir.mkdirs()
        val exitFile = File(runDir, "harness-script.exit")
        exitFile.delete()

        val runPath = "/root/.dsh/run"
        val cmd = "bash /opt/prootbox-harness/scripts/$script > $runPath/harness-script.log 2>&1; echo \$? > $runPath/harness-script.exit"
        session.sendCommand(cmd)

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val code = readIntFile(exitFile)
            if (code != null) {
                if (code != 0) {
                    Log.e(TAG, "$script 退出码 $code")
                }
                return code == 0
            }
            delay(300)
        }
        Log.e(TAG, "$script 执行超时（${timeoutMs}ms）")
        return false
    }

    private suspend fun runScript(context: Context, script: String) {
        val session = PRootService.activeSession ?: return
        val runPath = "/root/.dsh/run"
        session.sendCommand("bash /opt/prootbox-harness/scripts/$script > $runPath/harness-script.log 2>&1")
    }

    /** @return null=运行中；非 null=等待失败的原因 */
    private suspend fun waitForProot(timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            when (val st = EnvBus.state.value) {
                is EnvState.Running -> return null
                // 环境明确失败（如 rootfs 解压出错）：立即返回，不傻等超时
                is EnvState.Error -> return "Linux 环境启动失败：${st.message}"
                else -> delay(500)
            }
        }
        return "PRoot 环境启动超时（${timeoutMs / 1000}s）"
    }

    // ---------- 健康检查（Android 侧） ----------

    /** dsh 没有独立 /health 端点（任意路径返回 SPA），
     *  健康判定 = 根路径 200 且 body 含 __DSH_BOOT__。 */
    private fun isHealthy(port: Int): Boolean {
        return try {
            val conn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
            conn.connectTimeout = HEALTH_TIMEOUT_MS
            conn.readTimeout = HEALTH_TIMEOUT_MS
            val code = conn.responseCode
            if (code == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                body.contains(BOOT_MARKER)
            } else false
        } catch (e: Exception) {
            false
        }
    }

    // ---------- 工具 ----------

    private fun readIntFile(f: File): Int? = try {
        f.readText().trim().toIntOrNull()
    } catch (e: Exception) {
        null
    }

    /** fix10：读日志尾部（排查崩溃），截断 + 过滤 ANSI/控制字符。 */
    private fun readLogTail(f: File, maxChars: Int = 2000): String? = try {
        if (!f.isFile) null
        else f.readText()
            .takeLast(maxChars)
            .replace(Regex("\\u001B\\[[0-9;?]*[a-zA-Z]"), "")
            .replace(Regex("[\\u0000-\\u0008\\u000B-\\u001F]"), " ")
            .trim()
            .takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        null
    }

    /** fix10：dsh 崩溃原因快照（优先 last-err，否则 dsh.log 尾部）。 */
    private fun extractCrashReason(context: Context): String {
        val run = HarnessScripts.runDir(context)
        val lastErr = readLogTail(File(run, HarnessScripts.RunFiles.LAST_ERR))
        val logTail = readLogTail(File(run, HarnessScripts.RunFiles.LOG))
        val seg = when {
            (lastErr ?: logTail)?.contains("ResetStdio", ignoreCase = true) == true ->
                "stdio EBADF（ResetStdio）"
            logTail?.contains("heap out of memory", ignoreCase = true) == true ->
                "Node 堆 OOM（已压至 1GB 上限）"
            else -> "详见 dsh.log"
        }
        return buildString {
            append(seg)
            logTail?.let {
                appendLine()
                append("---- dsh.log 尾部 ----")
                appendLine()
                append(it)
            }
        }
    }

    private fun MutableStateFlow<HarnessState>.mapPort(): StateFlow<Int> =
        map<HarnessState, Int> { s ->
            when (s) {
                is HarnessState.Running -> s.port
                is HarnessState.Starting -> s.port
                is HarnessState.Restarting -> lastPort
                else -> 0
            }
        }.stateIn(scope, SharingStarted.Eagerly, 0)
}