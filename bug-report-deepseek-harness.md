# Bug Report: dsh 0.1.0-rc.6 web 前端在 Android WebView 上主界面黑屏（仅 API Key 弹窗可见）

> 提交渠道：GitHub Discussions（官方指定 bug 反馈渠道，Issues 已禁用）
> 链接：`https://github.com/deepseek-ai/deepseek-harness/discussions`
> 报告日期：2026-08-17（第二次修订，根因已由真机取证确认）
> 分类：Web 前端 / 布局渲染 / Android WebView 兼容性

---

## 1. 摘要

`@deepseek-ai/dsh@0.1.0-rc.6` 的 web 前端在 **Android WebView** 中运行时，主界面（侧边栏/会话区/输入区）**完全不显示（黑屏）**，只有首次引导的「添加一个 API Key 开始使用」弹窗（半透明遮罩 + 输入框）可见。无论是否输入 API key，主界面始终黑屏、无操作反应。

**后端与前端逻辑层完全健康**：HTTP 200、38 个插件 JS 全 200、WebSocket 升级 101、SSE 正常、RPC 全通；前端 DOM 完整渲染（267 个元素：sidebar、composer、设置按钮全部存在），**无任何 JS 错误 / unhandledrejection**。问题出在 **CSS 布局层：百分比高度链在特定 WebView 上塌陷为 0**。

---

## 2. 环境

| 项 | 值 |
|---|---|
| dsh 版本 | `@deepseek-ai/dsh@0.1.0-rc.6`（npm latest） |
| 运行方式 | PRoot + Ubuntu 24.04 (ARM64) + Node.js 24 容器内 `dsh web` |
| 复现客户端 | Android WebView（Google WebView 131.0.6778.260，MIUI 平板 2880x1800/360dpi，Android 15） |
| 后端健康度 | HTTP 200 / 插件 JS 全 200 / WebSocket 101 / RPC 全通 / 无 JS 异常 |

---

## 3. 根因（真机取证：adb logcat + Chrome DevTools Protocol 双层验证）

### 3.1 现象数据

CDP 注入查询（页面已 `readyState=complete`、`__DSH_BOOT__`/`__DSH_MODULES__` 均为 true）：

```
#root 内 DOM: 267 个元素（sidebar「新会话」「工作区」「设置」、composer「探索未至之境」全在）
body: display=block, opacity=1, visibility=visible
```

但关键元素几何数据：

```
.pI_x6G_frame（主框架）: height = 0px,  grid-template-rows = 0px
.hHd-Xa_root（侧边栏）:  height = 12px  （应为满高）
.wSkVaW_composerSeat:    y = -125（被挤到视口上方，应为正常流内）
html / body / #root:     offsetHeight 全为 0
```

同时 chromium 渲染进程持续报错：

```
[ERROR:tile_manager.cc(917)] WARNING: tile memory limits exceeded, some content may not draw
```

### 3.2 高度链塌陷机制

dsh 前端使用标准的高度链撑满视口：

```css
html, body, #root { height: 100%; margin: 0px; }
.pI_x6G_frame { height: 100%; ... }
```

在 **部分 Android WebView**（实测 Google WebView 131 + MIUI 高分平板）上，CSS 视口高度单位解析异常：

| 测试 | 结果 | 预期 |
|---|---|---|
| `height: 100%`（fixed 元素） | **689px** ✅ | 视口高度 |
| `height: 100vh` | **0px** ❌ | 视口高度 |
| `html { height: 100% }` 的 computed | **0px** ❌ | 视口高度 |
| `html { height: 689px }`（具体像素） | **689px** ✅ 布局立即恢复 | 视口高度 |

即：`vh` 单位解析为 0、百分比高度链沿 `html(0) → body(0) → #root(0) → frame(0)` 全线塌陷。
主 UI 被压缩到 0 高并被 `.pI_x6G_frame` 的 `overflow: hidden` 裁剪 → 全屏黑；
而首次引导弹窗是 `position: fixed`（脱离文档流），不受高度链影响，因此**只有弹窗可见**——
这正是用户看到的「黑屏 + 输入框」。

### 3.3 判定

- **不是** cordis boot 挂起（此前一次误判）：boot 实际完成，DOM/服务/网络全健康；
- **不是** 后端缺插件：后端已贡献全部 remote namespace；
- **是** CSS 视口单位/百分比高度链在 Android WebView 上的解析兼容性问题。
  注：tile memory 警告与高度塌陷可能相互放大（0 高内容 + 高分屏 tile 预算），
  但修复高度链后布局与绘制均正常（见 §5），证实高度塌陷为主因。

---

## 4. 复现步骤

1. 在 PRoot/容器内启动 `dsh web`（`0.1.0-rc.6`）。
2. 用 Android WebView 打开 `http://127.0.0.1:<port>/`（高分屏/大 dpr 设备更易触发）。
3. 观察：仅「添加一个 API Key 开始使用」弹窗可见；关闭弹窗（稍后配置）后主界面仍全黑。
4. 用 Chrome DevTools 远程调试检查：`document.querySelector('.pI_x6G_frame').offsetHeight` 为 0。

---

## 5. 建议修复方向（供上游参考）

1. **不要把整页高度押在 `height: 100%` 链上**：建议在 `html, body, #root` 及主框架上
   同时给出 `min-height: 100vh` / `100dvh`（或 `height: 100dvh`）兜底，避免单一百分比链
   在视口单位解析异常的环境下全线塌陷。
2. **主框架 grid 行高不要依赖隐式塌陷**：`.pI_x6G_frame` 使用
   `grid-template-rows: minmax(0, 1fr)` 的同时，应保证容器高度有非百分比兜底。
3. 修复弹窗关闭后的高度重算：弹窗关闭/打开时若触发 `overflow: hidden` 动画，
   应确保高度链已就绪，避免动画结束后容器停留在 0 高。

---

## 6. 下游已实施的缓解（可复现验证）

宿主侧（Android WebView 封装）注入修复脚本：检测到 `100vh` 解析损坏（实测 < innerHeight×0.5）
或主框架塌陷（<50px）时，用 `window.innerHeight` 的具体像素值重建高度链：

```js
style.textContent = [
  'html, body { height: ' + ih + 'px !important; min-height: ' + ih + 'px !important; }',
  '#root { height: ' + ih + 'px !important; min-height: ' + ih + 'px !important; }',
  '.pI_x6G_frame { height: ' + ih + 'px !important; min-height: ' + ih + 'px !important; grid-template-rows: minmax(0, 1fr) !important; }',
].join('\n');
```

真机验证效果：frame 0→689px、sidebar 12→689px、composer -125→220px，主界面完整恢复、可交互。
该缓解仅对高度链塌陷的环境生效，正常 WebView 上零副作用。
