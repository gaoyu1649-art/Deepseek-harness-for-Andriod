package com.prootbox.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import com.prootbox.app.lifecycle.EnvClient
import com.prootbox.app.lifecycle.HeartbeatJobService
import com.prootbox.app.shizuku.ShizukuManager
import com.prootbox.app.shizuku.ShizukuPrivilegedService

/**
 * 应用入口：
 *   - Shizuku 客户端（状态监听 + 审计数据库）
 *   - 主进程状态客户端（EnvClient，轮询 :prroot 的 state.json）
 *   - 心跳守护任务（JobScheduler 15min，进程被回收后由系统调度拉起）
 *   - fix11：进程级内存压力响应（ComponentCallbacks2）
 */
class ProotBoxApp : Application() {

    companion object { private const val TAG = "ProotBoxApp" }

    override fun onCreate() {
        super.onCreate()
        ShizukuManager.initialize(this)
        ShizukuPrivilegedService.initialize(this)
        EnvClient.start(this)
        HeartbeatJobService.schedule(this)
        registerComponentCallbacks(MemoryPressureCallbacks)
    }

    /**
     * fix11：内存压力分级响应。
     *
     * 原则：PRoot/dsh 在独立进程 :prroot（FGS 高优先级 + oom_score_adj 优化），
     * 不受本回调管辖；这里只管主进程自己，且只做轻量动作。
     *
     * 分级（注意 Application 级与 Activity 级 level 语义不同，logcat 常见的
     * level=20 在 Application 语境是 UI_HIDDEN，非"内存耗尽"）：
     *   >= TRIM_MEMORY_MODERATE(15)（App 级）-> 清 WebView 缓存 + 通知页面降级
     *   其余（UI_HIDDEN/BACKGROUND 等）-> 只记日志，不主动销毁 WebView
     *
     * 为什么不在 UI_HIDDEN 时主动销毁 WebView：主动销毁后系统未必回收渲染
     * 进程（我们刚把它 inflate 出来），反而多一次昂贵重建；系统真要回收时
     * onRenderProcessGone 恢复链已闭环（销毁->500ms->重建->重载）。
     *
     * WebView 实际操作经 HarnessWebViewScreenHost 事件桥转发到 Compose 持有侧
     * 执行，进程级单例不持有 WebView 引用，防泄漏。
     */
    private object MemoryPressureCallbacks : ComponentCallbacks2 {
        // v1.5.0：已移除内置 WebView（外部浏览器方案），内存压力只记日志，
        // 不再向页面转发降级事件。
        override fun onTrimMemory(level: Int) {
            Log.i(TAG, "onTrimMemory: level=$level")
        }

        override fun onLowMemory() {
            Log.w(TAG, "onLowMemory")
        }

        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
    }
}