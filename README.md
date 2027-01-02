# DSH Mobile

在 Android 手机上独立运行的 DeepSeek Harness（DSH）客户端：内嵌官方 `dsh web` 引擎，用 WebView 显示官方界面，并加上手机端原生增强（设置、会话模式、启动壳、引擎保活、内嵌 ADB / Shizuku / Termux 桥等）。

> 本仓库只包含源码与构建脚本；不包含引擎二进制（`assets/engine.zip`、`assets/dshhome.zip`）、Node 运行时、登录凭据或任何本机数据。

## 结构

```
AndroidManifest.xml
build-app.sh                # Termux 内构建脚本（aapt2 / kotlinc / javac / d8 / apksigner）
src/dev/dsh/mobile/         # Kotlin + Java 源码
  MainActivity.java         # 主界面：WebView、引擎启动、JS 注入、返回键、模式选择器
  SettingsActivity.kt       # 原生设置主页（Kotlin，统一 Ui 设计系统）
  SettingPageActivity.kt    # 各设置子页（官方设置/能力/扩展/会话模式/提示词/权限/关于…）
  Ui.kt                     # 统一设计系统（颜色/间距/组件工厂）
  EngineService.kt          # 前台服务 + 后台预热引擎（开机/重建自动拉起）
  BootReceiver.kt           # 开机 / 应用更新后启动引擎服务
  DeviceBridge.java         # 本地设备桥 HTTP 服务（shell / termux / a11y / 内嵌 ADB）
  DshAccessibilityService.kt
  VirtualScreenRunner.java
  WorkspaceDocumentsProvider.kt # 把 App 工作区以只读文档树交给系统文件管理器
  AppUpdater.java           # GitHub Releases 应用自更新（下载 / SHA-256 校验 / 调起安装器）
  ApkFileProvider.java      # 只向系统安装器提供已下载的更新 APK
res/                        # 图标、无障碍配置等
libs-java/                  # Shizuku API jar
device-bridge/index.mjs     # 手机设备桥 MCP 服务器（Node）
self-bridge/index.mjs       # 自改造端口 MCP 服务器（127.0.0.1:38473；exec/read/write/list/info/restart）
self-bridge/self.mjs        # 自改造端口命令行客户端
selfdev/                    # 自更新脚本（检查官方更新 / 重建引擎）
engine-patches/             # 本应用对官方 dsh 引擎的 Android 兼容补丁（可重复应用）
build-official-engine.mjs   # 从官方 dsh 包构建 Android 引擎 zip
build-web-engine.mjs
prepare-dshhome.mjs         # 生成 dsh-home 模板 zip（不含凭据）
zipdir.mjs / wslog.cjs
```

## 构建

构建在手机上的 Termux 里完成（无需电脑）：

1. 安装依赖：Termux 内 `openjdk-21`、`kotlin`、`d8`（android-tools）、`aapt2`、`apksigner`、`zig`?（按本机实际）；把 Android SDK 的 `android.jar` 放到 Termux home（`~/android.jar`）。
2. 把 `app/` 复制到 Termux，放好 `assets/engine.zip`（官方 dsh 引擎，可由 `build-official-engine.mjs` 生成）和 `assets/dshhome.zip`（dsh-home 模板）以及 `libs/`（arm64-v8a 原生库，见下）。
3. 运行 `bash build-app.sh <项目目录>` → 产物 `build/app-signed.apk`。

`build-app.sh` 流程：`aapt2 compile/link` → `kotlinc`（.kt 存在时，含 Java 源码作为符号）→ `javac` → `d8`（含 kotlin-stdlib.jar）→ 打包 assets/libs → `apksigner` 签名。

## 原生库（libs/arm64-v8a）

