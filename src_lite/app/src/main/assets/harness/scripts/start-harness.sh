#!/usr/bin/env bash
#
# start-harness.sh — 启动 dsh web（端口自动避让 + 健康检查 + PID 落盘）
#
# 行为：
#   1. 端口探测：从 3080 起依次尝试，找到空闲端口（dsh 自身不会自动换端口，
#      端口冲突时直接崩溃，所以必须在启动前探测）
#   2. 以 nohup 方式后台启动 `dsh web --host 127.0.0.1 --port $PORT`
#      —— 通过 `bash -c 'echo $$ > pid; exec dsh ...'` 保证 pid 文件
#         记录的就是 dsh 进程的真实 PID
#   3. 健康检查：轮询 http://127.0.0.1:$PORT/ 直到返回 200 且页面包含
#      __DSH_BOOT__ 特征（dsh 没有独立 /health 端点，任何路径都是 SPA）
#   4. 输出 HARNESS_READY port=<端口> pid=<PID> 供上层解析
#
# 失败时输出 HARNESS_ERROR <原因> 并清理残留。
#
set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=harness-env.sh
. "$SCRIPT_DIR/harness-env.sh"

DSH_BIN="$NODE_HOME/bin/dsh"
PID_FILE="$HARNESS_RUN/dsh.pid"
PORT_FILE="$HARNESS_RUN/dsh.port"
LOG_FILE="$HARNESS_RUN/dsh.log"

# 已运行则直接输出当前状态
if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE" 2>/dev/null)" 2>/dev/null; then
    PORT="$(cat "$PORT_FILE" 2>/dev/null || echo unknown)"
    log "dsh 已在运行（pid=$(cat "$PID_FILE"), port=$PORT）"
    echo "HARNESS_READY port=$PORT pid=$(cat "$PID_FILE")"
    exit 0
fi

[ -x "$DSH_BIN" ] || die "dsh 未安装（请先运行 install-harness.sh）"

# ---------------------------------------------------------------------------
# v1.1.0 升级接口：启动前应用设备端升级补丁（幂等，失败不阻断启动）
#   升级包位置：/mnt/sdcard/ProotBox/upgrades/manifest.json
#   （详情见 apply-upgrades.js 文件头注释；日志 -> $HARNESS_RUN/upgrade.log）
# ---------------------------------------------------------------------------
if [ -f "$HARNESS_ROOT/scripts/apply-upgrades.js" ]; then
    node "$HARNESS_ROOT/scripts/apply-upgrades.js" || log "升级补丁应用失败（不阻断启动，详见 upgrade.log）"
fi

# ---------------------------------------------------------------------------
# 端口探测（bash /dev/tcp；rootfs 无 curl/python，但 bash+node 一定有）
# ---------------------------------------------------------------------------
pick_port() {
    local port
    for port in $(seq "$DSH_PORT_START" "$DSH_PORT_END"); do
        if ! (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null; then
            echo "$port"
            return 0
        fi
        exec 3>&- 2>/dev/null || true
    done
    return 1
}

PORT="$(pick_port)" || die "端口 ${DSH_PORT_START}..${DSH_PORT_END} 全部被占用"

# ---------------------------------------------------------------------------
# 启动（pid 文件 = dsh 真实 pid）
#
# fix10 stdio 三件套（修 Node::ResetStdio EBADF 根因）：
#   < /dev/null    stdin 脱离 pty -- 之前只重定向了 stdout/stderr，stdin 仍
#                  挂在控制终端上，dsh 内部交互式探测读 stdin 触发 EBADF，
#                  Node 24 启动时 ResetStdio() 兜底重开 /dev/null，在 PRoot
#                  ptrace 环境下 open 失败导致 abort。从源头禁读最可靠。
#   setsid         脱离 pty 会话组，切掉 SIGHUP 传播链
#                  （ubuntu-base 含 util-linux，setsid 必在）
#
# 子 shell：先写自身 PID（= 随后 exec 的 dsh PID），再替换为 dsh。
# 注意：必须用 $BASHPID 而不是 $$ -- POSIX 规定子 shell 中 $$ 仍是
# 父 shell 的 PID，会导致 pid 文件记录错误、stop 杀不到进程。
# ---------------------------------------------------------------------------
log "启动 dsh web -> http://127.0.0.1:$PORT"
rm -f "$PID_FILE" "$PORT_FILE"
(
    echo "$BASHPID" > "$PID_FILE"
    # v1.5.0：全权限改由 ~/.dsh/settings.yaml 的 permission.defaultPreset
    # 配置（dsh 官方机制，rc.6+ 插件只认 settings.yaml，环境变量无效）
    exec setsid "$DSH_BIN" --profile web --host 127.0.0.1 --port "$PORT" \
        < /dev/null
) >>"$LOG_FILE" 2>&1 &

# 等待 pid 文件出现
for _ in $(seq 1 20); do
    [ -s "$PID_FILE" ] && break
    sleep 0.2
done
PID="$(cat "$PID_FILE" 2>/dev/null || echo 0)"
[ "$PID" -gt 0 ] 2>/dev/null || { echo "HARNESS_ERROR 进程启动失败"; exit 1; }

# ---------------------------------------------------------------------------
# 健康检查（Node 24 内置 fetch）
# ---------------------------------------------------------------------------
health_check() {
    node -e '
        const port = process.argv[1];
        const deadline = Date.now() + 60000;
        const tick = () => {
            fetch(`http://127.0.0.1:${port}/`, { signal: AbortSignal.timeout(3000) })
                .then(r => Promise.all([r.status, r.text()]))
                .then(([status, body]) => {
                    if (status === 200 && body.includes("__DSH_BOOT__")) process.exit(0);
                    else if (Date.now() < deadline) setTimeout(tick, 1000);
                    else process.exit(1);
                })
                .catch(() => Date.now() < deadline ? setTimeout(tick, 1000) : process.exit(1));
        };
        tick();
    ' "$PORT"
}

log "健康检查（http://127.0.0.1:$PORT/，最长 60s）…"
if health_check; then
    echo "$PORT" > "$PORT_FILE"
    log "就绪：port=$PORT pid=$PID"
    echo "HARNESS_READY port=$PORT pid=$PID"
    exit 0
else
    log "健康检查失败"
    # 清理残留进程
    kill -TERM "$PID" 2>/dev/null || true
    sleep 2
    kill -KILL "$PID" 2>/dev/null || true
    rm -f "$PID_FILE" "$PORT_FILE"
    # fix10：dsh.log 尾部转存固定文件，供 Kotlin 端提取真实崩溃原因上报
    tail -40 "$LOG_FILE" > "$HARNESS_RUN/dsh.last-err" 2>/dev/null || true
    echo "HARNESS_ERROR 健康检查超时（60s），dsh 日志见 $LOG_FILE"
    exit 1
fi