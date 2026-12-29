# DSH Mobile 引擎补丁

这些文件是 DSH Mobile 在官方 `@deepseek-ai/dsh` **0.4.0-rc.1** 之上做的最小 Android 兼容补丁，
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
| `node_modules/@deepseek-ai/dsh-client-ui-chat/lib/client.js` | 思考行折叠时也挂载 reasoning body（带 `prewarm:!expanded` 并 `display:none`），官方翻译插件因此可以提前翻译尚未展开的思考。 |
| `node_modules/@deepseek-ai/dsh-experimental-client-ui-cot-translation/lib/client.js` | 接收 `prewarm` 标记：仍运行翻译 hooks 与持久化请求，但 `prewarm` 时返回 null，不渲染隐藏的 Markdown，降低折叠预翻译开销。 |

## 说明

- 这些补丁只影响运行在 Android 沙箱里的引擎，不改变模型行为。
- 后台屏会话归属依赖本补丁；升级引擎或重装引擎后请重新执行本脚本，否则多开后屏幕可能回退绑定到当前可见对话。
- 2026-12-29 新增“折叠时预翻译思考”客户端补丁（`dsh-client-ui-chat` + `dsh-experimental-client-ui-cot-translation`），已验证在思考未展开时产生 `plugin:translator/request|result` 记录。客户端源码在 `src/`，运行时加载的是这里的 `lib/*.js`；升级到新引擎版本后需要重新核对客户端 bundle 再移植。
- 官方升级引擎版本后，升级到新版本时已按 0.4.0-rc.1 重新核对/移植（2026-12-29）。
- 补丁文件是完整的 `lib/*.js`，仓库里保存的是文件而不是 diff，便于直接替换。
