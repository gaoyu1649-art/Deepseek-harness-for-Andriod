# -*- coding: utf-8 -*-
"""
dsh-offline v1.2.0 重打包：在 v1.1.0 资产（src 路径 dsh-offline.tar.zst）上
叠加以下新补丁（锚点严格校验，缺一即失败）：
  P5 (#2865-1) dsh-llm-pi-ai/lib/index.js    mapStopReason：非 Cerebras 提供方的
                 裸 400/413(no body) 不再误判为 CONTEXT_WINDOW_EXCEEDED
  P6 (#2865-2) dsh-llm-pi-ai/lib/index.js    classifyPiAiError：匹配扩宽到 400|413
                 （裸 413 归 INVALID_REQUEST 而非 PI_AI_ERROR）
  P7 (#2895-1) dsh-llm-deepseek/lib/index.js serializeMessages：tool-result 缺
                 tool_call_id 时退化为 user 文本，绝不产出畸形 tool 消息
  P8 (#2895-2) dsh-llm-pi-ai/lib/index.js    textOnlyContext 同款防御
  P9 (#2895-3) dsh-llm-pi-ai/lib/index.js    toPiContextWithImages 同款防御
  P10(#2824)   dsh-tool-fs/lib/index.js      read/read_image/write/edit 声明
                 timeoutMs=60s（fs 已转发 exec.signal，激活 timeout-policy）
输出：_env/dsh-offline-v120.tar.zst（人工校验后覆盖 src 资产）
"""
import zstandard, tarfile, io

SRC = 'src_lite/app/src/main/assets/harness/offline/dsh-offline.tar.zst'
DST = '_env/dsh-offline-v120.tar.zst'
BASE = 'usr/local/node/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/'