- `libnodejs.so`：Termux 标准 Node 24（bionic），用于运行 `dsh web` 引擎（从 Termux 仓库的 `nodejs-lts` 包提取）。
- 其依赖库按 soname 放在同目录：`libcares.so`、`libcrypto.so.4`、`libssl.so.4`、`libicu*.so.79*`、`libsqlite3.so*`、`libz.so.1*`、`libc++_shared.so`、`librg.so`（ripgrep）等；`LD_LIBRARY_PATH` 指向 nativeLibraryDir。
- `libbash.so`（Termux bash 5.2）、`libgit.so`（Termux git 2.98）、`libgit-remote-http.so`、`libless.so` 及其依赖（`libpcre2-8.so`、`libiconv.so`、`libcurl.so`、`libnghttp2.so`、`libnghttp3.so`、`libssh2.so`、`libssl.so.3`、`libcrypto.so.3`、`libreadline.so.8`、`libncursesw.so.6`、`libandroid-support.so`）。
- 说明：这部分二进制不随源码提供，需要自行从 Termux 包/官方发布中获取。

Android 10+ 的 W^X 限制不允许 App 执行私有数据目录（`files/`）里的文件，所以可执行文件都必须以 `lib*.so` 名义放进 APK 的 `lib/arm64-v8a`。`MainActivity` / `EngineService` 每次启动都会在 `files/bin` 和 `files/git-core` 下重建指向 nativeLibraryDir 的符号链接，并给引擎进程设置 `GIT_EXEC_PATH`、`GIT_TEMPLATE_DIR`、`GIT_SSL_CAINFO`、`GIT_TERMINAL_PROMPT=0`。git 的 HTTPS helper（`git-remote-https`）经 `GIT_EXEC_PATH` 找到。

## 主要功能

