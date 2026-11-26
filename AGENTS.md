# AGENTS.md（入口指针）

本项目的工程规则不在本文件中，位于 `.workbuddy/rules/` 目录，且为本项目**全局强制约束**：

1. `.workbuddy/rules/constitution.md` — 项目开发宪法（最高优先级，不可协商）
2. `.workbuddy/rules/AGENTS.md` — Agent 执行协议 / SOP

处理本项目任何任务前，必须先读取上述两份文件并遵守。

优先级链：`constitution.md` > `AGENTS.md` > `spec.md` > `plan.md` > `tasks.md` > 既有代码。
执行链路：`spec.md → plan.md → tasks.md → code → verify`。
