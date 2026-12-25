# DSH Mobile 自扩展 / 自更新接口（给智能体）

这个软件是 **DSH Mobile**（包名 `dev.dsh.mobile`），独立内置官方 DeepSeek Harness 引擎与官方 Web UI。
软件自身目录（同 App uid 可读写，智能体可自由改）：

- `files/dsh-home/`：DSH_HOME（AGENTS.md、skills/、memory/、mcp-servers/、profiles/web/cordis.patch.yml、storages/ 等）
- `files/engine/`：引擎（官方 @deepseek-ai/dsh 0.3.0-rc.5 + 适配）
- `files/bin/node`：内置 Node 24（指向 APK native 库的可执行）
- `files/device-bridge.token`：设备桥本地 HTTP 鉴权 token（127.0.0.1:38472）

## 已有开放接口（工具）

MCP 服务器 `device-bridge`（配置在 `profiles/web/cordis.patch.yml` 的 `mcp-device` 行）提供：

- `device_info`：桥状态 + Shizuku 状态 + 最近引擎日志
- `shizuku_status` / `shizuku_request_permission`：检查/申请 Shizuku shell 权限（首次会弹 Shizuku 授权框，需用户点允许）
- `shizuku_shell`：以 shell（uid 2000）执行命令（等价旧 App 的 adb_shell / Shizuku shell）
- `termux_run`：在 Termux 环境执行命令（bash，默认 cwd 为 Termux home）
- `engine_restart`：重启引擎进程（修改 profile/插件/MCP/技能后生效；WebView 会自动加载新 URL）
- `engine_log`：读取引擎日志尾部

也可以直接用 curl/fetch 调本地接口（带 `x-dsh-token` header，token 见上文件）：
`GET http://127.0.0.1:38472/health | /shizuku | /shell?cmd=... | /termux?cmd=... | /engine/restart | /log?n=50`

## 给软件增加功能（智能体自扩展）

1. **技能**：在 `files/dsh-home/skills/<name>/SKILL.md` 写技能（热加载），与现有 `skills/` 同格式。
2. **MCP 工具**：在 `files/dsh-home/mcp-servers/<name>/index.mjs` 写一个 stdio MCP 服务器（参考 `device-bridge`、`adb-bridge`），然后在
   `files/dsh-home/profiles/web/cordis.patch.yml` 的 `- insert:` 列表加一条 `@deepseek-ai/dsh-mcp-client` 行，再调 `engine_restart`。
3. **插件**：官方 Web UI 左侧「插件」页安装/管理（官方 plugin manager 已完整保留，不裁剪 web 前端与 client-ui 插件）。
4. **profile 配置**：编辑 `files/dsh-home/profiles/web/cordis.patch.yml`（系统提示词、工具、模型路由等）后 `engine_restart`。
5. **文件/命令**：引擎自带 bash/read/write/edit 等工具，以 App uid 写 `files/dsh-home` 即可（就是上面这些目录）。

## 从官网自动更新（自己给自己更新引擎）

- 检查脚本：`files/bin/node files/dsh-home/selfdev/check-official.mjs`（返回 npm dist-tags、recommended、updateAvailable、上游源码 commit 与 App release）。
- 若 `updateAvailable=true`：按 `selfdev/UPDATE-ENGINE.md` 的流程用 `selfdev/rebuild-engine.mjs`（配套 `selfdev/adapted/` 与 `selfdev/js-packages/`）构建并替换 `files/engine`，然后 `engine_restart`。
- 若只是 App 客户端有新版 release：需要重建 APK（见 `selfdev/REBUILD-APP.md`），或用旧构建流水线产物；安装后新 App 生效。
- 详细步骤、备份与回滚写在 `selfdev/UPDATE-ENGINE.md` / `selfdev/REBUILD-APP.md`。

## 重要路径

- 包名 `dev.dsh.mobile`；用户数据目录 `/data/user/0/dev.dsh.mobile/files`
- 引擎：`files/engine`；DSH_HOME：`files/dsh-home`；HOME：`files/home`
- APK 构建产物：`/sdcard/Download/apkbuild/DSH-Mobile-<ver>.apk`（构建脚本 `selfdev/app-src/build-app.sh`，需 Termux 工具链）
