#!/usr/bin/env bash
#
# install-harness.sh — 配置并校验 DeepSeek Harness 部署
#
# 职责分工（与 Kotlin 侧配合）：
#   Kotlin（HarnessScripts）：
#     - 释放本目录脚本/配置模板到 $HARNESS_ROOT
#     - 用内置 libzstd 把 assets/harness/offline/dsh-offline.tar.zst
#       解压到 $NODE_HOME（/usr/local/node）——rootfs 内没有 zstd 命令，
#       所以解压必须在 Android 侧完成
#   Shell（本脚本）：
#     - 在线兜底安装（无离线包时；Android 上 node-pty 会编译失败并提示）
#     - 初始化 web profile（首次运行生成模板）
#     - 预置 cordis.patch.yml / .credentials.yaml / settings.yaml
#     - 校验配置组合树
#
# 幂等：已安装且版本正确时跳过安装步骤。
#
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=harness-env.sh
. "$SCRIPT_DIR/harness-env.sh"

DSH_VERSION="${DSH_VERSION:-0.1.0-rc.6}"
CONFIG_DIR="$HARNESS_ROOT/config"

DSH_BIN="$NODE_HOME/bin/dsh"
DSH_PKG_DIR="$NODE_HOME/lib/node_modules/@deepseek-ai/dsh"

# ---------------------------------------------------------------------------
# 1. 安装检测：离线包已由 Kotlin 解压到 $NODE_HOME；缺失时在线兜底
# ---------------------------------------------------------------------------
if [ ! -x "$DSH_BIN" ] || [ ! -d "$DSH_PKG_DIR" ]; then
    log "未检测到离线安装，尝试在线安装（npm registry: $(npm config get registry 2>/dev/null || echo unknown)）"
    log "注意：Android PRoot 环境缺少编译工具链，node-pty 原生模块可能编译失败；"
    log "      强烈建议使用离线包（tools/pack-dsh-offline.sh 在打包机生成）。"
    npm install -g --allow-scripts=@deepseek-ai/dsh-subprocess-local,koffi,node-pty,@google/genai,protobufjs \
        "@deepseek-ai/dsh@${DSH_VERSION}" || die "npm install 失败（详见上方输出）"
    npty="$DSH_PKG_DIR/node_modules/node-pty"
    if [ -d "$npty" ] && [ ! -f "$npty/build/Release/pty.node" ]; then
        (cd "$npty" && npx node-gyp rebuild) \
            || log "警告：node-pty 编译失败（缺少 gcc/make/python3）。请使用离线包。"
    fi
else
    log "检测到已安装 dsh（$("$DSH_BIN" --version 2>/dev/null)），跳过安装"
fi

# ---------------------------------------------------------------------------
# 2. 版本验证
# ---------------------------------------------------------------------------
"$DSH_BIN" --version >/dev/null 2>&1 || die "dsh 不可用（dsh --version 失败）"
log "dsh 版本：$("$DSH_BIN" --version)"

# ---------------------------------------------------------------------------
# 3. 初始化 web profile（首次运行自动生成 profiles/web 模板）
# ---------------------------------------------------------------------------
if [ ! -d "$DSH_HOME/profiles/web" ]; then
    log "初始化 web profile（首次运行生成模板）…"
    cd /root && timeout 60 "$DSH_BIN" --profile web --dump-config >/dev/null 2>&1 \
        || log "警告：web profile 预初始化未完成（可能是插件加载问题，见上方输出）"
fi

# ---------------------------------------------------------------------------
# 4. 预置配置
# ---------------------------------------------------------------------------
# 4.1 profile 用户层 patch（端口/工作区/模型/工具开关）
if [ -d "$DSH_HOME/profiles/web" ] && [ -f "$CONFIG_DIR/cordis.patch.yml.tpl" ]; then
    cp -f "$CONFIG_DIR/cordis.patch.yml.tpl" "$DSH_HOME/profiles/web/cordis.patch.yml"
    log "已写入 $DSH_HOME/profiles/web/cordis.patch.yml"
