package com.prootbox.app.harness

import android.content.Context
import android.content.pm.PackageManager
import com.prootbox.app.core.AppLogger
import org.json.JSONObject
import java.io.File

/**
 * UpgradeManager — v1.1.0 升级接口的 Android 侧视图。
 *
 * 容器内由 scripts/apply-upgrades.js 执行设备端补丁（见该文件头注释），
 * 状态/日志落盘于 $HARNESS_RUN/upgrade-state.json 与 upgrade.log；
 * 本对象负责把状态呈现给 UI / JS 桥（幂等读取，不做任何写入）。
 */
object UpgradeManager {

    private const val TAG = "UpgradeManager"

    /** 应用版本展示名（正式版 v1.3.8）。 */
    val versionName: String
        get() = "1.5.0"

    val versionCode: Int
        get() = 39

    /** 完整展示名，如 "正式版 v1.3.8 (17)"。 */
    fun displayVersion(context: Context): String {
        val vc = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        } catch (t: Throwable) {
            versionCode
        }
        return "正式版 v$versionName (build $vc)"
    }

    /** 读取升级状态文件；无 → null。 */
    fun readState(context: Context): JSONObject? {
        val f = File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.UPGRADE_STATE)
        return try {
            if (f.exists()) JSONObject(f.readText()) else null
        } catch (t: Throwable) {
            AppLogger.w(TAG, "读取升级状态失败: ${t.message}")
            null
        }
    }

    /** 读取升级日志尾部（清控制字符）。 */
    fun readLogTail(context: Context, maxChars: Int = 4000): String {
        val f = File(HarnessScripts.runDir(context), HarnessScripts.RunFiles.UPGRADE_LOG)
        return try {
            if (!f.isFile) ""
            else f.readText().takeLast(maxChars)
                .replace(Regex("\\u001B\\[[0-9;?]*[a-zA-Z]"), "")
                .trim()
        } catch (t: Throwable) {
            ""
        }
    }

    /** 已应用补丁 id 列表。 */
    fun appliedPatchIds(context: Context): List<String> =
        readState(context)?.optJSONObject("applied")?.let { o ->
            o.keys().asSequence().toList()
        } ?: emptyList()

    /** JS 桥 JSON：{version, versionCode, upgradeDir, patches[], logTail}。 */
    fun bridgeJson(context: Context): String {
        val o = JSONObject()
            .put("version", versionName)
            .put("versionCode", versionCode)
            .put("patches", appliedPatchIds(context))
            .put("logTail", readLogTail(context, 2000))
        return o.toString()
    }
}
