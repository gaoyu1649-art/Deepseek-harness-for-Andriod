# Deepseek harness（ProotBox-DSh）

> **在 Android 无 Root 设备上完整运行 DeepSeek Harness（dsh）Web UI 的开源实现**
>
> 版本：**正式版 v1.5.2**（versionCode 40）｜ 语言：Kotlin + Node.js + Bash ｜ 协议：Apache-2.0（建议）

---

> ## ⚠️ 安装前必读
>
> - **推荐使用平板（界面最优）**（≥ 7 英寸、`smallestScreenWidthDp ≥ 600`）。
>   **原因**：dsh 前端是纯桌面布局，按 1280px 视口设计。平板横屏可提供
>   **1280px 真实 CSS 视口**（如 1280×800/1280×689），与桌面端完全一致——
>   侧边栏、设置面板、菜单弹窗均完整展开，**所有按钮命中正常、弹窗不塌缩**。
>   手机（`sw < 600dp`）竖屏视口仅约 360~411px，桌面布局被横向挤压，
>   会出现按钮错位、菜单跑出视口、弹窗被截断等问题。**实测（CDP
>   逐按钮审计）平板 1280 视口下核心按钮 100% 可点、设置面板完整展开。**
> - **手机用户**：推荐强制横屏加请求桌面端网站，但体验
>   仍不及平板，强烈建议平板使用。
> - **安装前请先安装 [Shizuku](https://shizuku.rikka.app/)**（可选但强烈
>   推荐）。开启 Shizuku 授权后，Agent 才能调用系统级能力（读写外部文件、
>   安装/停止应用、修改系统设置等），并产生完整审计日志。无 Shizuku 时
>   Agent 仍可使用普通文件读写、终端命令等基础能力。
>
> 设备要求：Android 8.0（API 28）及以上，**ARM64** 设备（x86 模拟器不支
> 持），约 600MB 可用存储，推荐 4GB+ 内存。

---

## 效果预览

> 以下截图取自真实设备（小米平板 / Android 15 / 1280×800 视口），通过
> adb + Chrome DevTools Protocol (CDP) 实拍，1280px 桌面视口下**界面完整、
> 按钮全部可点、弹窗不塌缩**。图为安装可选社区插件后的效果（发布版本
> 身**不内置任何插件**，见[第七章](#七可选社区插件非内置)）。

| 主界面 | 设置面板 |
| :---: | :---: |
| ![主界面](docs/screenshots/case-main.png) | ![设置面板](docs/screenshots/case-settings.png) |

图中可见元素：
- **左侧侧栏**：新建会话、添加工作区、搜索会话、任务看板、设置入口
- **主区**：对话、文件树、任务看板等面板
- **设置面板**：权限/沙盒/审批策略/思考强度等 dsh 原生选项（完整展开
  348px，视口内不塌缩）

---

## 目录

- [一、软件简介](#一软件简介)
- [二、实现机理](#二实现机理)
  - [2.1 整体架构](#21-整体架构)
  - [2.2 外部浏览器方案（v1.5.0 架构转型）](#22-外部浏览器方案v150-架构转型)
  - [2.3 PRoot 容器与 SELinux 兼容](#23-proot-容器与-selinux-兼容)
  - [2.4 双进程文件协议](#24-双进程文件协议)
  - [2.5 Harness 部署与启动链路](#25-harness-部署与启动链路)
  - [2.6 升级接口（设备端热修复）](#26-升级接口设备端热修复)
  - [2.7 社区插件一键安装（v1.5.2）](#27-社区插件一键安装v152)
  - [2.8 日志与诊断](#28-日志与诊断)
  - [2.9 保活与异常恢复](#29-保活与异常恢复)
- [三、使用教程](#三使用教程)
  - [3.1 环境要求](#31-环境要求)
  - [3.2 安装与首次启动](#32-安装与首次启动)
  - [3.3 配置 API Key](#33-配置-api-key)
  - [3.4 使用 Web UI](#34-使用-web-ui)
  - [3.5 高级工具页](#35-高级工具页)
  - [3.6 升级包（Hotfix）制作与安装](#36-升级包hotfix制作与安装)
  - [3.7 日志查看与导出](#37-日志查看与导出)
  - [3.8 常见问题](#38-常见问题)
- [四、上游问题修复清单](#四上游问题修复清单)
- [五、构建](#五构建)
- [六、版本历史](#六版本历史)
- [七、可选社区插件（非内置）](#七可选社区插件非内置)
- [八、开源与致谢](#八开源与致谢)
  - [8.1 Contributors](#81-contributors)
- [九、APK 发布](#九apk-发布)

---

## 一、软件简介

**Deepseek harness** 让 Android 手机/平板（**无需 Root**）直接运行
[DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)（简称 dsh）
——一个可自主执行命令、读写文件、调用工具的 AI Agent 环境，并**由外部浏览器
（Edge/Chrome）承载其官方 Web UI**。

核心能力：

- 🚀 **零 Root 运行**：基于 PRoot 用户态模拟，在普通 Android 设备上运行完整
  Ubuntu 24.04 (ARM64) 容器 + Node.js 24 + dsh
- 🌐 **外部浏览器方案（v1.5.0+）**：Web UI 由系统浏览器（Edge/Chrome）打开，
  彻底规避 WebView 软件渲染缺陷（100vh 损坏、tile 内存超限黑屏、按钮失效）；
  应用专注沙盒守护、授权管理与生命周期
- 🔐 **API Key 安全存储**：AndroidKeyStore AES-GCM 加密，JS 桥只写不读（防 XSS）
- 🔧 **系统级 Agent 能力**：可选 Shizuku 授权，Agent 可操作外部系统（读写文件、
  安装/停止应用、系统设置等），全部走审计日志
- 📦 **设备端升级接口**：上游修复无需重装 APK，放一个补丁包即可生效
- 🧩 **社区插件一键安装（v1.5.2）**：内置 install-6-plugins.sh，modlens /
  better-sidebar / dsh-tui / deep-whale / dsh-browser 一条命令装齐
- 📊 **统一日志**：应用/终端/升级三段日志，一键导出分享

---

## 二、实现机理

### 2.1 整体架构

```
┌─────────────────────────────────────────────────────────────┐
│  外部浏览器（Edge/Chrome）← Web UI 承载                       │
│  http://127.0.0.1:3080                                      │
└────────────────────┬────────────────────────────────────────┘
┌────────────────────┴────────────────────────────────────────┐
│  ProotBox 应用（守护 + 控制面板）                             │
│  ├─ MainActivity → HarnessControlPanel（状态/打开浏览器/     │
│  │   重启 dsh/日志/授权 UI）                                 │
│  ├─ 生命周期：dsh 就绪即自动拉起浏览器                        │
│  └─ LogViewerActivity（日志查看/导出）                        │
└──────────────┬──────────────────────────────────────────────┘
               │ 文件协议（无 AIDL/Binder）
               ▼
┌─────────────────────────────────────────────────────────────┐
│  :prroot 独立前台服务进程（PRootService）                      │
│  ├─ PRoot → Ubuntu 24.04 (ARM64) 容器                        │
│  │   ├─ Node.js 24（/usr/local/node）                        │
│  │   ├─ dsh 离线包（@deepseek-ai/dsh rc.6 + 社区修复补丁）     │
│  │   ├─ /root/sdcard → 外部存储双向通道（fix16）               │
│  │   └─ /opt/prootbox-harness（启动/安装/升级/插件脚本）       │
│  └─ HarnessService（部署/启动/健康监控/状态自愈/自动重启）      │
└─────────────────────────────────────────────────────────────┘
```

### 2.2 外部浏览器方案（v1.5.0 架构转型）

**背景**：v1.5.0 之前 Web UI 由内置 WebView 承载。Android 上 WebView 使用
软件渲染（`LAYER_TYPE_SOFTWARE`）时存在三类顽固缺陷：
`100vh` 高度链塌陷（vhPx=0 黑屏）、tile 内存超限（画面无法绘制）、
按钮失效/弹窗塌缩（CSSOM 重写锁死滚动容器）。v1.3.x 用大量 JS 补丁
（VIEWPORT_HEIGHT_FIX_JS / VIEWPORT_UNITS_FIX_JS / probeSanity）逐层
修补，代价是复杂度与回归风险持续累积。

**方案（v1.5.0）**：**删除内置 WebView**，Web UI 改由外部浏览器承载：

| 环节 | 实现 |
|---|---|
| Web UI 承载 | 系统浏览器（Edge/Chrome）打开 `http://127.0.0.1:3080` |
| 自动拉起 | dsh 进入 Running 状态后 `LaunchedEffect` 自动启动浏览器 |
| 手动打开 | 控制面板「打开浏览器」按钮 |
| 浏览器兼容 | 平板 1280 视口与桌面一致，**所有按钮命中正常** |
| 应用职责 | 只做沙盒守护、授权管理、生命周期、健康监控 |

**收益**：删除约 200 行 WebView 渲染补丁代码；黑屏/按钮失效类问题在
发布版中彻底消除；插件 UI（better-sidebar 等）完整展开不再塌缩。

### 2.3 PRoot 容器与 SELinux 兼容

- **PRoot**：用户态 `ptrace` 文件系统/进程模拟，不修改系统、不需要 Root；
  关键启动参数 `-0`（伪装 root）、`--kill-on-exit`、`--sysvipc`、`-r`（chroot）
- **targetSdk=28 是设计决策**：Android 10+ 对 targetSdk≥29 应用强制 W^X，
  禁止从应用私有目录 `exec` 二进制。targetSdk 28 使进程落入
  `untrusted_app_27` SELinux 域，允许 exec `app_data_file`（Termux F-Droid
  同款方案）
- **ARM64 only**：rootfs/PRoot/node-pty 均为 arm64 构建，`abiFilters=arm64-v8a`

### 2.4 双进程文件协议

主进程与 `:prroot` 进程之间**不引入 AIDL/Binder**，改用目录 + 原子 rename：

```
run/
├── state.json        :prroot 周期写入（env/harness 状态、端口、内存、会话、
│                       v1.1.0+ 含 appVersion / upgradePatches）
├── terminal.log      ShellSession 输出追加（主进程 tail 显示）
├── commands/         :prroot 轮询的命令队列（env.start / harness.start /
│                      terminal.cmd / oom.optimize …，tmp+rename 原子投递）
└── .done/            命令处理完成标记（避免重复处理）
```

- 写命令文件：`tmp 写入 + rename`；`:prroot` 读到后先 rename 到 `.done` 再处理
- **命令泵文件名必须精确等于命令名**（如 `terminal.cmd`），带后缀会被当未知
  命令丢弃（fix16.1 实测踩坑记录）

### 2.5 Harness 部署与启动链路

```
HarnessService.start()
 ├─ 1. 确保 PRoot 环境运行（waitForProot 自适应超时：首次 rootfs 解压 600s）
 ├─ 2. 释放脚本/配置模板 → /opt/prootbox-harness/（幂等，内容一致跳过）
 ├─ 3. 首次部署：JNI zstd 流式解压 dsh-offline.tar.zst → /usr/local/node/
 │     （rootfs 无 zstd 命令，解压必须在 Android 侧完成）
 ├─ 4. install-harness.sh：初始化 web profile、预置 cordis.patch.yml /
 │     credentials.yaml / settings.yaml、注入 boot-watchdog.js、配置校验
 │     （含 v1.5.2 插件一键安装钩子）
 ├─ 4.1 从 AndroidKeyStore 注入 API Key → ~/.dsh/.credentials.yaml
 └─ 5. start-harness.sh：
       ├─ v1.1.0+ 应用设备端升级补丁（apply-upgrades.js，幂等）
       ├─ 端口探测 3080→3089（bash /dev/tcp）
       ├─ fix10 stdio 三件套：< /dev/null + setsid + $BASHPID（修 ResetStdio EBADF）
       ├─ 健康检查（Node fetch 轮询 /，__DSH_BOOT__ 特征，60s 超时）
       └─ 失败 → dsh.last-err 转存 → HARNESS_ERROR 上报
```

启动后 Android 侧每 5s 健康检查，异常自动重启（≤3 次，稳定运行 60s 重置额度）。
v1.5.1 起增加**状态自愈轮询**：每 5s 读 `run/dsh.port` 并探测 HTTP，端口存活
但状态非 Running 时强制修正（UI 与实际永不脱节）。

### 2.6 升级接口（设备端热修复）

> 动机：dsh 离线包打进 APK 资产，上游修复以往必须重打包 APK。v1.1.0 起，
> **修复包可放到设备端，无需重装 App**。

```
/mnt/sdcard/ProotBox/upgrades/
├── manifest.json         补丁清单（必须）
└── patches/…             可选：整文件覆盖源（source 字段引用）
```

`manifest.json` 示例：

```json
{
  "comment": "hotfix 示例",
  "patches": [
    {
      "id": "fix2656-prompt",
      "note": "提示符暗号统一",
      "target": "lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-terminal-bash/lib/index.js",
      "replacements": [
        {"old": "const CONTROLLED_PROMPT = \"dsh> \";",
         "new": "const CONTROLLED_PROMPT = \"__DSH_PERSISTENT_BASH_PROMPT__ \";"}
      ]
    },
    {
      "id": "fix-xxx-whole-file",
      "note": "整文件覆盖示例",
      "target": "lib/node_modules/@deepseek-ai/dsh/lib/bin.js",
      "source": "patches/bin.js"
    }
  ]
}
```

机制（`scripts/apply-upgrades.js`）：

- `target` 相对 `/usr/local/node`（与离线包 tar 内结构一致）
- `replacements`：锚点替换，**每个 old 必须恰好出现 1 次**，否则该补丁判失败
  并跳过（绝不破坏目标文件）
- 幂等：已应用补丁 id 记录在 `$HARNESS_RUN/upgrade-state.json`（含目标文件
  sha256 变化校验），重复运行自动跳过
- 日志：`$HARNESS_RUN/upgrade.log`；状态经 `AndroidBridge.getUpgradeStatus()`
  与 App「日志与升级」页可见
- 执行时机：`start-harness.sh` 启动 dsh 前，失败不阻断启动

### 2.7 社区插件一键安装（v1.5.2）

> 背景：官方发布版不捆绑插件，插件由用户在设备上按需安装。v1.5.1 实测
> 暴露 4 个安装痛点（pnpm 11 拒绝当日新包、rootfs 无 git、better-sidebar
> 双挂载崩溃、App 重启覆盖脚本钩子），v1.5.2 全部内置解决。

**方案**：`install-6-plugins.sh` 作为 APK 资产随每次部署释放到
`/opt/prootbox-harness/scripts/`，由 `install-harness.sh` 4.9 节自动调用
（幂等，失败不阻断启动）：

| 内置解决 | 说明 |
|---|---|
| pnpm 11 `minimumReleaseAge` | 预置 `profiles/web|tui/.npmrc` 关闭（当日新发布包不再被拒） |
| rootfs 无 git | 全部改用 npm 包名安装（不依赖 `github:` 前缀） |
| better-sidebar 双挂载崩溃 | 全家桶已内部挂载，**不进 bundles**，避免 `/sidebar/api` duplicate route |
| App 重启覆盖钩子 | 脚本进 APK assets，每次部署自动重放（幂等） |

安装的 6 个插件（详见[第七章](#七可选社区插件非内置)）：

```bash
# 首次部署后自动执行；也可手动重跑（已装跳过）
bash /opt/prootbox-harness/scripts/install-6-plugins.sh
```

日志：`$HARNESS_RUN/install-6-plugins.log`。

### 2.8 日志与诊断

| 日志 | 位置 | 说明 |
|---|---|---|
| 应用日志 | `<filesDir>/logs/app.log` | v1.1.0+，滚动 2MB（app.log.1），主进程/:prroot 各一份，双写 Logcat（`PB|` 前缀） |
| 终端日志 | `run/terminal.log` | Linux 环境输出 + dsh 启动过程，4MB 裁剪 |
| Harness 脚本日志 | `run/harness-script.log` | install/start 脚本输出 |
| dsh 日志 | `run/dsh.log` | dsh 进程输出；崩溃时尾部转存 `dsh.last-err` |
| 升级日志 | `run/upgrade.log` | 设备端补丁应用记录 |
| 插件安装日志 | `run/install-6-plugins.log` | v1.5.2，社区插件安装记录 |
| 审计日志 | ShizukuPrivilegedService | 系统级操作全部留痕 |

UI：控制面板 →「日志」→ 应用/终端/升级三段切换 + 导出分享
（FileProvider `content://` URI，适配 Android 7+）。

JS 桥（v1.1.0+）：`AndroidBridge.logToFile(level, tag, msg)`、
`getAppVersion()`、`getUpgradeStatus()`。

### 2.9 保活与异常恢复

- **前台服务**（FGS）：不可划掉，60s 看门狗检测通知被剥后自动重入前台
- **环境重启有界化**：异常退出 5s 后自动重启，≤3 次，短命循环不无限重试
- **JobScheduler 心跳**：`RECEIVE_BOOT_COMPLETED` 持久化任务（15min 最小
  周期；容器内另有 5s 健康监控补偿）
- **状态自愈**（v1.5.1）：5s 端口探测，端口存活即强制修正为 Running，
  双部署竞态防护（同步占位状态）
- **宿主回收兜底**：进程销毁前对 dsh 发 SIGTERM（2s 后 SIGKILL），保证
  Session Log 完整落盘

---

## 二点五、下载 APK

> ⚠️ **APK 体积约 130 MB，超过 GitHub 单文件 100 MB 限制，未随仓库发布。**
> 历史版本（v1.2.0 ~ v1.3.6）均存放在仓库外的归档目录：
> **`C:\Users\gai\WorkBuddy\dsharness移植-APK历史归档\`**
> 原始项目目录中已不再包含任何 APK，可放心 `git push`。

| 版本 | 大小 | 本地归档路径 | 备注 |
|---|---|---|---|
| **v1.5.2（最新）** | ~130 MB | Release 页下载 | 当前正式版：外部浏览器方案 + 状态自愈 + 插件一键安装 |
| v1.5.1 | ~130 MB | Release 页下载 | 状态自愈 + 社区 bug 修复 |
| v1.5.0 | ~130 MB | Release 页下载 | 外部浏览器架构转型 |
| v1.4.x | 124 MB | `..\dsharness移植-APK历史归档\` | 历史迭代 |
| v1.3.6 | 124 MB | `..\dsharness移植-APK历史归档\Deepseek-harness-v1.3.6.apk` | 历史版本 |
| v1.3.0 ~ v1.3.5 | 124 MB | `..\dsharness移植-APK历史归档\` | 历史版本 |
| v1.2.0 / v1.2.1 | 124 MB | `..\dsharness移植-APK历史归档\` | 历史版本 |

> **网盘分发**：后续可上传到百度网盘 / 阿里云盘 / GitHub Releases（需使用 `git-lfs` 或作为 Release 资产上传）。
> 
> 反馈下载问题：[GitHub Issues](https://github.com/gaoyu1649-art/Deepseek-harness-for-Andriod/issues)

---

## 三、使用教程

### 3.1 环境要求

- Android 8.0（API 28）及以上，**ARM64** 设备（x86 平板不支持）
- **推荐平板（sw≥600dp）**：可获得 1280px 真实视口，所有布局/按钮完美呈现
- **手机用户**：需旋转为横屏后启动（应用会自动锁定横屏方向）
- 约 600MB 可用存储（rootfs 55MB + dsh 40MB + 解压后膨胀）
- 推荐 4GB+ 内存
- （可选）[Shizuku](https://shizuku.rikka.app/)：开启系统级 Agent 操作
  （**强烈推荐**——本应用很多功能依赖 Shizuku 授权，详见 [安装前必读](#-安装前必读)）

### 3.2 安装与首次启动

1. 安装 `Deepseek-harness-v1.5.2.apk`
2. 首次启动弹出引导：**通知权限 → 电池优化白名单 → （可选）Shizuku → 所有
   文件访问 → 开始使用**（全绿后进入）
3. 自动流程：解压 rootfs（约 1 分钟）→ 解压 dsh 离线包 → 初始化配置 →
   启动 Harness → **自动拉起浏览器打开 Web UI**

> 提示：首次启动耗时较长属正常；进度在控制面板可见。

### 3.3 配置 API Key

- 首次进入 Web UI 会弹出「添加一个 API Key」
- Key 加密存于 **AndroidKeyStore**，重启 Harness 自动注入
  `~/.dsh/.credentials.yaml`；JS 桥只写不读，页面 XSS 无法盗取

### 3.4 使用 Web UI

- **打开方式**：dsh 就绪后应用自动拉起浏览器，或点控制面板「打开浏览器」
- 浏览器地址：`http://127.0.0.1:3080`（Edge/Chrome 均可）
- 首页即 dsh 官方界面：对话、插件管理、会话恢复、用量统计一应俱全
- 控制面板 →「高级工具」：环境启停、终端、插件/密钥/导入、保活、权限中心
- Agent 需要外部系统能力时（需已授权 Shizuku）：文件读写 / 应用管理 /
  系统设置均可用（审计留痕）
- **插件安装（v1.5.2）**：控制面板 →「高级工具」→「终端」（容器内）执行
  `bash /opt/prootbox-harness/scripts/install-6-plugins.sh`，或重启 Harness
  自动补齐缺失插件

### 3.5 高级工具页

| 卡片/按钮 | 功能 |
|---|---|
| 环境状态卡 | 启停 Linux 环境、内存占用、7 项完整自检（内核/Node/dsh/会话存储/双向通道/磁盘/内存/网络） |
| Harness 卡 | 启动/停止 dsh、打开浏览器、重启 dsh、会话恢复提示 |
| Shizuku 卡 | 授权状态与一键授权 |
| 保活卡 | OOM Score 优化（-1000，防 lmkd 收割） |
| 权限中心 | 通知/电池/自启动/文件访问状态灯 |
| 插件/密钥/导入 | dsh 插件安装卸载、API Key、外部 skill/插件导入（pb-import） |
| 版本/日志 | 正式版信息 + 日志查看/导出 |

### 3.6 升级包（Hotfix）制作与安装

```bash
# 1. 在本机构建升级目录
mkdir -p upgrades/patches
# 2. 编写 manifest.json（格式见 2.6）
# 3. 打包并传到手机
zip -r upgrade.zip upgrades/
#    或用 adb：adb push upgrades /sdcard/ProotBox/
```

安装到手机后：

1. 文件管理器把 `upgrades/` 放到 `ProotBox/` 目录（`/sdcard/ProotBox/upgrades/`）
2. 重启 Harness（或等下次启动自动应用）
3. 到「日志与升级」→「升级日志」确认 APPLIED / FAIL 详情

> 补丁内容修复后重跑即可，已成功的补丁不会重复应用（幂等）。

### 3.7 日志查看与导出

控制面板 →「日志」→ 三段切换（应用/终端/升级）→「导出分享」生成文件
分享给开发者排查。

### 3.8 常见问题

| 问题 | 处理 |
|---|---|
| 浏览器未自动打开 | 点控制面板「打开浏览器」，或确认 dsh 状态为「运行中」 |
| 应用显示失败但浏览器能开 | v1.5.1+ 状态修正 5s 内自愈（探测端口存活即修正 Running） |
| 环境启动后立刻退出 | 检查是否安装了 x86 包；查看 terminal.log（SELinux EACCES） |
| Web UI 卡在加载 | boot-watchdog 会自动重载 ≤2 次并显示错误；查看 dsh.log |
| 「打开配置文件」报错 | v1.5.2 内置 xdg-open 降级：配置文件导出到 `ProotBox/config-export/`（本机存储可见） |
| 插件安装失败 | 查看 `run/install-6-plugins.log`；确认网络可达 npm registry |
| 插件页面出现两个侧边栏 | better-sidebar 双挂载——v1.5.2 已内置规避，刷新页面即可 |
| 会话「运行中」不结束 | v1.1.0+ 已修复悬空 tool_calls 卡死（#2900） |
| 工具执行慢 3.5s | v1.1.0+ 已修复提示符暗号不匹配（#2656） |
| 内存不足 | 保活卡点「OOM 优化」；容器侧 Node 堆已压至 1GB |

---

## 四、上游问题修复清单

本应用内置的 dsh 离线包（`@deepseek-ai/dsh` rc.6）在原版基础上合入了以下
**来自官方 GitHub Discussions 的社区修复**：

| 编号 | 问题 | 修复 | 位置 |
|---|---|---|---|
| [#2656](https://github.com/deepseek-ai/deepseek-harness/discussions/2656) | 持久 bash 每次执行卡 3.5s：底层 `CONTROLLED_PROMPT='dsh> '` 与上层注入的 `PS1='__DSH_PERSISTENT_BASH_PROMPT__ '` 不匹配，OSC 133 快速通道失效退化为静默超时 | 统一暗号 + 提示符尾预算改为 `CONTROLLED_PROMPT.length`（2 处） | `dsh-terminal-bash/lib/index.js` |
| [#2656](https://github.com/deepseek-ai/deepseek-harness/discussions/2656)（v1.5.1 加固） | **持久 bash 提示符识别失败（同类问题再加固）**：`dsh-tool-bash-persistent` 的 `stripPrompt` 硬编码 `slice(0,-31)`、`promptCompleted` 仅精确匹配，底层 PS1 输出带尾部空白/CRLF/颜色转义码即识别失败 → 等超时兜底 | ① 裁剪长度改 `SHELL_PROMPT.length`；② 结束判定放宽（容忍尾部转义/空白）。幂等补丁 `fix-persistent-prompt.js`（PB-PROMPTFIX，10/10 用例通过） | `dsh-tool-bash-persistent/lib/index.js` |
| [#3148](https://github.com/deepseek-ai/deepseek-harness/discussions/3148) | rc.6/rc.7 双份 `dsh-scope` 副本时 `Symbol()` 模块局部 identity 不共享 → 新建/恢复会话报 `refusing to compose an unscoped context` | 一行修复：`Symbol.for('dsh.scope')`（全局注册表跨副本共享）。设备 rc.6 已含，install-harness.sh 4.8 节幂等检查 | `dsh-scope/lib/index.js` |
| [#2900](https://github.com/deepseek-ai/deepseek-harness/discussions/2900) | 工具执行崩溃后回合被标记结束但无 tool/result，悬空 tool_calls 使会话永久 400 卡死 | 请求边界兜底 `healDanglingToolCalls()`：内存注入 isError tool-result，零日志破坏、幂等 | `dsh-agent-loop/lib/index.js` |
| [#2898](https://github.com/deepseek-ai/deepseek-harness/discussions/2898) | 启动/参数解析错误静默 exit(1)，无法诊断 | 非 Commander 错误打印 `[dsh] argument resolution failed` | `dsh/lib/bin.js` |
| [#2865](https://github.com/deepseek-ai/deepseek-harness/discussions/2865) | 非 Cerebras 提供方的裸 `400/413 (no body)` 被误判为 context overflow → 触发错误压缩重试循环 | provider 守卫：仅 Cerebras 保留裸状态码溢出提升；裸 413 归 `INVALID_REQUEST` | `dsh-llm-pi-ai/lib/index.js` |
| [#2895](https://github.com/deepseek-ai/deepseek-harness/discussions/2895) | 偶发 tool 消息缺 `tool_call_id`，严格 OpenAI 兼容端点拒绝整个请求 | 序列化边界防御：缺 callId 的 tool-result 退化为普通 user 文本，绝不产出畸形消息 | `dsh-llm-deepseek` / `dsh-llm-pi-ai` |
| [#2824](https://github.com/deepseek-ai/deepseek-harness/discussions/2824) | fs 工具（write/read/edit）无超时预算，可无限挂起 + 100% CPU 忙循环 | 声明 `timeoutMs=60s`（fs 已转发 `exec.signal`，激活 timeout-policy 强制） | `dsh-tool-fs/lib/index.js` |
| — | **write 工具 EACCES**：宿主机（Android SELinux/LSM/容器策略）禁止 `link()` 系统调用，write 新建文件必然失败（edit 走 rename 正常） | `createIfAbsent` 发布由硬链接改为 **link 优先 + 探测目标不存在时回退同目录 rename**（同样原子、no-replace 语义保留） | `dsh-fs-local/lib/index.js` |
| — | **bash 沙箱不可用**：Android/PRoot 宿主机无 bubblewrap 且内核无 Landlock 支持，`workspace-write` 模式必然报 `no sandbox backend is usable on this host` | **代码层自动降级**（v1.3.5）：bash-sandbox 运行时捕获 `SandboxUnavailableError` 自动以 `danger-full-access` 重跑（degraded 标记）；不触碰配置层联动，无启动崩溃风险 | `dsh-bash-sandbox/lib/index.js` |
| — | **permission-presets 崩溃**（v1.5.0）：dsh rc.6 权限插件要求 sandbox/approval 组合匹配预设，组合为 custom 时报 `composed sandbox and approval defaults match no preset` 并 `Assignment to constant variable` 崩溃 | `let defaultPreset` + `custom → danger-full-access` 兜底（幂等补丁，install-harness.sh 4.6 节） | `dsh-permission-presets/lib/index.js` |

**未合入（记录在案）**：

- [#2872](https://github.com/deepseek-ai/deepseek-harness/discussions/2872) usage
  聚合膨胀：聚合代码（`corpus.ts`/`foldPersisted`）仅存在于上游 master，
  rc.6 离线包内无对应实现，需随 dsh 升级跟进
- [#2896](https://github.com/deepseek-ai/deepseek-harness/discussions/2896)
  Windows 绝对路径插件导入：本应用为 Android/PRoot（Linux），不适用
- [#2364](https://github.com/deepseek-ai/deepseek-harness/discussions/2364)
  单轮 109k 事件冻结 Web 页：前端渲染性能问题，需上游前端优化
- [#511](https://github.com/deepseek-ai/deepseek-harness/discussions/511)
  后台停止响应：Android 侧已由 fix9/fix11 看门狗覆盖

此外，本应用自研修复（不依赖上游）：

- fix7 视口 980px 回退 / fix8 软件渲染（MIUI GPU 合成停滞）/
  fix10 stdio EBADF（setsid + stdin 脱离 + Node 参数）/ fix11 渲染进程恢复 /
  fix13 boot-watchdog 注入 / fix14 `100vh=0` 高度链塌陷根治 /
  fix16 双向文件通道（`/root/sdcard` + pb-import）/ fix16.1 会话保存 EACCES
  link→rename / fix17 引导+权限中心+自检 / fix18 软件渲染性能优化 /
  fix19 自适应分辨率（手机缩放适配）/ 手机强制横屏 + 按钮失效修复（v1.3.5）
  / fix27 双部署竞态防护 + 状态自愈（v1.5.1）

---

## 五、构建

环境（Windows/Linux 均可，本机已验证）：

- JDK 17 + Android SDK（platform 35 / build-tools 35+36）+ NDK r27c
- Gradle 9.1（wrapper 已配置腾讯云镜像）

```bash
cd src_lite
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk（约 130MB）
```

修改 dsh 离线包内容后需重新打包（`zstd -19` 流式，锚点严格校验）：

```bash
python _repack_dsh_v120.py   # 输出 _env/dsh-offline-v120.tar.zst
# 校验后覆盖 src_lite/app/src/main/assets/harness/offline/dsh-offline.tar.zst
```

> 注意：项目路径含中文时需保留 `android.overridePathCheck=true`；
> Windows MAX_PATH(260) 限制下离线包必须流式处理。

---

## 六、版本历史

| 版本 | 内容 |
|---|---|
| fix4–fix11 | 早期迭代：rootfs 安装、软件渲染、FGS 看门狗、stdio EBADF、渲染进程恢复 |
| fix13 | boot-watchdog.js 注入（前端 boot 挂起缓解） |
| fix14 | 前端黑屏根治：`100vh=0` 高度链塌陷（VIEWPORT_HEIGHT_FIX_JS） |
| fix15–16 | UI/交互修复；双向文件通道 + Shizuku 外部环境操作 |
| fix16.1 | 会话保存 EACCES link 被拒（jsonl link→rename 补丁） |
| fix17 | 首次启动引导 + 权限中心 + 完整自检 |
| fix18 | 软件渲染性能 + 内存优化 |
| **v1.1.0** | 正式版：合入 #2656/#2900/#2898 上游修复；新增升级接口 + 日志功能 |
| **v1.2.0** | 合入 #2865/#2895/#2824 上游修复；应用更名 **Deepseek harness** |
| **v1.2.1** | 应用图标替换为 DeepSeek 鲸鱼（全套 mipmap + Adaptive Icon + 主题单色层） |
| **v1.3.0** | **自适应分辨率**：手机（sw<600dp）进入桌面缩放适配模式，修复 dsh 纯桌面布局在窄屏被横向压缩的问题；平板保持真实视口 |
| **v1.3.1** | 手机布局宽度 640→480（缩放比 0.6→0.81，文字大约 45%），空状态页不再缩成中央一小条 |
| **v1.3.2** | ① write 工具 `link()` 回退 `rename`（宿主机禁硬链接 EACCES）；② bash 沙箱降级 `danger-full-access`（宿主机无 bubblewrap/Landlock）；③ 手机强制横屏 + 布局宽度动态化 |
| **v1.3.3** | 修复 v1.3.2 崩溃：sandbox 模式改由 `DSH_PERMISSION_MODE` 环境变量统一联动（approval+preset 同步），启动时自动重建旧错误配置 |
| **v1.3.4** | 回退 v1.3.1~v1.3.3 全部改动（恢复 640 布局缩放基线），**仅保留手机强制横屏** |
| **v1.3.5** | ① write 工具 `link()` 回退 `rename`（宿主机禁硬链接 EACCES，补丁级）；② bash-sandbox 运行时自动降级 `danger-full-access`（代码层，不碰配置联动）；③ 按钮失效修复（自适应判定改当前方向 `screenWidthDp`，横屏手机走真实视口） |
| **v1.3.6** | **按钮失效根治**（adb CDP 实证）：fix15 `VIEWPORT_UNITS_FIX_JS` 软件渲染下 `100vh` 探测假阳性（vhPx=0）触发 CSSOM 全量重写，锁死左侧滚动容器高度 → 设置面板与会话树重叠、吞掉按钮点击；新增 `probeSanity` 假阳性防护 + 布局宽度分层（横屏 1280/竖屏 640） |
| **v1.3.7** | 修复 v1.3.6 回归：`probeSanity` 置于 apply() 入口拦截，软件渲染下 `clientHeight` 正常但容器塌陷 0px（黑屏）被误判"页面正常" → 改为 probeSanity 仅拦截 vwfix，hfix（高度链）无条件执行 |
| **v1.3.8** | ① better-sidebar 0.13.0 前端兜底（mask 关闭残留 + 无滚动容器）；② install-harness.sh 自动补齐 profile node-pty（arm64 pty.node 免手动修复） |
| **v1.3.9** | vh 真损坏双探针 + 菜单/弹层兜底 |
| **v1.4.0~1.4.6** | 回归 v1.2.0 简单逻辑 + 插件卸载排查（WebView 时代：插件与 vh 损坏设备不兼容） |
| **v1.5.0** | **架构转型**：删除内置 WebView（软件渲染 vh 损坏/tile 内存超限/按钮失效），Web UI 改由**外部浏览器**承载；新增控制面板（状态徽章/打开浏览器/重启 dsh/日志/授权 UI）；permission-presets 兜底补丁 |
| **v1.5.1** | **双部署竞态防护**（同步占位状态）+ **状态失步自愈**（5s 端口探测修正）+ dsh 就绪**自动拉起浏览器** + 持久 bash 提示符识别加固（PB-PROMPTFIX）+ dsh-scope 双副本会话修复（#3148） |
| **v1.5.2** | **社区插件一键安装内置**：install-6-plugins.sh（modlens / better-sidebar / dsh-tui / deep-whale / dsh-browser，幂等）；预置 .npmrc 关闭 pnpm 11 `minimumReleaseAge`（当日新包不再被拒）；规避 better-sidebar 双挂载崩溃（`/sidebar/api` duplicate route）；插件脚本进 APK assets（App 重启不丢钩子）；**xdg-open 降级 shim**（设置→打开配置文件 ENOENT 报错修复，文件导出到 `ProotBox/config-export/`） |

---

## 七、可选社区插件（非内置）

**发布版（APK）不内置任何插件**——dsh 离线包仅含官方核心 bundle（dsh-base /
dsh-web-app），插件由用户在设备上按需安装（`dsh plugin add`），所有改动
保存在 rootfs 内 `~/.dsh/`，不影响发布版纯净性。

经实机验证可用的社区插件（v1.5.2 内置一键安装，安装后效果见[效果预览](#效果预览)）：
如安装不上可让内部deepseek通过仓库地址直接帮你安装

| 插件 | 版本 | 仓库 | 主要功能 |
|---|---|---|---|
| **`@linxin666/dsh-web-ui-all`** | 0.2.0 | [zhu1090093659/dsh-web-ui](https://github.com/zhu1090093659/dsh-web-ui) | dsh-web-ui 全家桶：任务看板、Git 图谱、右侧面板、SSH、皮肤中心、宠物等前端增强 |
| **`@liustack/modlens`** | 3.18.1 | [liustack/modlens](https://github.com/liustack/modlens) | 视觉插件：粘贴图片 → OCR / 版面 / 语义结构化证据，纯文本模型秒变多模态 |
| **`dsh-better-sidebar`** | 0.13.1 | [omdsh-dev/DSH-better-sidebar](https://github.com/omdsh-dev/DSH-better-sidebar) | 侧边栏变 IDE 工作台：文件编辑、终端、Git、子代理、三方 Tab |
| **`@deepseek-harness-tui/dsh-tui`** | latest | [ccch1mneyyy/dsh-TUI](https://github.com/ccch1mneyyy/dsh-TUI) | Claude Code 风格全屏 TUI（tui profile 单独安装） |
| **`@linxin666/dsh-client-ui-skin-maid-atelier`** | 0.2.0 | [Small-tailqwq/dsh-deep-whale](https://github.com/Small-tailqwq/dsh-deep-whale) | deep-whale 鲸鱼娘皮肤（maid-atelier，皮肤中心切换启用） |
| **`dsh-browser`** | 0.1.0 | [Lum1104/dsh-browser](https://github.com/Lum1104/dsh-browser) | 浏览器自动化（host 侧工具 + Chrome 扩展） |

### 7.1 安装方式

**v1.5.2 内置一键安装**（推荐）：部署时自动执行，也可手动重跑：

```bash
# 容器内终端执行（已装跳过，幂等）
bash /opt/prootbox-harness/scripts/install-6-plugins.sh
```

等价的逐条命令（任意 dsh 版本可用）：

```bash
# 容器内需先启用 pnpm（corepack enable）后执行：
dsh plugin --profile web add @linxin666/dsh-web-ui-all
dsh plugin --profile web add @liustack/modlens
dsh plugin --profile web add dsh-better-sidebar
dsh plugin --profile web add @linxin666/dsh-client-ui-skin-maid-atelier
dsh plugin --profile web add dsh-browser
dsh plugin --profile tui add @deepseek-harness-tui/dsh-tui   # TUI 是独立 profile
```

> 提示：dsh-browser 还需在平板 Chrome 手动加载扩展：
> `chrome://extensions` → 开发者模式 → 加载已解压扩展 → 选 dsh-browser 子目录。

### 7.2 已知兼容性

- **平板 1280 视口（推荐）**：插件 UI 完整展开、设置面板 348px 视口内
  不塌缩、核心按钮全部可点（CDP 逐按钮实测）
- **better-sidebar 双挂载**：全家桶（web-ui-all）内部已挂载 better-sidebar，
  **不要再把它写进 package.json bundles**（否则 `/sidebar/api` duplicate
  route 崩溃）；v1.5.2 安装脚本已内置规避
- **手机竖屏**：dsh 前端为纯桌面布局，插件面板可能出现点击错位 —
  **请旋转为横屏后使用**（或直接用平板）

---

## 八、开源与致谢

- 上游项目：[deepseek-ai/deepseek-harness](https://github.com/deepseek-ai/deepseek-harness)
  （Apache-2.0）；本应用内置其 `@deepseek-ai/dsh@0.1.0-rc.6` 离线包并合入
  社区修复（见[第四章](#四上游问题修复清单)）
- PRoot：[proot-me/PRoot](https://github.com/proot-me/PRoot)
- Shizuku：[RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku)
- 特别致谢 GitHub Discussions 中提供根因与修复方案的社区成员：
  ManTouMT（#2656）、divaliu1408（#2900）、couldbeme（#2898）、
  jc77411（#2865）、Ducheved（#2895）、yaegerzj-coder（#2824）

### 8.1 Contributors

[![Contributors](https://img.shields.io/badge/🤖_Contributors-1-2EA44F?logo=github)](#81-contributors)

> 本项目感谢以下贡献者参与测试与反馈，使其在更多设备/场景下稳定运行。
> 如需加入贡献者名单，请通过 [GitHub Issues](https://github.com/gaoyu1649-art/Deepseek-harness-for-Andriod/issues) 提交贡献说明。

<table>
  <tr>
    <td align="center" width="160">
      <a href="https://github.com/Icy-Mountain-studio">
        <img src="https://avatars.githubusercontent.com/Icy-Mountain-studio?v=4" width="80" height="80" style="border-radius:50%" alt="Icy Mountain avatar"/>
      </a>
      <br/>
      <sub><strong>Icy Mountain</strong></sub>
      <br/>
      <sub>🤖 <a href="https://github.com/Icy-Mountain-studio">@Icy-Mountain-studio</a></sub>
      <br/>
      <sub>🇨🇳 China</sub>
    </td>
  </tr>
</table>

贡献者徽章：

<a href="https://github.com/Icy-Mountain-studio">
  <img src="https://img.shields.io/badge/🤖_Contributor-Icy_Mountain-2EA44F?logo=github&logoColor=white" alt="Contributor: Icy Mountain"/>
</a>
<a href="https://github.com/Icy-Mountain-studio">
  <img src="https://img.shields.io/badge/Role-Tester_🐛-blue" alt="Role: Tester"/>
</a>
<a href="https://github.com/Icy-Mountain-studio">
  <img src="https://img.shields.io/badge/Status-Active-28A745" alt="Status: Active"/>
</a>

| 用户 | 显示名 | 角色 | 地区 | GitHub |
|---|---|---|---|---|
| `Icy-Mountain-studio` | Icy Mountain | 🐛 Tester | 🇨🇳 China | [Profile](https://github.com/Icy-Mountain-studio) |

---

> ⚠️ 免责声明：本应用仅作为 DeepSeek Harness 在 Android 环境下的容器宿主，
> 与 DeepSeek 官方无附属关系。API Key 由用户自行申请，相关费用与条款以
> 各模型服务商为准。

---

## 九、APK 发布

**APK 已经发布在 release 中** 🎉

| 版本 | 文件 | 说明 |
|---|---|---|
| v1.5.2（versionCode 40） | `Deepseek-harness-v1.5.2.apk` | 当前正式版：外部浏览器方案 + 状态自愈 + 插件一键安装 |

- **获取方式**：Release 页下载 `Deepseek-harness-v1.5.2.apk`（约 130MB，含 dsh rc.6 离线包）。
- **安装**：`adb install -r Deepseek-harness-v1.5.2.apk`（覆盖安装保留全部数据）。
- **版本历史**：v1.1-fix11 → v1.5.2 全系列归档见 Release 页及历史归档目录。
- 详细发布说明见 [`RELEASE_v1.5.2.md`](./RELEASE_v1.5.2.md)。

- [README.md](https://github.com/user-attachments/files/31191926/README.md)