- 引擎：本地 `dsh web`（端口 38471），Termux Node 24，dsh-home 位于 App 私有目录；`EngineService` 前台保活 + 开机/重建自动预热（BootReceiver）；Node 编译缓存加速冷启动。
- 启动壳：原生画面仿官方欢迎页（探索未至之境 / 输入卡片），引擎就绪后淡入官方 Web UI。
- 右上 3 个工具按钮（工作区文件 / 新建终端 / 更多工具）注入官方顶栏 DOM（仅在欢迎/对话页），点击走 `DSHMobile.tapRightTool` → 真实 input tap。
- 会话模式（设置 → 会话模式）：内置 4 个 + 自定义模式（如 考公答题 / 命理分析 / HiFi 选耳机），选择后把模式提示词写入系统提示词 personaPrefix 并重启引擎；点首页「标准模式」弹出可滑动选择列表。
- 设置：统一使用 `Ui.kt` 设计系统（白底、行分隔、线性图标、16sp 标题、12sp 说明）；官方设置（账号/模型/用量/插件）合并到一页。
- 设置（2026-12-31 起）：点击账号菜单里的「设置」直接进入**官方 DSH 设置界面**，手机竖屏使用「列表 → 详情」两级页面，自动返回上方工具栏；插件注册的「桌宠配置 / 费用 / bili 设置」等设置页与官方设置一起显示。旧的 `SettingsActivity / SettingPageActivity` 保留作原生能力兜底入口。
- 系统提示词入口（1.0.10 起）：官方设置列表底部新增「系统提示词」，打开原生编辑页，用户可自行查看/修改 `cordis.patch.yml` 的 `personaPrefix`，保存时自动备份并重启引擎生效。
- ADB 桥与 Termux 设置：官方设置列表底部新增「ADB 桥」「Termux」入口。ADB 桥页显示无线调试/内嵌 ADB/Shizuku/设备桥状态，可一键测试内嵌 ADB 并打开开发者选项；Termux 页可查看安装和执行状态、输入命令并执行、打开 Termux。两个页面统一使用原生 DSH Mobile 风格，不依赖 Shizuku，Termux 命令走本地 ADB `run-as com.termux`。
- 底部插件栏：注入 CSS 把对话输入框下方的插件统计（轮次、Token、费用、上下文占用等）排成**连续文档流**：字号统一、按顺序挨个排、排不下自动换行；统计/费用/上下文点击弹层保留原功能。
- 文件夹显示：官方「在文件夹显示 / 显示文件位置」在 Android 上通过引擎权限补丁（`dsh-native-command`、`dsh-host-open-in-app`）转发到 App 设备桥 `/open-folder`，前台用手机自带「文件管理」（荣耀文件管理器）打开；公共目录直达真实路径，App 私有工作区按需同步镜像到 `Android/data/dev.dsh.mobile/files/workspace-mirror/` 后用文件管理打开（跳过 `.git`、`node_modules` 等依赖目录，单次最多 1500 个文件 / 200MB；仅镜像查看，文件管理里的修改不会回写工作区），文件管理器不可用或镜像失败时才回退系统文件选择器。不占后台虚拟屏、不消耗模型 Token。
- 软件更新：官方设置列表底部新增「软件更新」入口（也可在每次启动后每 24 小时静默检查一次）。优先通过 GitHub API 读取 `CQY118851/dsh-mobile` 最新 Release 的 `update.json` 与 APK（移动网络直连 github.com 不稳定时仍可用）；确认更新后立即转入**后台下载**，进度显示在 Android 通知栏，可继续使用应用。下载源支持 `update.json` 的 `mirrors` 数组、内建 `gh-proxy.com` / `gh-proxy.org` 镜像前缀和 GitHub API 资产地址，15 秒内不足 300KB 会自动切换下一线路；下载完校验 SHA-256，完成后通知栏弹出「已下载完成」，点击通知调起系统安装器安装（不卸载、不清数据）。
- 回复与操作提醒（2027-01-02 起）：助手每轮回复完成后，只要该回复不在当前前台查看的对话中，就通过高优先级 Android 通知「对话回复提醒」弹出提醒；提问/确认/审批卡片出现时立即走「需要你操作」通知（当前前台对话内也不会漏）。通知标题带对话名，点击通知回到 App 并自动切换到对应对话、滚动定位到该条回复或问题卡片；离开对话或问题被回答后自动取消通知。Honor MagicOS 默认把新通知类别的「横幅通知」关掉，需要在系统「通知管理 → DSH Mobile → 对话回复提醒 / 需要操作提醒 → 提醒方式」里手动勾选「横幅通知」，否则只会进通知中心和锁屏。
- 深色模式（2027-01-02 起）：原生界面跟随系统深浅色切换（状态栏、设置页、ADB/Termux 页、后台屏小窗与接管页）；Web UI 注入跟随系统的主题与配色，关闭硬编码的浅色强制。
- 启动优化（2027-01-02 起）：修复 `--patch` 参数顺序（必须在 `--profile web` 之后、`--no-open` 之前），首屏加载时延迟启动非必需 MCP 服务，`视频模式`与语音输入等 bundle 按需加载，平板实测引擎启动后页面与 MCP 在约 6 秒内就绪。
- 系统提示词可编辑（写 cordis.patch.yml 的 personaPrefix 并自动备份，官方设置「系统提示词」入口）；配置导出/导入；会话模式、思考显示（展开思考 / 中文思考）。
- 设备能力：内嵌无线 ADB（基于 adb 配对密钥，经 adb-cli.mjs，**优先使用**）、Shizuku 仅作可选回退、无障碍服务、Termux run-as、虚拟屏（VirtualScreenRunner）、局域网访问开关。
- 终端工具链：App 内 `bash` / `git` / `less` 可直接使用（`git init/commit/clone https` 已验证）；git 全局身份、HTTPS CA、credential.helper=store 已配置，可读写 GitHub 仓库。
- 自改造端口：`self-bridge` 在 127.0.0.1:38473 提供本机 HTTP + MCP（`mcp__self__self_info/self_exec/self_read/self_write/self_list/self_restart_engine`），可用 App uid 的 bash 随时改配置、改源码、改引擎、构建并安装自己；`node ~/self.mjs ...` 为命令行客户端。
- 本地视觉工具：APK 内嵌 llama.cpp mtmd 运行时，`mcp__vision__analyze_image` / `mcp__vision__vision_status` 使用设备本地的 `MiniCPM-V 4.7 1B Q4_K_M` + mmproj 做截图理解/OCR（模型文件约 1.78 GB，放在 `files/models/`，不在 APK 内；**只有调用时才加载，进程结束即释放，不做常驻**；CPU 推理较慢，按需调用，源码见 `vision-mcp/`）。
- 断网保护小智能体：`EngineService` 启动极轻量的 `offline-agent/index.mjs`（不加载 1B 模型），每 60 秒检查网络、在线每 5 分钟及检测到断网时立即快照最新会话文件、未提交 Git diff/未跟踪小文件和最近修改文件，保存在 `$DSH_HOME/offline-agent/checkpoints/`，最新恢复摘要为 `offline-agent/latest.md`；源码见 `offline-agent/`。
- 侧栏实时余额：注入 WebView 后在左侧栏账号头像行右侧显示一个余额小徽标（`¥充值+赠金`，每 30 秒刷新；侧栏打开/页面可见时刷新），不改变官方账号菜单点击；原生代码读取本机已登录凭据后调用 DeepSeek Platform 的 `get_user_summary`，未登录或 token 失效时自动隐藏。
- 数字助理服务：保留 `DshVoiceInteractionService` / `DshVoiceSessionService` / `DshRecognitionService`（manifest 声明 `BIND_VOICE_INTERACTION` 与 `android.service.voice.VoiceInteractionService`，`res/xml/voice_interaction_service.xml` 声明 session/recognition service），但**当前系统默认助理是 YOYO（MagicVoice）**；DSH Mobile 不再自动申请 ASSISTANT role，也不会改 `voice_interaction_service`/`assistant`。
- 后台屏输入：**绝不切换系统默认输入法**。旧隐藏输入法 `DshImeService` 已按用户要求从源码与 manifest 移除（系统保持百度输入法）。`mcp__adb__vscreen_text` 和接管页「粘贴文字」都改为**剪贴板粘贴**：先把文字写入系统剪贴板（设备桥 `/clipboard` 或 `ClipboardManager`），再向后台屏发送 `KEYCODE_PASTE`；不再使用 `input text` 或输入法。
- 后台屏按对话隔离：每个 DSH 对话（session）各自保留一块 720×1600 虚拟屏；App 注入 JS 上报当前会话（`[data-conversation-session]`，备用 `dsh-session-panel-toggle-<id>`），MCP 在 `files/vscreen-sessions.json` 维护会话到 display/live 文件的映射，runner 目录为 `/data/local/tmp/dsh_vscreen/sessions/<safe>/`，实时画面写到 `files/vscreen/<safe>/live.jpg`。切换对话时右上角小窗自动换成该对话的后台屏，没有则隐藏；`vscreen_*` 工具自动作用于当前对话。旧的全局屏保留为 manhua 项目会话的 legacy 条目，不随其他对话显示。
- 后台屏直播与接管：`VirtualScreenRunner` 每 ~0.7s 抓一帧、每 ~1.2s 写 480px 宽 JPEG；MainActivity 在对话界面悬浮一个 92dp 宽的白卡小窗（可拖动，位置存 SharedPreferences `bg_right`/`bg_top`，仅显示当前对话的后台屏），点按打开 `VscreenMirrorActivity` 接管（触摸/滑动/返回键/主页/「粘贴文字」；输入映射到 `input -d <id>`）。
- 视觉统一：所有自绘原生界面（设置页、后台屏小窗、接管页）采用 DSH/DeepSeek Harness 官方风格——白底、浅灰卡片、#E8EAED 发丝边、16–22dp 圆角、#4D6BFE 强调色、胶囊按钮、浅色状态栏。

