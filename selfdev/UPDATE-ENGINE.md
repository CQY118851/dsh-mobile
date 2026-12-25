# 自己更新引擎（给智能体，DSH Mobile）

> 只替换 `files/engine`。**不删除** `files/dsh-home` 的会话/记忆/技能/MCP/配置，也不改其他目录。
> 每一步失败就停下来记录日志（`selfdev/auto-update-log.md`），旧引擎不会被破坏（脚本先构建验证，再备份替换）。

## 1. 检查官网更新
用内置 node 运行：
```
/data/user/0/dev.dsh.mobile/files/bin/node /data/user/0/dev.dsh.mobile/files/dsh-home/selfdev/check-official.mjs
```
看 JSON：`current`（当前引擎版本）、`recommended`（npm dist-tags 中最新非 alpha/beta）、`updateAvailable`、`appRelease.latestTag`、`upstream`。

- `updateAvailable=false`：往 `selfdev/auto-update-log.md` 追加一行 `- <时间> [无更新 <current>]`，结束。
- 只有 `appRelease.latestTag` 变新：App 客户端更新需要重建 APK（见 `REBUILD-APP.md`），不要尝试旧软件的更新方式；若无法重建就记录提醒用户。

## 2. 构建并验证（不安装）
```
/data/user/0/dev.dsh.mobile/files/bin/node /data/user/0/dev.dsh.mobile/files/dsh-home/selfdev/rebuild-engine.mjs --version <recommended>
```
- 退出码 0：验证通过（dump-config + sharp），继续。
- 退出码 1：构建/验证失败（旧引擎未动），把 stderr 末尾写进日志并结束。
- 退出码 2：**适配版本不匹配**（官方新版本改了被适配的包）。此时不要安装；需要重做适配：
  对每个 `ADAPTATION_VERSION_MISMATCH <pkg>`，对比新官方文件（`selfdev/stage-<ver>/node_modules/<pkg>/`）与 `selfdev/adapted/files/<pkg>/...` 的适配改动并重放到新文件上，更新 `selfdev/adapted/manifest.json` 的 `packages[pkg]` 版本，再重试；不确定就停下记录。

## 3. 安装并重启
```
/data/user/0/dev.dsh.mobile/files/bin/node /data/user/0/dev.dsh.mobile/files/dsh-home/selfdev/rebuild-engine.mjs --version <recommended> --install
```
成功后调用 device MCP 工具 `engine_restart`（或 `POST http://127.0.0.1:38472/engine/restart` 带 `x-dsh-token: <files/device-bridge.token>`），
引擎会用新的 `files/engine` 重启，WebView 自动加载新的引擎 URL。

## 4. 记录
往 `selfdev/auto-update-log.md` 追加：`- <时间> [已更新 <旧> → <新>，备份 selfdev/backups/...]`。

## 回滚
`selfdev/backups/<时间戳>-engine-<旧版本>/engine-<旧版本>` 是替换前的 `files/engine` 完整备份：
把当前 `files/engine` 移到别处，把备份目录移回 `files/engine`，再 `engine_restart`。