fi

# 4.2 凭证模板（API Key 留空，由用户在 Web UI 或该文件填写）
if [ ! -f "$DSH_HOME/.credentials.yaml" ] && [ -f "$CONFIG_DIR/credentials.yaml.tpl" ]; then
    cp -f "$CONFIG_DIR/credentials.yaml.tpl" "$DSH_HOME/.credentials.yaml"
    log "已写入 $DSH_HOME/.credentials.yaml（API Key 留空）"
fi

# 4.3 设置模板（权限预设等）
if [ ! -f "$DSH_HOME/settings.yaml" ] && [ -f "$CONFIG_DIR/settings.yaml.tpl" ]; then
    cp -f "$CONFIG_DIR/settings.yaml.tpl" "$DSH_HOME/settings.yaml"
    log "已写入 $DSH_HOME/settings.yaml"
fi

# 4.4 工作区目录
mkdir -p "${HARNESS_WORKSPACE:-/root/workspace}"
log "工作区目录就绪：${HARNESS_WORKSPACE:-/root/workspace}"

# 4.5 node-pty 原生模块补齐（fix23/v1.3.8）——
#     插件（dsh-better-sidebar / dsh-tui）装在 profile 里的 node-pty
#     （npm 包自带 prebuild 仅 win32/darwin），缺 Linux ARM64 的
#     build/Release/pty.node → dsh 前端提示"终端依赖 node-pty 加载失败"
#     并要求手动执行 install.sh --repair。这里自动把主 dsh 离线包内
#     已编译的 arm64 pty.node（同版本，ABI 兼容）复制到 profile 的
#     node-pty，免手动干预。幂等：目标存在即跳过。
PROFILE_NPTY="$DSH_HOME/profiles/web/node_modules/node-pty"
MAIN_PTY="$DSH_PKG_DIR/node_modules/node-pty/build/Release/pty.node"
if [ -d "$PROFILE_NPTY" ] && [ -f "$MAIN_PTY" ]; then
    if [ ! -f "$PROFILE_NPTY/build/Release/pty.node" ]; then
        mkdir -p "$PROFILE_NPTY/build/Release"
        cp -f "$MAIN_PTY" "$PROFILE_NPTY/build/Release/pty.node"
        log "已复制 node-pty arm64 原生模块到 profile node-pty"
    else
        log "node-pty 原生模块已存在，跳过"
    fi
fi

# ---------------------------------------------------------------------------
# 4.6 dsh-permission-presets 兜底补丁（fix26/v1.5.0）——
#     dsh rc.6+ 的权限插件构造时校验 sandbox/approval 组合是否匹配预设
#     （derive(EMPTY_KNOBS)），不匹配即抛
#     "permission: composed sandbox and approval defaults match no preset"
#     导致 dsh 启动即崩（本设备实测：bash-sandbox 降级补丁 + Android
#     环境组合非标准预设）。兜底：组合不匹配（custom）时回落为
#     danger-full-access（全权限），并打印 [pb-fix] 日志便于排查。
#     幂等：已含 pb-fix 标记即跳过。纯 JS 文本替换，不依赖 python。
# ---------------------------------------------------------------------------
PERM_PRESETS="$DSH_PKG_DIR/node_modules/@deepseek-ai/dsh-permission-presets/lib/index.js"
if [ -f "$PERM_PRESETS" ] && ! grep -q "pb-fix" "$PERM_PRESETS" 2>/dev/null; then
    if node -e '