## 备注

- 包名 `dev.dsh.mobile`。
- Android 目标版本：`targetSdkVersion 37`（Android 17）；设备为 Android 17 / MagicOS 11（`ro.product.cpu.pagesize.max=16384`，当前实际页大小 4096）。
- 发布构建需 `android:debuggable="false"`：Android 17 会对可调试应用弹「Android 应用兼容性」警告（含 16 KB ELF 对齐检查）。当前内置原生库仍是 4 KB 对齐（需要 LLD 18+/NDK r28+ 重新链接才能做真正的 16 KB 对齐，`patchelf`/`objcopy` 无法安全修复 PT_GNU_RELRO）；本机页大小 4 KB 可正常运行，非 debuggable 构建不会弹该提示。
- 引擎与 dsh-home 模板需自行准备；官方 dsh 版本兼容 0.3.0 系列。
- 本仓库用于分享客户端实现，不含任何账号、令牌或用户数据。
- 仓库地址：<https://github.com/CQY118851/dsh-mobile>。

## GitHub Releases 应用更新

App 端固定读取最新 Release 里的两个资产：

- `update.json`：

```json
{
  "versionCode": 13,
  "versionName": "1.0.10",
  "asset": "DSH-Mobile.apk",
  "sha256": "<64 位小写 SHA-256>",
  "notes": "更新说明",
  "mirrors": [
    "https://gh-proxy.com/https://github.com/CQY118851/dsh-mobile/releases/download/v1.0.10/DSH-Mobile.apk"
  ]
}
```

