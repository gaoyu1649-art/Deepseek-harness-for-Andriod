# -*- coding: utf-8 -*-
"""
dsh-offline v1.1.0 重打包：累计应用以下上游补丁（锚点严格校验，缺一即失败）：
  P1 (#2656-1) dsh-terminal-bash/lib/index.js  CONTROLLED_PROMPT 'dsh> ' -> '__DSH_PERSISTENT_BASH_PROMPT__ '
  P2 (#2656-2) dsh-terminal-bash/lib/index.js  提示符尾预算 6 -> CONTROLLED_PROMPT.length
  P3 (#2900)   dsh-agent-loop/lib/index.js     请求边界兜底 healDanglingToolCalls（悬空 tool_calls 会话 400 卡死）
  P4 (#2898)   dsh/lib/bin.js                  启动/解析错误不再静默 exit(1)，打印诊断
输出：_env/dsh-offline-v110.tar.zst（人工校验后覆盖 src 资产）
"""
import zstandard, tarfile, io, sys, os, hashlib

SRC = 'src_lite/app/src/main/assets/harness/offline/dsh-offline.tar.zst'
DST = '_env/dsh-offline-v110.tar.zst'
BASE = 'usr/local/node/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/'

# (成员名, 旧串, 新串, 期望出现次数)
PATCHES = [
    (BASE + 'dsh-terminal-bash/lib/index.js',
     'const CONTROLLED_PROMPT = "dsh> ";',
     'const CONTROLLED_PROMPT = "__DSH_PERSISTENT_BASH_PROMPT__ ";',
     1),
    (BASE + 'dsh-terminal-bash/lib/index.js',
     'const remaining = Math.max(0, 6 - this.promptTail.length);',
     'const remaining = Math.max(0, CONTROLLED_PROMPT.length - this.promptTail.length);',
     1),
    (BASE + 'dsh-agent-loop/lib/index.js',
     'const { request, preparedCall } = await this.buildRequest(turn, step, assembly.tools, system, this.session.deriveMessages(), signal);',
     'const { request, preparedCall } = await this.buildRequest(turn, step, assembly.tools, system, healDanglingToolCalls(this.session.deriveMessages()), signal);',
     1),
    (BASE + 'dsh/lib/bin.js',
     '\t\treturn process.exit(error instanceof CommanderError ? error.exitCode : 1);',
     '\t\tif (error instanceof CommanderError) return process.exit(error.exitCode);\n\t\tconsole.error("[dsh] argument resolution failed:", error);\n\t\treturn process.exit(1);',
     1),
]
# bin.js 位于 @deepseek-ai/dsh 包根（非其 node_modules 下）
PATCHES.append((
    'usr/local/node/lib/node_modules/@deepseek-ai/dsh/lib/bin.js',
    '\t\treturn process.exit(error instanceof CommanderError ? error.exitCode : 1);',
    '\t\tif (error instanceof CommanderError) return process.exit(error.exitCode);\n\t\tconsole.error("[dsh] argument resolution failed:", error);\n\t\treturn process.exit(1);',
    1,
))

# agent-loop 助手函数插入：锚点为类声明注释块
HEAL_HELPER_ANCHOR = '/** Drives one session through turn and step boundaries. */'
HEAL_HELPER = '''/**
* Request-boundary guard for the "dangling tool_calls" crash family (upstream
* Discussion #2900): a tool execution crash can close a turn with an error
* BEFORE the recorded tool/call receives its tool/result, leaving an assistant
* tool_calls block that no tool message answers. Sending that history to the
* provider fails every later request with HTTP 400 ("assistant message with
* 'tool_calls' must be followed by tool messages"). This helper injects an
* isError tool-result message right after the affected assistant message,
* purely in the in-memory request — the durable log is untouched, so the
* repair is idempotent and zero-risk.
*/
function healDanglingToolCalls(messages) {
	const allResults = /* @__PURE__ */ new Set();
	for (const message of messages) if (message.role === "user" && message.source?.kind === "tool" && typeof message.source.callId === "string") allResults.add(message.source.callId);
	const healed = [];
	for (const message of messages) {
		healed.push(message);
		if (message.role !== "assistant") continue;
		for (const block of message.content ?? []) {
			if (block.type !== "tool-call" || allResults.has(block.id)) continue;
			healed.push(createToolResultMessage({
				callId: block.id,
				content: [{
					type: "text",
					text: "Error: this tool call's execution was interrupted and its result was lost when the harness closed the turn on an error. If the operation may have side effects, verify external state before retrying; do not retry blindly."
				}],
				isError: true
			}));
			allResults.add(block.id);
		}
	}
	return healed;
}
'''

def apply_patches(member_name, data):
    """返回打补丁后的 bytes；无匹配补丁则原样返回。"""
    if member_name == BASE + 'dsh-agent-loop/lib/index.js':
        anchor = HEAL_HELPER_ANCHOR
        if anchor.encode('utf-8') not in data:
            raise SystemExit(f'FATAL: heal helper anchor not found in {member_name}')
        s = data.decode('utf-8')
        if s.count(anchor) != 1:
            raise SystemExit(f'FATAL: heal helper anchor appears {s.count(anchor)}x in {member_name}')
        s = s.replace(anchor, HEAL_HELPER + '\n' + anchor, 1)
        data = s.encode('utf-8')
    out = data
    for name, old, new, expect in PATCHES:
        if name != member_name:
            continue
        s = out.decode('utf-8')
        n = s.count(old)
        if n != expect:
            raise SystemExit(f'FATAL: anchor count mismatch in {name}: found {n}, expected {expect}\n  anchor: {old[:80]}...')
        s = s.replace(old, new, expect)
        out = s.encode('utf-8')
        print(f'  PATCHED {name} ({len(out)} bytes)')
    return out

patched_count = 0
total = 0
out_size = 0
checksums = {}

with open(SRC, 'rb') as fin:
    dctx = zstandard.ZstdDecompressor()
    cctx = zstandard.ZstdCompressor(level=15)
    with open(DST, 'wb') as fout:
        with cctx.stream_writer(fout) as zwriter:
            with dctx.stream_reader(fin) as reader:
                with tarfile.open(fileobj=reader, mode='r|') as tf:
                    with tarfile.open(fileobj=zwriter, mode='w|') as tw:
                        for m in tf:
                            total += 1
                            if m.isreg():
                                data = tf.extractfile(m).read()
                                patched = apply_patches(m.name, data)
                                if patched is not data:
                                    patched_count += 1
                                out_size += len(patched)
                                ti = tarfile.TarInfo(name=m.name)
                                ti.size = len(patched)
                                ti.mode = m.mode
                                ti.mtime = m.mtime
                                ti.type = m.type
                                ti.uid = m.uid
                                ti.gid = m.gid
                                ti.uname = m.uname
                                ti.gname = m.gname
                                tw.addfile(ti, io.BytesIO(patched))
                            else:
                                tw.addfile(m)

print('total members:', total)
print('patched members:', patched_count)
print('output:', DST, f'({out_size:,} bytes decompressed)')
if patched_count == 0:
    raise SystemExit('FATAL: nothing was patched')
