#!/usr/bin/env bash
# patch-start.sh - 在 start-harness.sh 中插入 install-6-plugins 调用
START="/data/user/0/com.prootbox.app/files/linux/rootfs/opt/prootbox-harness/scripts/start-harness.sh"

if grep -q 'install-6-plugins' "$START"; then
  echo "已打过补丁，跳过"
  exit 0
fi

# 用 awk 在指定锚点后插入
ANCHOR='log "升级补丁应用失败（不阻断启动，详见 upgrade.log）"'
awk -v anchor="$ANCHOR" '
{
  print
  if (found == 0 && index($0, anchor) > 0) {
    found = 1
    print ""
    print "# --------------------------------------------------------------------------"
    print "# v1.5.1 hook：启动前自动同步安装 6 个社区插件（仅缺失时补齐；幂等；"
    print "# 网络不可达不阻断 dsh 启动；详见 install-6-plugins.log）。"
    print "# --------------------------------------------------------------------------"
    print "if [ -f \"/opt/prootbox-harness/scripts/install-6-plugins.sh\" ]; then"
    print "    bash /opt/prootbox-harness/scripts/install-6-plugins.sh > \"$HARNESS_RUN/install-6-plugins.log\" 2>&1 || \\"
    print "        log \"install-6-plugins 失败（详见 install-6-plugins.log）\""
    print "fi"
    print ""
  }
}
' "$START" > "$START.new" && mv "$START.new" "$START"

echo "已插入 install-6-plugins 调用"
echo
echo "===== 新增内容预览（前后行） ====="
grep -B 1 -A 12 '升级补丁应用失败' "$START" | head -25