- `DSH-Mobile.apk`：`AndroidManifest.xml` 的 `versionCode` 必须等于 `update.json` 的 `versionCode`（当前版本为 `13` / `1.0.10`）。
- `mirrors` 可选，最多 6 个 HTTPS 地址；不提供时 App 会自动拼 `gh-proxy.com`、`gh-proxy.org` 镜像地址并保留 GitHub API 资产地址作为回退。

发布步骤：构建 `build/app-signed.apk` → 复制为 `DSH-Mobile.apk` 并计算 `sha256sum` → 写入 `update.json`（可加 `mirrors`）→ 在 GitHub 创建 Release（tag 例如 `v1.0.10`，Assets 上传这两个文件）→ 手机/平板打开「设置 → 软件更新」检查并安装。首次安装需要允许 DSH Mobile「安装未知应用」。更新安装通过自定义 `ApkFileProvider`（`dev.dsh.mobile.apk`）授予系统安装器临时读取权限，无需外部存储权限，也不会清空 App 数据。

## 更新记录（2027-01-02）

- 跟随系统深浅色：原生页面/后台屏小窗与接管页、Web UI 注入样式改为深浅色自适应；新增 `values-night/styles.xml`、原生调色板 `Ui.kt` 深浅色。
- 通知重构：回复/操作通知按对话独立编号，标题带对话名；每轮回复和待回答卡片都触发，仅当前前台对话内不弹回复提醒；点击通知切换对话并定位到消息/问题；通知渠道升级为 `v3`，并在升级时清理旧版重复渠道。MagicOS 需在系统通知类别里打开「横幅通知」才会横幅弹出（README 已记录）。
- 修复应用启动慢：修正引擎 `--patch` 参数顺序；页面先加载，非必需 MCP 与「视频模式」/语音输入 bundle 按需加载；平板实测约 6 秒就绪。
- 新增「视频模式」插件与本地 ffmpeg/ffprobe 打包（支持抖音/B 站/YouTube 解析、旁白转写），语音输入接入 DeepSeek/SenseVoice；设置中新增相关插件设置入口。
- 应用更新补充：`update.json` 获取增加 gh-proxy 镜像回退，保持后台下载 + 通知安装流程。
- 增设「系统跟随」深色/浅色修复与「在文件夹显示」荣耀文件管理直开（工作区镜像）在 `1.0.7` 之后正式随 `1.0.8` 发布。
- `1.0.9` 修复语音输入：应用申请录音权限并经 `onPermissionRequest` 授权给 WebView，清单加入 `RECORD_AUDIO` 与 `MODIFY_AUDIO_SETTINGS`；打开设置/模态框时自动隐藏后台屏悬浮小窗，回到对话后再显示。
- `1.0.10` 官方设置列表恢复「系统提示词」入口：用户可在原生编辑页自行修改 personaPrefix，保存自动备份并重启引擎生效。

## 更新记录（2026-12-31）