const fs = require("fs");
const p = process.argv[1];
let d = fs.readFileSync(p, "utf8");
let changed = false;
const o1 = "const defaultPreset = config.defaultPreset ?? inferredDefault;";
const n1 = "let defaultPreset = config.defaultPreset ?? inferredDefault;";
if (d.includes(o1)) { d = d.replace(o1, n1); changed = true; }
const o2 = "if (defaultPreset === \"custom\") throw new Error(\"permission: composed sandbox and approval defaults match no preset; configure defaultPreset explicitly\");";
const n2 = "if (defaultPreset === \"custom\") { defaultPreset = \"danger-full-access\"; console.error(\"[pb-fix] permission preset fallback -> danger-full-access (composed=\" + inferredDefault + \")\"); }";
if (d.includes(o2)) { d = d.replace(o2, n2); changed = true; }
if (changed) { fs.writeFileSync(p, d); console.log("PATCHED"); } else { console.log("NO-ANCHOR"); }
' "$PERM_PRESETS" | grep -q PATCHED; then
        log "dsh-permission-presets 兜底补丁已应用（custom→danger-full-access）"
    else
        log "警告：dsh-permission-presets 补丁锚点不匹配，跳过（版本可能已变更）"
    fi
else
    log "dsh-permission-presets 补丁已存在或文件缺失，跳过"
fi

# ---------------------------------------------------------------------------
# 4.7 持久 bash 提示符识别加固（fix28/社区 bug，2026-08-18）——
#     论坛报告：底层与上层提示符暗号不匹配导致系统无法识别命令结束，
#     被迫等待超时兜底（实测 3.5s）。dsh-tool-bash-persistent 用
#     SHELL_PROMPT="__DSH_PERSISTENT_BASH_PROMPT__ " 识别命令完成，
#     但 stripPrompt 硬编码 slice(0,-31)、promptCompleted 只精确匹配，
#     底层 PS1 输出带尾部空白/CRLF/颜色转义码时即匹配失败 → 等超时。
#     修复：① 裁剪长度改常量；② 结束判定放宽（容忍尾部转义/空白）。
#     幂等：文件含 PB-PROMPTFIX 标记即跳过。
# ---------------------------------------------------------------------------
PERM_BASH="$DSH_PKG_DIR/node_modules/@deepseek-ai/dsh-tool-bash-persistent/lib/index.js"
if [ -f "$PERM_BASH" ] && ! grep -q "PB-PROMPTFIX" "$PERM_BASH" 2>/dev/null; then
    if node "$SCRIPT_DIR/fix-persistent-prompt.js" "$PERM_BASH" | grep -q PATCHED; then
        log "持久 bash 提示符识别加固补丁已应用（PB-PROMPTFIX）"
    else
        log "警告：持久 bash 提示符补丁未应用（版本锚点可能不匹配）"
    fi
else
    log "持久 bash 提示符补丁已存在或文件缺失，跳过"
fi

# ---------------------------------------------------------------------------
# 4.8 dsh-scope 双副本 identity 修复（fix29/社区 #3148，2026-08-18）——
#     rc.6/rc.7 在"engine 与 profile 各装一份 dsh-scope"时，Symbol()
#     产生的模块局部 identity 不共享 → 新建/恢复会话报
#     "agent-presets: refusing to compose an unscoped context"。
#     官方一行修复：Symbol('dsh.scope') → Symbol.for('dsh.scope')
#     （全局注册表，跨副本共享）。幂等：含 Symbol.for 即跳过。
# ---------------------------------------------------------------------------
DSH_SCOPE="$DSH_PKG_DIR/node_modules/@deepseek-ai/dsh-scope/lib/index.js"
if [ -f "$DSH_SCOPE" ] && grep -q "Symbol('dsh.scope')" "$DSH_SCOPE" 2>/dev/null; then
    if node -e '
const fs = require("fs");
const p = process.argv[1];
let d = fs.readFileSync(p, "utf8");
const o = "const kScope = Symbol(\x27dsh.scope\x27)";
const n = "const kScope = Symbol.for(\x27dsh.scope\x27)";
if (d.includes(o)) { fs.writeFileSync(p, d.replace(o, n)); console.log("SCOPE-PATCHED"); }
else { console.log("SCOPE-ANCHOR-MISS"); }
' "$DSH_SCOPE" | grep -q SCOPE-PATCHED; then
        log "dsh-scope Symbol.for 补丁已应用（跨副本会话修复）"
    else
        log "警告：dsh-scope 补丁锚点未匹配，跳过（版本可能已变更）"
    fi
