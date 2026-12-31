# DSH Mobile 引擎补丁

这些文件是 DSH Mobile 在官方 `@deepseek-ai/dsh` **0.4.0-rc.2** 之上做的最小 Android 兼容补丁，
以完整文件形式保存在 `node_modules/` 镜像目录里，可重复应用到任意同版本引擎树：

```sh
node engine-patches/apply-engine-patches.mjs /data/data/dev.dsh.mobile/files/engine
```

应用后重启引擎（设置 → 重启引擎，或重进 App）生效。

## 补丁清单

| 文件 | 作用 |
| --- | --- |
| `node_modules/@deepseek-ai/node-addon-system/lib/flock.js` | 纯 JS 空实现。原版通过 `libdsh_flock.so` 调 native flock，而它依赖不存在的 `libnode.so`，会让每一轮对话的会话锁 dlopen 失败；本 App 只有一个引擎进程，空实现安全。 |
| `node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/index.js` | 会话日志落盘时 `fs.link(tmp, final)` 在 App 私有目录被 SELinux 拒绝（EACCES/EPERM）时回退为同目录 `rename`，避免聊天/持久化失败。 |
| `node_modules/@deepseek-ai/dsh-api-session-controller/lib/index.js` | 欢迎页/新会话尚未真正创建时上传附件，自动为该 sessionId 建会话，解决 `session not found`。 |
| `node_modules/@deepseek-ai/dsh-attachment-local/lib/index.js` | 附件对象硬链接失败（SELinux 拒绝/不支持）时回退复制；祖先目录 `fsync` 失败时忽略，解决 `Unable to persist attachment` 与 `EACCES /data/user/0`。 |
| `node_modules/@deepseek-ai/dsh-mcp-client/lib/index.js` | 给 `serverName: adb` 的 MCP 工具调用注入 `__dshSessionId`（当前 Agent 会话 ID），让后台虚拟屏按发起对话归属；adb-bridge MCP 读取该字段，旧引擎无此字段时回退到 App 上报的 active-session。 |
| `node_modules/@deepseek-ai/dsh-client-ui-chat/lib/client.js` | 折叠的思考刚结束时，短暂（20 秒）挂载隐藏的 reasoning body 做预翻译，不再对整段历史的所有折叠行同时预翻译；仅在流式输出且已展开时正常翻译。 |
| `node_modules/@deepseek-ai/dsh-experimental-client-ui-cot-translation/lib/client.js` | 接收 `prewarm` 标记：仍运行翻译 hooks 与持久化请求，但 `prewarm` 时返回 null，不渲染隐藏的 Markdown，降低折叠预翻译开销。 |
| `node_modules/@deepseek-ai/dsh-experimental-translator/lib/index.js` | 翻译插件对**实时会话**的缓存查找/写入校验改读内存中的 Session 事件，不再每次翻译都从磁盘整段解码 20MB+ 的 `.jsonl.zstd`（长会话下会阻塞引擎主线程导致发送消息、上传文件变慢）；历史会话仍走原持久化路径。 |
| `node_modules/@deepseek-ai/dsh-session-auto-resume/lib/client.js` | 自动恢复卡片的历史报告区增加“一键清空历史报告”按钮：一次 acknowledge 全部历史 run 的报告（只删报告，不动会话）；解决多个历史报告时只能逐个关闭、弹窗看起来关不掉的问题。 |
| `node_modules/@deepseek-ai/dsh/lib/bin.js` | 启动时若调用方没有提供 packageManager，默认用随引擎安装的 `pnpm/bin/pnpm.mjs`（以 `process.execPath` 运行）。修复 App 内插件管理器/插件库（Discover）安装报 `spawn pnpm ENOENT`，原因为 App 的 PATH 中没有 `pnpm`。 |
| `node_modules/@deepseek-ai/dsh-native-command/lib/index.js` | 让“在文件夹显示/打开文件”在 Android 上可用：`canOpenNativePath` 返回 true、`nativeFileManager` 返回 `directory`，`revealNativePath`/`openNativePathWithIntent` 改为调用 DSH Mobile 前台设备桥（`127.0.0.1:38472/open-folder|open-file`），由系统文件管理器或文件打开器直接打开，不调用模型、不占用后台虚拟屏。 |
| `node_modules/@deepseek-ai/dsh-host-open-in-app/lib/index.js` | Android 上“在文件管理器中打开工作区”目录菜单可用：解析结果直接提供 `filemanager`（shell-open），实际打开动作同样经设备桥完成。 |

## 说明

- 这些补丁只影响运行在 Android 沙箱里的引擎，不改变模型行为。
- 后台屏会话归属依赖本补丁；升级引擎或重装引擎后请重新执行本脚本，否则多开后屏幕可能回退绑定到当前可见对话。
- 2026-12-29 新增“折叠时预翻译思考”客户端补丁（`dsh-client-ui-chat` + `dsh-experimental-client-ui-cot-translation`），已验证在思考未展开时产生 `plugin:translator/request|result` 记录。随后发现折叠历史行全量预翻译 + 每次翻译整段读盘会让 26MB 长会话把引擎主线程占满（发送消息、上传文件卡顿），已把预翻译限制为“正在流式的思考完成后 20 秒内”并为翻译插件增加实时会话内存读取快路径。客户端源码在 `src/`，运行时加载的是这里的 `lib/*.js`；升级到新引擎版本后需要重新核对客户端 bundle 再移植。
- 官方升级引擎版本后，升级到新版本时已按 0.4.0-rc.2 重新核对/移植（2026-12-30）。
- 补丁文件是完整的 `lib/*.js`，仓库里保存的是文件而不是 diff，便于直接替换。
- 2026-12-31 新增 `dsh/lib/bin.js` 补丁：Android 上 PATH 没有 pnpm，插件管理器（含官方插件库 Discover 的安装按钮）默认 `pnpm` 会 ENOENT；现未显式传入 packageManager 时自动改用引擎自带 `node_modules/pnpm/bin/pnpm.mjs`。补丁只有在引擎重启后生效。
