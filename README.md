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
- 系统提示词可编辑（写 cordis.patch.yml 的 personaPrefix 并自动备份）；配置导出/导入；会话模式、思考显示（展开思考 / 中文思考）。
- 设备能力：内嵌无线 ADB（基于 adb 配对密钥，经 adb-cli.mjs）、Shizuku 回退、无障碍服务、Termux run-as、虚拟屏（VirtualScreenRunner）、局域网访问开关。
- 终端工具链：App 内 `bash` / `git` / `less` 可直接使用（`git init/commit/clone https` 已验证）；git 全局身份、HTTPS CA、credential.helper=store 已配置，可读写 GitHub 仓库。
- 自改造端口：`self-bridge` 在 127.0.0.1:38473 提供本机 HTTP + MCP（`mcp__self__self_info/self_exec/self_read/self_write/self_list/self_restart_engine`），可用 App uid 的 bash 随时改配置、改源码、改引擎、构建并安装自己；`node ~/self.mjs ...` 为命令行客户端。
- 默认数字助理：实现 `DshVoiceInteractionService` / `DshVoiceSessionService` / `DshRecognitionService`（manifest 声明 `BIND_VOICE_INTERACTION` 与 `android.service.voice.VoiceInteractionService`，`res/xml/voice_interaction_service.xml` 声明 session/recognition service），可被系统选为默认数字助理；助理手势打开 DSH Mobile 主界面（`startVoiceActivity`），同时 MainActivity 接受 `android.intent.action.ASSIST`。
- 后台屏输入法：`DshImeService` 是无键盘界面的极简 InputMethodService（默认不被设为输入法）。后台虚拟屏操作需要输入时临时 `ime set dev.dsh.mobile/.DshImeService`，避免系统键盘弹到用户主屏，操作后切回原输入法；文本仍通过 `input -d <display> text` 注入。
- 后台屏直播与接管：`VirtualScreenRunner` 每 ~0.7s 抓一帧、每 ~1.2s 把 480px 宽 JPEG 写到 App 外部文件 `vscreen-live.jpg` 和 `vscreen-meta.txt`；MainActivity 在对话界面悬浮一个 92dp 宽的白卡小窗（可拖动，位置存 SharedPreferences `bg_right`/`bg_top`，后台屏未运行时隐藏），点按 `VscreenMirrorActivity` 可看大画面并用触摸/滑动/返回键/主页/文字输入接管（输入映射到 `input -d <id>`）。
- 视觉统一：所有自绘原生界面（设置页、后台屏小窗、接管页）采用 DSH/DeepSeek Harness 官方风格——白底、浅灰卡片、#E8EAED 发丝边、16–22dp 圆角、#4D6BFE 强调色、胶囊按钮、浅色状态栏。

## 备注

- 包名 `dev.dsh.mobile`。
- Android 目标版本：`targetSdkVersion 37`（Android 17）；设备为 Android 17 / MagicOS 11（`ro.product.cpu.pagesize.max=16384`，当前实际页大小 4096）。
- 发布构建需 `android:debuggable="false"`：Android 17 会对可调试应用弹「Android 应用兼容性」警告（含 16 KB ELF 对齐检查）。当前内置原生库仍是 4 KB 对齐（需要 LLD 18+/NDK r28+ 重新链接才能做真正的 16 KB 对齐，`patchelf`/`objcopy` 无法安全修复 PT_GNU_RELRO）；本机页大小 4 KB 可正常运行，非 debuggable 构建不会弹该提示。
- 引擎与 dsh-home 模板需自行准备；官方 dsh 版本兼容 0.3.0 系列。
- 本仓库用于分享客户端实现，不含任何账号、令牌或用户数据。
- 仓库地址：<https://github.com/CQY118851/dsh-mobile>。

## 更新记录（2026-12-27）

