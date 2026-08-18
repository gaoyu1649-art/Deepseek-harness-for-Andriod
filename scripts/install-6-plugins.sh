#!/usr/bin/env bash
# install-6-plugins.sh — ProotBox 平板版 dsh 一键装齐 6 个社区插件
#
# 调用方式（任选其一）：
#   1) 在 ProotBox App 控制面板底部命令输入框发送：
#        bash /opt/prootbox-harness/scripts/install-6-plugins.sh
#   2) 重启 dsh 自动触发（v1.5.1: start-harness.sh 已挂钩）
#
# 已装跳过，缺失补齐。web profile 装 5 个（dsh-web-ui 全家桶早已装好，
# 这里只补齐 modlens/better-sidebar/deep-whale/browser），dsh-TUI 是
# tui profile 单独处理。
set +u   # 关闭 nounset，避免 DSH_BIN/HARNESS_RUN 等在缺失时报错

# 复用 harness-env 提供 DSH_BIN / DSH_HOME 等变量（缺失时直接回退到默认）
. /opt/prootbox-harness/scripts/harness-env.sh 2>/dev/null || true

: "${DSH_BIN:=/usr/local/node/bin/dsh}"
: "${DSH_HOME:=/root/.dsh}"
: "${NODE_HOME:=/usr/local/node}"
: "${HARNESS_RUN:=/root/.dsh/run}"

export PATH="/usr/local/node/bin:/usr/bin:/bin:/usr/sbin:/sbin:/opt/prootbox-harness/scripts:$PATH"

# corepack / pnpm 兜底（部分镜像要求）
which corepack >/dev/null 2>&1 || true
corepack enable >/dev/null 2>&1 || true

LOG="$HARNESS_RUN/install-6-plugins.log"
mkdir -p "$HARNESS_RUN"
# 不直接重定向 stdout（保持 cd 等正常），用追加写日志的策略
exec > >(tee -a "$LOG") 2>&1

echo
echo "===== install-6-plugins.sh 开始（$(date '+%F %T')） ====="
echo "DSH_HOME=$DSH_HOME"
echo "DSH_BIN=$DSH_BIN"
echo "PATH=$PATH"
echo "node: $(node --version 2>/dev/null || echo NOT)"
echo "pnpm: $(pnpm --version 2>/dev/null || echo NOT)"
echo

run_plugin() {
  local label="$1"; shift
  echo "------------------------------------------------------------"
  echo "▶ $label"
  echo "  命令: dsh plugin $*"
  echo "------------------------------------------------------------"
  cd "$DSH_HOME" 2>/dev/null || cd /root/.dsh
  "$DSH_BIN" plugin "$@"
  local rc=$?
  echo "[$label] exit=$rc"
  echo
  return $rc
}

echo "===== 磁盘空间（安装前） ====="
df -h /root | head -2
echo

# ① modlens（视觉：纯文本模型秒变多模态）
if ! [ -d "$DSH_HOME/profiles/web/node_modules/@liustack/modlens" ]; then
  run_plugin "① modlens（@liustack/modlens@3.18.1）" --profile web add @liustack/modlens@3.18.1 || true
else
  echo "✓ modlens 已装，跳过"
fi

# ② better-sidebar（侧边栏 IDE 工作台）
if ! [ -d "$DSH_HOME/profiles/web/node_modules/dsh-better-sidebar" ]; then
  run_plugin "② DSH-better-sidebar" --profile web add dsh-better-sidebar@latest || true
else
  echo "✓ dsh-better-sidebar 已装，跳过"
fi

# ③ dsh-TUI（tui profile，单独 profile！）
if ! [ -d "$DSH_HOME/profiles/tui/node_modules/@deepseek-harness-tui/dsh-tui" ]; then
  echo "------------------------------------------------------------"
  echo "③ dsh-TUI（tui profile）"
  echo "  dsh plugin --profile tui add @deepseek-harness-tui/dsh-tui"
  echo "------------------------------------------------------------"
  "$DSH_BIN" plugin --profile tui add @deepseek-harness-tui/dsh-tui 2>&1 | tail -30
  echo "[dsh-TUI] exit=$?"
  echo
else
  echo "✓ dsh-TUI 已装，跳过"
fi

# ⑤ dsh-deep-whale（皮肤：git clone 子目录）
if ! [ -d "$DSH_HOME/profiles/web/node_modules/@dsh-external/dsh-client-ui-skin-maid-atelier" ]; then
  if ! [ -d /tmp/dsh-deep-whale ]; then
    echo "------------------------------------------------------------"
    echo "⑤ dsh-deep-whale（git clone 子目录）"
    echo "------------------------------------------------------------"
    git clone --depth 1 https://github.com/Small-tailqwq/dsh-deep-whale.git /tmp/dsh-deep-whale 2>&1 | tail -5
  fi
  if [ -d /tmp/dsh-deep-whale/maid-atelier ]; then
    run_plugin "  └─ maid-atelier 子目录" --profile web add /tmp/dsh-deep-whale/maid-atelier || true
  fi
else
  echo "✓ dsh-deep-whale 已装，跳过"
fi

# ⑥ dsh-browser（浏览器自动化：仅 dsh 侧，Chrome 扩展需手动装）
if ! [ -d "$DSH_HOME/profiles/web/node_modules/dsh-browser" ]; then
  run_plugin "⑥ dsh-browser（github:Lum1104/dsh-browser）" --profile web add github:Lum1104/dsh-browser || true
else
  echo "✓ dsh-browser 已装，跳过"
fi

echo "===== 安装完成。最终 web profile 包列表 ====="
ls "$DSH_HOME/profiles/web/node_modules" 2>/dev/null | head -40
echo
echo "===== tui profile ====="
ls "$DSH_HOME/profiles/tui/node_modules" 2>/dev/null | head -20 || echo "(无 tui profile)"
echo
echo "===== 下一步建议 ====="
echo "1) 插件全部装完后需要重启 dsh web 让插件加载到运行实例："
echo "     pkill -TERM -f 'dsh.*--profile web'   # ProotBox 会自动重启 dsh，重启时再次触发本脚本（已装跳过）"
echo "2) dsh-browser 还需要 Chrome 扩展（Lum1104/dsh-browser）："
echo "     Chrome -> chrome://extensions -> 开发者模式 -> 加载已解压扩展 -> 选 dsh-browser 子目录"
echo "3) 重新打开 Edge 浏览器访问 http://127.0.0.1:3080，硬刷新（Ctrl+Shift+R）"
echo
echo "===== 完成时间：$(date '+%F %T') ====="
