#!/usr/bin/env node
// fix28（社区 bug）：dsh-tool-bash-persistent 提示符识别加固
// ① stripPrompt：硬编码 -31 → -SHELL_PROMPT.length + 兼容尾部颜色码/空白
// ② promptCompleted：放宽结束判定（容忍 CRLF/空白/颜色转义码）
// 用法：node fix-persistent-prompt.js <index.js>；幂等（PB-PROMPTFIX 标记）
const fs = require('fs');
const p = process.argv[2];
if (!p) { console.error('用法: node fix-persistent-prompt.js <index.js>'); process.exit(2); }
let d = fs.readFileSync(p, 'utf8');
if (d.includes('PB-PROMPTFIX')) { console.log('SKIP（已打补丁）'); process.exit(0); }

const o1 = 'function stripPrompt(text) {\n' +
  '\tlet result = text.replace(/\\r?\\n$/, "");\n' +
  '\twhile (result.endsWith(SHELL_PROMPT)) result = result.slice(0, -31);\n' +
  '\treturn result.endsWith("\\n") ? result.slice(0, -1) : result;\n' +
  '}';
const n1 = 'function stripPrompt(text) {\n' +
  '\tlet result = text.replace(/\\r?\\n$/, "");\n' +
  '\t// PB-PROMPTFIX: 裁剪长度改用常量长度，兼容尾部颜色转义码/空白\n' +
  '\twhile (result.endsWith(SHELL_PROMPT)) result = result.slice(0, -SHELL_PROMPT.length);\n' +
  '\tconst tailRe = new RegExp(escapeRegExp(SHELL_PROMPT) + "(\\\\x1b\\\\[[0-9;]*m)*\\\\s*$");\n' +
  '\tconst m = result.match(tailRe);\n' +
  '\tif (m) result = result.slice(0, m.index);\n' +
  '\treturn result.endsWith("\\n") ? result.slice(0, -1) : result;\n' +
  '}';

const o2 = 'function promptCompleted(result) {\n' +
  '\treturn result.viewport.endsWith(SHELL_PROMPT) || result.viewport.endsWith(`${SHELL_PROMPT}\\r\\n`) || result.viewport.endsWith(`${SHELL_PROMPT}\\n`);\n' +
  '}';
const n2 = 'function promptCompleted(result) {\n' +
  '\t// PB-PROMPTFIX: 放宽结束提示符识别（容忍尾部 CRLF/空白/颜色转义码）\n' +
  '\t// 注意：不能直接 strip 尾部空白再比较 —— SHELL_PROMPT 本身以空格结尾，\n' +
  '\t// 贪婪 \\\\s+$ 会吃掉提示符自带的空格导致永远不匹配。改为：定位提示符，\n' +
  '\t// 仅校验其后的内容是否全为转义/换行/空白。\n' +
  '\tconst vp = result.viewport;\n' +
  '\tif (vp.endsWith(SHELL_PROMPT) || vp.endsWith(SHELL_PROMPT + "\\r\\n") || vp.endsWith(SHELL_PROMPT + "\\n")) return true;\n' +
  '\tconst idx = vp.lastIndexOf(SHELL_PROMPT);\n' +
  '\tif (idx < 0) return false;\n' +
  '\tconst after = vp.slice(idx + SHELL_PROMPT.length);\n' +
  '\treturn /^(\\x1b\\[[0-9;]*m|\\r?\\n|\\s)*$/.test(after);\n' +
  '}';

// 补一个 escapeRegExp 工具（若文件里没有）
const helperName = 'escapeRegExp';
if (!d.includes('function ' + helperName + '(')) {
  const anchor = 'function markers() {';
  if (d.includes(anchor)) {
    const helper = 'function escapeRegExp(s) {\n' +
      '\treturn s.replace(/[.*+?^${}()|[\\]\\\\]/g, "\\\\$&");\n' +
      '}\n';
    d = d.replace(anchor, helper + anchor);
  }
}

let changed = 0;
if (d.includes(o1)) { d = d.replace(o1, n1); changed++; }
if (d.includes(o2)) { d = d.replace(o2, n2); changed++; }

if (changed > 0) {
  fs.writeFileSync(p, d);
  console.log('PATCHED ' + changed + ' 处' + (d.includes('escapeRegExp') ? '（含 helper）' : ''));
  process.exit(0);
} else {
  console.error('NO-ANCHOR：锚点未匹配，未修改');
  process.exit(1);
}
