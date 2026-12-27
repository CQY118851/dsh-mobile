# 断网工作保护（轻量本地守护）

这是一个很小的本地守护进程，由 `EngineService` 在 App 启动/开机/服务重建时启动。
它**不加载本地 1B 模型、不做推理**，只用 Node 内置模块定期保存工作快照，避免突然断网、
APP 被系统回收或引擎异常时丢掉正在做的事。

- 每 60 秒做一次很轻的网络可达性检查（HTTPS HEAD）。
- 正常在线时每 5 分钟写一次滚动快照；检测到刚断网时立即写快照。
- 快照保存在 `$DSH_HOME/offline-agent/checkpoints/<时间>/`，最新摘要固定在
  `$DSH_HOME/offline-agent/latest.md`，只保留最近 20 份。
- 每次快照包含：
  - 当前最新会话文件副本（`session.v4.jsonl.zstd`，最多 8MB）；
  - `$HOME/projects/*` 等 Git 仓库的 `git status`、`git diff --binary HEAD` 与小型未跟踪文件；
  - 最近 2 小时修改的文件列表；
  - 可读的 `resume.md`（时间、网络状态、仓库状态与恢复提示）。
- 手动立即快照：`node $DSH_HOME/offline-agent/index.mjs --now`；或者
  `touch $DSH_HOME/offline-agent/trigger`，守护进程会在下一轮检查时执行并删除 trigger。
- 运行日志：`$DSH_HOME/offline-agent/offline-agent.log`；
  进程 stdout/stderr：App 外部文件目录的 `offline-agent-process.log`。

这是文件/工作内容的保险快照，不是云端模型断线后的替代对话模型；它不会改变当前对话、
不会自动提交 Git，也不会上传任何内容。