else
    log "dsh-scope 无需补丁（已 Symbol.for 或文件缺失）"
fi

# ---------------------------------------------------------------------------
# 5. 配置校验（dump 组合树，确保 patch 语法正确）
# ---------------------------------------------------------------------------
if ! timeout 60 "$DSH_BIN" --profile web --dump-config >/dev/null 2>&1; then
    die "配置校验失败（dsh --dump-config 报错），请检查 cordis.patch.yml 语法"
fi
log "配置校验通过（cordis 组合树可正常加载）"

# ---------------------------------------------------------------------------
# 6. 前端 boot 看门狗注入（fix：dsh rc.6 前端 boot 静默挂起 → 黑屏无反馈）
#
#    根因：dsh web 前端 shell bundle 在 qm.run() 里 await s.await()
#    （cordis 客户端 loader 等待全部 client 插件 active）。某个插件
#    <script> 加载或服务注入永不 settle 时，Promise 永久挂起，页面停在
#    spinner/空 #root，且无任何 console 输出。
#
#    做法：把 boot-watchdog.js 内联注入 dsh-web-frontend 的 index.html
#    <head> 内、主 module script 之前。看门狗负责：
#      - 三层定位故障（__DSH_BOOT__ / __DSH_MODULES__ / #root DOM 复杂度）
#      - 挂起超时自动 reload（≤2 次，sessionStorage 计数）
#      - 最终失败显示可见错误（不再黑屏）
#      - 转发 window error / unhandledrejection → console（WebView 转 logcat）
#    幂等：index.html 已含 __PROOTBOX_WATCHDOG__ 标记时跳过。
# ---------------------------------------------------------------------------
WATCHDOG_JS="$HARNESS_ROOT/scripts/boot-watchdog.js"
FRONTEND_INDEX="$(find "$NODE_HOME/lib/node_modules" -path '*@deepseek-ai/dsh-web-frontend/dist/index.html' 2>/dev/null | head -n 1)"
if [ -z "$FRONTEND_INDEX" ]; then
    # 非平铺 node_modules 布局时退而用 node 解析（与服务端 resolveDistIndex 同源）
    FRONTEND_INDEX="$(cd /root 2>/dev/null && node -e '
        try { process.stdout.write(require.resolve("@deepseek-ai/dsh-web-frontend/dist/index.html")); }
        catch (e) { process.exit(1); }
    ' 2>/dev/null)"
fi
if [ -n "$FRONTEND_INDEX" ] && [ -f "$WATCHDOG_JS" ]; then
    if grep -q '__PROOTBOX_WATCHDOG__' "$FRONTEND_INDEX" 2>/dev/null; then
        log "boot 看门狗已注入，跳过"
    else
        node - "$FRONTEND_INDEX" "$WATCHDOG_JS" <<'NODE_EOF'
const fs = require("fs");
const [indexPath, watchdogPath] = process.argv.slice(2);
let html = fs.readFileSync(indexPath, "utf8");
if (html.includes("__PROOTBOX_WATCHDOG__")) process.exit(0);
const wd = fs.readFileSync(watchdogPath, "utf8");
html = html.replace(/<head>/i, "<head><script>" + wd + "</" + "script>");
fs.writeFileSync(indexPath, html);
NODE_EOF
        log "已注入 boot 看门狗到 $FRONTEND_INDEX"
    fi
else
    log "跳过 boot 看门狗注入（未找到 index.html 或看门狗脚本）"
fi

log "安装完成。启动：bash $SCRIPT_DIR/start-harness.sh"
exit 0