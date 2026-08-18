# DeepSeek Harness 安卓移植版（ProotBox）

> **版本 v1.5.2（build 40）** · 发布日期 2026-08-19 · 基于 DSH 0.1.0-rc.6 离线包

## 一、项目简介

DeepSeek Harness 安卓移植版：把 DeepSeek 官方的插件化 AI Agent 编排框架（[deepseek-ai/deepseek-harness](https://github.com/deepseek-ai/deepseek-harness)，"一切皆插件"）完整跑在 Android 设备上。通过 **proot 轻量容器** 在安卓沙盒内运行完整的 Linux 环境（node/dsh），配合本地化适配层，实现"手机/平板上的 DeepSeek Agent"。

### 核心架构（v1.5.0 起）

```
┌─────────────────────────────────────────────┐
│  外部浏览器（Edge/Chrome）← Web UI 承载      │
│  http://127.0.0.1:3080                      │
└────────────────────┬────────────────────────┘
┌────────────────────┴────────────────────────┐
│  ProotBox 应用（守护 + 控制面板）             │
│  · 赋予权限：proot 沙盒/Shizuku/电池保活      │
│  · 监看沙盒：dsh 生命周期/健康检查/状态修正   │
│  · 自动拉起浏览器（dsh 就绪即打开）           │
└────────────────────┬────────────────────────┘
┌────────────────────┴────────────────────────┐
│  PRoot 容器（rootfs）                        │
│  · node + dsh rc.6 离线包                    │
│  · 全权限 preset（danger-full-access）       │
│  · /mnt/sdcard 双向文件通道                  │
│  · install-6-plugins.sh（v1.5.2 插件一键装）  │
└─────────────────────────────────────────────┘
```

**v1.5.0 重大架构变更**：移除内置 WebView（WebView 软件渲染在部分设备存在 100vh 损坏 / tile 内存超限黑屏 / 按钮失效等缺陷），Web UI 改由**外部浏览器**承载，应用只负责守护沙盒与授权管理。

## 二、功能特性

- ✅ **外部浏览器方案**：dsh 就绪后自动拉起 Edge/系统浏览器打开 Web UI，界面完整无塌缩
- ✅ **控制面板**：运行状态徽章 / 打开浏览器 / 重启 dsh / 最近日志 / 授权情况（Shizuku、电池白名单、文件访问、通知）+ 权限缺失提示
- ✅ **状态自愈**：双部署竞态防护 + 5s 端口探测状态修正（UI 与实际永不脱节）
- ✅ **插件一键安装（v1.5.2）**：install-6-plugins.sh 内置，modlens / better-sidebar / dsh-tui / deep-whale / dsh-browser 一条命令装齐（幂等）
- ✅ **全权限沙盒**：danger-full-access（settings.yaml 官方配置 + permission-presets 兜底补丁）
- ✅ **/sdcard 双向通道**：容器 ↔ 安卓外部存储互写互读
- ✅ **离线包**：dsh rc.6 + node-pty arm64 + bash 沙箱降级补丁，无需联网编译
- ✅ **设备端升级补丁机制**（apply-upgrades，幂等）
- ✅ **社区 bug 修复**：持久 bash 提示符识别加固、dsh-scope 双副本会话修复（见第四节）

## 三、构建与安装

### 构建（Android 项目）

```bash
cd src_lite
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

要求：Android SDK（build-tools 35+）、JDK 17+。

### 安装

```bash
adb install -r app-debug.apk   # 覆盖安装保留数据
```

首次启动自动部署：rootfs 解压 → dsh 离线包释放 → install-harness.sh（含全部补丁 + 插件安装钩子）→ dsh 启动 → 状态修正 → 自动拉起浏览器。

### 离线包重打包（可选，dsh 版本升级时）

```bash
# 从 dsh 官方包构建离线包（tar.zst），需 Linux 打包机
python _repack_dsh_v132.py   # 参考脚本
```

## 四、版本历史

| 版本 | 要点 |
|---|---|
| v1.1-fix11 | 早期 WebView 注入雏形 |
| v1.2.0 | 无条件 vh 换算 + 高度链（稳定基线） |
| v1.3.5/1.3.6 | 按钮失效/黑屏回归修复迭代 |
| v1.3.7 | probeSanity 回归修复（只拦 vwfix 不拦 hfix） |
| v1.3.8 | better-sidebar 0.13.0 缺陷兜底 + node-pty 自动补齐 |
| v1.3.9 | vh 真损坏双探针 + 菜单/弹层兜底 |
| v1.4.0~1.4.6 | 回归 v1.2.0 简单逻辑 + 插件卸载排查（WebView 时代） |
| **v1.5.0** | **架构转型：删除内置 WebView，外部浏览器方案 + 控制面板 + 授权 UI** |
| **v1.5.1** | **双部署竞态修复 + 状态失步自愈 + 自动拉起浏览器 + 社区 bug 修复** |
| **v1.5.2** | **插件一键安装内置：install-6-plugins.sh（幂等）+ pnpm minimumReleaseAge 规避 + better-sidebar 双挂载修复** |

## 五、v1.5.2 社区插件安装（新增）

**背景**：v1.5.1 实测安装插件暴露 4 个痛点，v1.5.2 全部内置解决：

| 痛点 | v1.5.2 解决 |
|---|---|
| pnpm 11 `minimumReleaseAge` 拒绝当日新发布包 | 预置 `profiles/web|tui/.npmrc` 关闭（minimumReleaseAge=0） |
| rootfs 无 git，`github:` 前缀安装失败 | 全部改用 npm 包名（作者已发布 npm 包） |
| better-sidebar 双挂载崩溃（`/sidebar/api` duplicate route） | 全家桶已内部挂载，安装脚本不进 bundles |
| App 重启覆盖插件安装钩子 | 脚本进 APK assets（install-6-plugins.sh），每次部署自动重放 |

**安装的插件**（详见根 README 第七章）：

- `@linxin666/dsh-web-ui-all` 0.2.0（全家桶）
- `@liustack/modlens` 3.18.1（视觉）
- `dsh-better-sidebar` 0.13.1（侧边栏 IDE）
- `@deepseek-harness-tui/dsh-tui`（TUI，tui profile）
- `@linxin666/dsh-client-ui-skin-maid-atelier` 0.2.0（deep-whale 皮肤）
- `dsh-browser` 0.1.0（浏览器自动化，host 侧）

手动重跑（幂等）：

```bash
bash /opt/prootbox-harness/scripts/install-6-plugins.sh
```

## 六、社区 bug 修复（v1.5.1+ 内置）

| # | 问题 | 根因 | 修复 |
|---|---|---|---|
| 1 | 持久 bash 命令结束识别失败，等 3.5s 超时兜底 | `dsh-tool-bash-persistent` 提示符暗号不匹配：`stripPrompt` 硬编码 `slice(0,-31)`、`promptCompleted` 仅精确匹配，底层 PS1 带尾部空白/CRLF/颜色码即失败 | ① 裁剪长度改 `SHELL_PROMPT.length`；② 结束判定放宽（容忍尾部转义/空白）。补丁脚本 `fix-persistent-prompt.js`（幂等，PB-PROMPTFIX 标记） |
| 2 | 新建/恢复会话报 `refusing to compose an unscoped context`（rc.6/rc.7，社区 #3148） | engine 与 profile 各装一份 `dsh-scope`，`Symbol('dsh.scope')` 模块局部 identity 不共享 | 一行修复：`Symbol.for('dsh.scope')`（全局注册表跨副本共享），install-harness.sh 4.8 节自动应用 |
| 3 | Git 安装未 build 插件导致 backend 崩溃（社区 #3154） | 插件 exports 指向不存在的 dist/，plugin tree 加载失败拖垮整个 backend | 规避：插件安装使用已发布（带 dist）的版本；已记录待官方 loader 隔离修复 |
| 4 | FS_NOT_OBSERVED 文件监听误报（社区 #3153） | bash 修改文件后观察契约判定 | 已记录，待官方修复 |
| 5 | permission-presets 崩溃（v1.5.0） | 组合为 custom 时 `Assignment to constant variable` | `let defaultPreset` + custom→danger-full-access 兜底（install-harness.sh 4.6 节） |

## 七、使用说明

1. **打开应用** → 控制面板显示部署进度 → dsh 就绪后**自动拉起浏览器**
2. 浏览器地址 `http://127.0.0.1:3080`（也可手动点"打开浏览器"）
3. 设置 → 模型 → 填入 DeepSeek API Key（写 `~/.dsh/.credentials.yaml`）
4. 新建会话 → 对话（Agent 可直接操作文件/终端）
5. （可选）安装社区插件：控制面板 → 高级工具 → 终端 →
   `bash /opt/prootbox-harness/scripts/install-6-plugins.sh`

### 常见问题

- **浏览器未自动弹出**：点控制面板"打开浏览器"，或确认 dsh 状态为"运行中"
- **应用显示失败但浏览器能开**：v1.5.1 状态修正 5s 内自愈（探测端口存活即修正 Running）
- **权限相关**：控制面板"授权情况"卡片一键处理（Shizuku / 电池白名单 / 文件访问）
- **插件安装失败**：查看 `run/install-6-plugins.log`
- **建议定期重启设备**：清理历史残留进程（旧 UID 孤儿 node 占 ~1.5GB）

## 八、已知问题与限制

- dsh rc.6 的权限插件要求 sandbox/approval 组合匹配预设，已用 permission-presets 兜底补丁（custom→danger-full-access）
- 手机（小屏）建议横屏使用（dsh 桌面布局）
- dsh-browser 的 Chrome 扩展需手动加载（chrome://extensions → 开发者模式 → 加载已解压扩展）

## 九、许可证与致谢

- 基于 MIT 许可的 [deepseek-ai/deepseek-harness](https://github.com/deepseek-ai/deepseek-harness)
- 感谢社区（GitHub Discussions #3148/#3151/#3153/#3154/#2596 等）的 bug 报告与修复思路
- 感谢 Icy Mountain 参与测试与反馈