- 终端工具链落地：APK 内置 Termux bash 5.2 / git 2.98 / less，`files/bin` 符号链接 + `GIT_*` 环境；环境面板不再报 `git not found`，Agent 的 bash 工具恢复可用。
- 引擎补丁固化到 `engine-patches/`：会话尚未创建时的图片上传自动建会话、attachment 硬链接失败回退复制 + 目录 fsync 容错、flock 纯 JS、会话 JSONL 链接失败回退 rename。
- 修正 README 与仓库实际结构不一致之处（Kotlin 文件名、目录布局、原生库清单）。
- 新增自改造端口 `self-bridge`（38473）与客户端 `self.mjs`：MCP/HTTP 提供 self_info/exec/read/write/list/restart-engine；已在 profile 加 `mcp-self` 行（引擎重启后随引擎启动），技能 `self-modify` 记录改造流程。
- 新增默认数字助理服务（VoiceInteractionService/VoiceInteractionSessionService/RecognitionService）与 `ACTION_ASSIST` 入口，可将 DSH Mobile 设为系统的数字助理；修复 git 编译期 `SHELL_PATH`（Termux 的 `/data/data/com.termux/files/usr/bin/sh` 在 App 里不可执行）→ 原位改写为更短的 `/data/user/0/dev.dsh.mobile/files/sh`（`files/bin/sh`→libbash.so），credential helper 可用；dshhome 模板同步纳入 self-bridge/技能/最新 AGENTS/profile。
- 适配 Android 17：targetSdk 37；manifest 改为 release（`debuggable=false`）以消除系统的「可调试应用/16 KB 对齐」兼容性提示；`files/sh` 链接由 MainActivity/EngineService 持久创建；构建前清理 `libs/*.pre-shellpatch` 等备份文件，避免打进 APK。
- 默认权限：MainActivity/EngineService 为引擎设置 `DSH_PERMISSION_MODE=danger-full-access`，profile 的 `permission` 默认 `defaultPreset: danger-full-access`（用户授权 Shizuku/设备桥/后台屏/Termux/工作区权限修改自动执行，不弹审批框）；EngineService 增加 20s 看门狗，Activity 不在或日志陈旧时自动拉起引擎；后台屏默认操作写入 AGENTS/persona。
- 默认数字助理（2026-12-27 已切换）：MagicVoice（YOYO）会强制把 `secure voice_interaction_service` 改回自己，因此用 `pm disable-user --user 0 com.hihonor.magicvoice` 停用 YOYO（可 `pm enable` 恢复）后，将 `voice_interaction_service`/`assistant` 指向 DSH 的 `DshVoiceInteractionService`；ASSISTANT role holder 为 `dev.dsh.mobile`，系统绑定该服务，ASSIST intent 解析到 DSH MainActivity。代价：YOYO 的 AI 通话摘要/自动接听等功能失效，长按 Home 等硬编码入口可能无效；电源键/AI 键入口待实测。
- 接管页：runner 的 `vscreen-meta.txt` 只在创建显示时写一次，`VscreenMirrorActivity` 不再按 mtime 判旧，而用 `vscreen-live.jpg` 新鲜度判断后台屏是否运行，避免运行 12s 后误报“未运行”。
- 后台屏直播小窗 + `VscreenMirrorActivity` 接管页；`DshImeService` 无键盘输入法；EngineService 看门狗 + `stopWithTask=false`；profile `permission` 默认 `danger-full-access` 与 `DSH_PERMISSION_MODE` 环境双保险。

## 更新记录（2026-12-25 晚）

- Kotlin 重写：`Ui.kt` 设计系统、`SettingsActivity.kt`、`SettingPageActivity.kt`、`EngineService.kt`、`BootReceiver.kt`、`DshAccessibilityService.kt`（剩余 Java：MainActivity / DeviceBridge / VirtualScreenRunner）。
- 启动优化：EngineService 系统重建（sticky）时自动预热引擎；Node 编译缓存；启动壳仿官方欢迎页并等到官方 UI 真正渲染完成才切换；端口探测超时缩短。
- 横屏/平板：原生页面内容最大 720dp 居中；宽度 ≥768dp 时自动打开官方左侧栏；外部链接改为 App 内置网页（顶部返回/标题/关闭）；3 个工具按钮在宽屏使用 DOM 实测坐标。
- 会话模式：内置 4 个 + 自定义（保存在 files/session-modes.json，可从旧 DSH-Android 迁入）；选择后把提示词写入系统提示词 personaPrefix（<!--DSH_MODE--> 块）并重启引擎生效（dsh 只在启动时读取该配置）；重复选择当前模式不再重启。
- 登录：登录页改用电脑版网页登录页（sign_in?variant=harness，自带微信二维码）；登录弹窗提供「微信扫码」（截屏相册扫码）、「拉起微信登录」（weixin://dl/businessWebview）与「关闭」。
- 官方设置面板/插件页等弹层支持系统返回键逐级关闭；扩展页的 DSH 插件商店改为内置网页打开。
- 原生设置页与子页统一 `Ui.kt` 风格；官方设置（账号/模型/用量/插件）合并到一页。