PATCHES = [
    # P5 (#2865-1)
    (BASE + 'dsh-llm-pi-ai/lib/index.js',
     '\tconst piAiOverflow = isContextOverflow(message, contextWindow);',
     '\tconst errorText = message.errorMessage ?? "";\n\tconst bareHttpNoBody = /^4(?:00|13)\\s*(?:status code)?\\s*\\(no body\\)/i.test(errorText);\n\tconst skipPiAiOverflow = bareHttpNoBody && message.provider !== "cerebras";\n\tconst piAiOverflow = !skipPiAiOverflow && isContextOverflow(message, contextWindow);',
     1),
    # P6 (#2865-2)
    (BASE + 'dsh-llm-pi-ai/lib/index.js',
     '\tif (/\\b400\\b|invalid.?request/i.test(message)) return "INVALID_REQUEST";',
     '\tif (/\\b4(?:00|13)\\b|invalid.?request/i.test(message)) return "INVALID_REQUEST";',
     1),
    # P7 (#2895-1) dsh-llm-deepseek
    ('usr/local/node/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-llm-deepseek/lib/index.js',
     '\t\tfor (const result of toolResults) wire.push({\n\t\t\trole: "tool",\n\t\t\ttool_call_id: result.toolCallId,\n\t\t\tcontent: flattenText(result.content) || "(no output)"\n\t\t});',
     '\t\tfor (const result of toolResults) {\n\t\t\t// #2895 防御：缺 tool_call_id 的 tool-result（边缘/历史损坏路径）退化为普通\n\t\t\t// user 文本，绝不产出畸形 {role:"tool"} 消息导致严格 OpenAI 兼容端点 400\n\t\t\tif (typeof result.toolCallId !== "string" || result.toolCallId === "") {\n\t\t\t\twire.push({\n\t\t\t\t\trole: "user",\n\t\t\t\t\tcontent: flattenText(result.content) || "(no output)"\n\t\t\t\t});\n\t\t\t\tcontinue;\n\t\t\t}\n\t\t\twire.push({\n\t\t\t\trole: "tool",\n\t\t\t\ttool_call_id: result.toolCallId,\n\t\t\t\tcontent: flattenText(result.content) || "(no output)"\n\t\t\t});\n\t\t}',
     1),
    # P8 (#2895-2) pi-ai textOnlyContext
    (BASE + 'dsh-llm-pi-ai/lib/index.js',
     '\t\tfor (const result of results) messages.push({\n\t\t\trole: "toolResult",\n\t\t\ttoolCallId: result.toolCallId,\n\t\t\ttoolName: toolNames.get(result.toolCallId) ?? "unknown",\n\t\t\tcontent: [{\n\t\t\t\ttype: "text",\n\t\t\t\ttext: toolResultText(result.content) || "(no output)"\n\t\t\t}],\n\t\t\tisError: result.isError ?? false,\n\t\t\ttimestamp: 0\n\t\t});',
     '\t\tfor (const result of results) {\n\t\t\tif (typeof result.toolCallId !== "string" || result.toolCallId === "") {\n\t\t\t\t// #2895 防御：同 deepseek 适配器，缺 callId 时以普通 user 文本输出\n\t\t\t\tmessages.push({\n\t\t\t\t\trole: "user",\n\t\t\t\t\tcontent: toolResultText(result.content) || "(no output)",\n\t\t\t\t\ttimestamp: 0\n\t\t\t\t});\n\t\t\t\tcontinue;\n\t\t\t}\n\t\t\tmessages.push({\n\t\t\t\trole: "toolResult",\n\t\t\t\ttoolCallId: result.toolCallId,\n\t\t\t\ttoolName: toolNames.get(result.toolCallId) ?? "unknown",\n\t\t\t\tcontent: [{\n\t\t\t\t\ttype: "text",\n\t\t\t\t\ttext: toolResultText(result.content) || "(no output)"\n\t\t\t\t}],\n\t\t\t\tisError: result.isError ?? false,\n\t\t\t\ttimestamp: 0\n\t\t\t});\n\t\t}',
     1),
    # P9 (#2895-3) pi-ai toPiContextWithImages
    (BASE + 'dsh-llm-pi-ai/lib/index.js',
     '\t\tfor (const result of results) {\n\t\t\tconst resultContent = await userContent(result.content, attachments);\n\t\t\tmessages.push({\n\t\t\t\trole: "toolResult",\n\t\t\t\ttoolCallId: result.toolCallId,\n\t\t\t\ttoolName: toolNames.get(result.toolCallId) ?? "unknown",\n\t\t\t\tcontent: typeof resultContent === "string" ? [{\n\t\t\t\t\ttype: "text",\n\t\t\t\t\ttext: resultContent || "(no output)"\n\t\t\t\t}] : resultContent,\n\t\t\t\tisError: result.isError ?? false,\n\t\t\t\ttimestamp: 0\n\t\t\t});\n\t\t}',
     '\t\tfor (const result of results) {\n\t\t\tconst resultContent = await userContent(result.content, attachments);\n\t\t\tif (typeof result.toolCallId !== "string" || result.toolCallId === "") {\n\t\t\t\t// #2895 防御：同 textOnlyContext\n\t\t\t\tmessages.push({\n\t\t\t\t\trole: "user",\n\t\t\t\t\tcontent: typeof resultContent === "string" ? [{\n\t\t\t\t\t\ttype: "text",\n\t\t\t\t\t\ttext: resultContent || "(no output)"\n\t\t\t\t\t}] : resultContent,\n\t\t\t\t\ttimestamp: 0\n\t\t\t\t});\n\t\t\t\tcontinue;\n\t\t\t}\n\t\t\tmessages.push({\n\t\t\t\trole: "toolResult",\n\t\t\t\ttoolCallId: result.toolCallId,\n\t\t\t\ttoolName: toolNames.get(result.toolCallId) ?? "unknown",\n\t\t\t\tcontent: typeof resultContent === "string" ? [{\n\t\t\t\t\ttype: "text",\n\t\t\t\t\ttext: resultContent || "(no output)"\n\t\t\t\t}] : resultContent,\n\t\t\t\tisError: result.isError ?? false,\n\t\t\t\ttimestamp: 0\n\t\t\t});\n\t\t}',
     1),
    # P10 (#2824) tool-fs：4 个工具注册点声明 timeoutMs
    (BASE + 'dsh-tool-fs/lib/index.js',
     'import { createUserMessage } from "@deepseek-ai/dsh-llm";',
     'import { createUserMessage } from "@deepseek-ai/dsh-llm";\n\n/** #2824 防御：内置 fs 工具默认超时预算（激活 timeout-policy；fs 操作已转发 exec.signal）。 */\nconst FS_TOOL_TIMEOUT_MS = 60e3;',
     1),
    (BASE + 'dsh-tool-fs/lib/index.js',
     '\t\tname: "read",',
     '\t\tname: "read",\n\t\ttimeoutMs: FS_TOOL_TIMEOUT_MS,',
     1),
    (BASE + 'dsh-tool-fs/lib/index.js',
     '\t\tname: "write",',
     '\t\tname: "write",\n\t\ttimeoutMs: FS_TOOL_TIMEOUT_MS,',
     1),
    (BASE + 'dsh-tool-fs/lib/index.js',
     '\t\tname: "edit",',
     '\t\tname: "edit",\n\t\ttimeoutMs: FS_TOOL_TIMEOUT_MS,',
     1),
    (BASE + 'dsh-tool-fs/lib/index.js',
     '\t\tname: "read_image",',
     '\t\tname: "read_image",\n\t\ttimeoutMs: FS_TOOL_TIMEOUT_MS,',
     1),
]

def apply_patches(member_name, data):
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