- 官方设置改为手机端两级页面（列表/详情）并保留插件设置分区；底部插件栏改为统一字号文档流自动换行，弹层样式隔离修复。
- 新增 GitHub Releases 应用自更新（`AppUpdater.java`、`ApkFileProvider.java`、`REQUEST_INSTALL_PACKAGES`、`mobile_ui.js` 设置入口与自动检查）。
- 应用更新改为后台下载 + Android 进度/完成通知，支持镜像自动切换、慢速线路自动跳过、SHA-256 校验和点击通知安装（`1.0.6`）。
- 待处理问题/计划审批卡片在前台和后台都会立即发 Android 通知提醒，离开应用也不会漏掉；修复同在会话内只看前台导致不弹通知的问题（`1.0.7`）。
- 「在文件夹显示」接入 Android 文件管理：`DeviceBridge` `/open-folder`、`WorkspaceDocumentsProvider`（回退用）、`engine-patches` 中 `dsh-native-command` 与 `dsh-host-open-in-app` 补丁；私有工作区自动镜像到 App 外部目录后由荣耀文件管理打开。
- 新增「ADB 桥」「Termux」原生设置页（`AdbTermuxActivity.kt`）及官方设置列表入口；可测试内嵌 ADB、查看连接状态、直接运行 Termux 命令。
- 新增「需要你操作」Android 高优先级通知：提问/确认卡片等待回答且 App 在后台或锁屏时弹出提醒，点击通知回到 App。

## 更新记录（2026-12-27）

- 定版前代码审查修复：默认 Shell 全链路改为**本地 ADB 优先**（Shizuku 仅回退，移除 `/shell` 自动弹 Shizuku 授权；ADB 客户端先试缓存端口，不再每条命令等 mDNS 2.5 秒）；数字助理改回 YOYO 并删除自动抢 role/voice 的线程；删除启动 15 秒后若 GitHub 不可达就自动打开 VPN 并盲点主屏的逻辑；DeviceBridge 改为进程级共享单例；引擎重启/修复现在会真正杀掉由 EngineService 启动的引擎并加看门狗互斥；禁用自动备份（`allowBackup=false`）、非调试包关闭 WebView 远程调试并移除混合内容放行；API 35+ 才加系统栏 padding（修复旧系统重复留白）；设置子页支持预测性返回。
- 新增本地视觉工具：APK 内嵌 llama.cpp mtmd 运行时与模型分发的 `mcp__vision__*`；使用 `MiniCPM-V 4.7 1B`（ModelScope 官方 GGUF，约 0.67GB）与 `mmproj-model-f16.gguf`（约 1.11GB），模型位于 `files/models/`；`vision_status` 可检查就绪状态。模型下载与运行时文件清单见 `vision-mcp/README.md`。
- 新增极轻量断网保护守护：不加载大模型、不占明显资源；网络突然断开时自动将有价值的会话/代码快照落盘，最新摘要在 `offline-agent/latest.md`，便于断网后继续工作。
- 新增左侧栏实时余额徽标：在账号头像同行右侧显示充值+赠金合计，每 30 秒更新一次，点击仍进账号菜单；原生读取平台余额接口，避免每次点开设置查看。
- 终端工具链落地：APK 内置 Termux bash 5.2 / git 2.98 / less，`files/bin` 符号链接 + `GIT_*` 环境；环境面板不再报 `git not found`，Agent 的 bash 工具恢复可用。
- 引擎补丁固化到 `engine-patches/`：会话尚未创建时的图片上传自动建会话、attachment 硬链接失败回退复制 + 目录 fsync 容错、flock 纯 JS、会话 JSONL 链接失败回退 rename。
- 修正 README 与仓库实际结构不一致之处（Kotlin 文件名、目录布局、原生库清单）。
- 新增自改造端口 `self-bridge`（38473）与客户端 `self.mjs`：MCP/HTTP 提供 self_info/exec/read/write/list/restart-engine；已在 profile 加 `mcp-self` 行（引擎重启后随引擎启动），技能 `self-modify` 记录改造流程。
- 新增默认数字助理服务（VoiceInteractionService/VoiceInteractionSessionService/RecognitionService）与 `ACTION_ASSIST` 入口，可将 DSH Mobile 设为系统的数字助理；修复 git 编译期 `SHELL_PATH`（Termux 的 `/data/data/com.termux/files/usr/bin/sh` 在 App 里不可执行）→ 原位改写为更短的 `/data/user/0/dev.dsh.mobile/files/sh`（`files/bin/sh`→libbash.so），credential helper 可用；dshhome 模板同步纳入 self-bridge/技能/最新 AGENTS/profile。
- 适配 Android 17：targetSdk 37；manifest 改为 release（`debuggable=false`）以消除系统的「可调试应用/16 KB 对齐」兼容性提示；`files/sh` 链接由 MainActivity/EngineService 持久创建；构建前清理 `libs/*.pre-shellpatch` 等备份文件，避免打进 APK。
- 默认权限：MainActivity/EngineService 为引擎设置 `DSH_PERMISSION_MODE=danger-full-access`，profile 的 `permission` 默认 `defaultPreset: danger-full-access`（用户授权本地 ADB/设备桥/后台屏/Termux/工作区权限修改自动执行，不弹审批框）；EngineService 增加 20s 看门狗，Activity 不在或日志陈旧时自动拉起引擎；后台屏默认操作写入 AGENTS/persona。
- 后台屏会话归属补丁：引擎 `@deepseek-ai/dsh-mcp-client/lib/index.js` 给 `serverName: adb` 的 MCP 调用注入当前 Agent 会话 ID（`__dshSessionId`），`adb-bridge` MCP 用它把后台屏绑定到发起对话；补丁源文件在 `engine-patches/node_modules/@deepseek-ai/dsh-mcp-client/lib/index.js`，`adb-bridge` MCP 源码在 `adb-bridge/index.mjs`。
- ~~默认数字助理（2026-12-27 已切换）~~（**历史，已回退**）：曾停用 YOYO 并把 `voice_interaction_service`/`assistant`/ASSISTANT role 指向 DSH；2026-12-27 15:41 按用户要求已恢复 YOYO，并移除 MainActivity 中自动回写助理的线程。现在不要再停用 YOYO，除非用户明确要求。
- 接管页：`VscreenMirrorActivity` 通过 intent 的 `sessionId` 和 `files/vscreen-sessions.json` 获取对应 display/live；按 live 文件新鲜度判断后台屏是否运行，避免误报“未运行”。
- 后台屏按会话独立 + `VscreenMirrorActivity` 接管页 + 剪贴板粘贴输入（无隐藏输入法）；EngineService 看门狗 + `stopWithTask=false`；profile `permission` 默认 `danger-full-access` 与 `DSH_PERMISSION_MODE` 环境双保险。

