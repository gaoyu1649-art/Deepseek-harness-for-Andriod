# =============================================================================
# DeepSeek Harness 设置（$DSH_HOME/settings.yaml）
#
# ⚠️ 安全提示：permission.defaultPreset 控制 Agent 的权限预设。
#    - workspace-write（推荐）：Agent 只能在工作区内写文件
#    - danger-full-access：Agent 可写任意路径（含 /mnt/sdcard 全盘），
#      仅在可信设备/可信模型上启用
# =============================================================================

ui-onboarding:
  welcomeNoticeVersion: 2026-08-13.1

agent-presets:
  default: standard

permission:
  # v1.5.0：默认全权限 —— ProotBox 场景 Agent 需写 /mnt/sdcard 等任意路径，
  # 且 dsh rc.6+ 的权限插件要求 sandbox/approval 组合匹配预设，显式指定
  # danger-full-access（sandbox=danger + approval=never）避免启动崩溃
  defaultPreset: danger-full-access