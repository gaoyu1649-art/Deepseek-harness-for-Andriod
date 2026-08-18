#!/bin/sh
# verify-syntax.sh - 检查 start-harness.sh 语法
cp /data/user/0/com.prootbox.app/files/linux/rootfs/opt/prootbox-harness/scripts/start-harness.sh /tmp/start-verify.sh
# Replace HARNESS_RUN placeholder for standalone syntax check
sed -i 's/$HARNESS_RUN/\/root\/.dsh\/run/g' /tmp/start-verify.sh
sed -i 's/$HARNESS_ROOT/\/root\/.dsh/g' /tmp/start-verify.sh
sed -i 's/$NODE_HOME/\/usr\/local\/node/g' /tmp/start-verify.sh
# Provide HARNESS_RUN_FILE placeholder
sed -i 's/"$HARNESS_RUN_FILE"/"\/root\/.dsh\/run\/dsh.pid"/g' /tmp/start-verify.sh
sed -i 's/\$HARNESS_RUN_FILE/\/root\/.dsh\/run\/dsh.pid/g' /tmp/start-verify.sh
# Use built-in sh -n syntax check
sh -n /tmp/start-verify.sh && echo "[OK] 语法检查通过" || echo "[FAIL]"
echo "===== Line 40-56（apply-upgrades + hook） ====="
sed -n '40,56p' /tmp/start-verify.sh