## 更新记录（2026-12-25 晚）

- Kotlin 重写：`Ui.kt` 设计系统、`SettingsActivity.kt`、`SettingPageActivity.kt`、`EngineService.kt`、`BootReceiver.kt`、`DshAccessibilityService.kt`（剩余 Java：MainActivity / DeviceBridge / VirtualScreenRunner）。
- 启动优化：EngineService 系统重建（sticky）时自动预热引擎；Node 编译缓存；启动壳仿官方欢迎页并等到官方 UI 真正渲染完成才切换；端口探测超时缩短。
- 横屏/平板：原生页面内容最大 720dp 居中；宽度 ≥768dp 时自动打开官方左侧栏；外部链接改为 App 内置网页（顶部返回/标题/关闭）；3 个工具按钮在宽屏使用 DOM 实测坐标。
- 会话模式：内置 4 个 + 自定义（保存在 files/session-modes.json，可从旧 DSH-Android 迁入）；选择后把提示词写入系统提示词 personaPrefix（<!--DSH_MODE--> 块）并重启引擎生效（dsh 只在启动时读取该配置）；重复选择当前模式不再重启。
- 登录：登录页改用电脑版网页登录页（sign_in?variant=harness，自带微信二维码）；登录弹窗提供「微信扫码」（截屏相册扫码）、「拉起微信登录」（weixin://dl/businessWebview）与「关闭」。
- 官方设置面板/插件页等弹层支持系统返回键逐级关闭；扩展页的 DSH 插件商店改为内置网页打开。
- 原生设置页与子页统一 `Ui.kt` 风格；官方设置（账号/模型/用量/插件）合并到一页。
