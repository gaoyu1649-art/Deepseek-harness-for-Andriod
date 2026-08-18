#!/usr/bin/env bash
# Revert: 删掉之前插入的 install-6-plugins 块（保留 start-harness.sh 原状）
START="/data/user/0/com.prootbox.app/files/linux/rootfs/opt/prootbox-harness/scripts/start-harness.sh"

# 找到 v1.5.1 hook 注释块起点到单独 fi 行，删除整段
awk '
/^# v1\.5\.1 hook：启动前自动同步安装 6 个社区插件/ { skip = 1; next }
skip == 1 && /^fi$/ && inskip == 1 {
  inskip = 0
  next
}
skip == 1 {
  inskip = 1
  next
}
{ print }
' "$START" > "$START.new" && mv "$START.new" "$START"

# 把多余的孤立 fi 也移除（多余那行 fi）
grep -n "^fi$" "$START" | awk -F: '$1 > 40 && $1 < 60' | head -5
echo "Reverted. Patched block removed."
echo
echo "===== 修订前后对照（38-50 行） ====="
sed -n '38,50p' "$START"
