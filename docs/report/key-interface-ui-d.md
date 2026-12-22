# 第 5 章 关键界面（D 补充：界面截图、字段展示与操作流程）

> 本文配合 `docs/report/key-interface-data-contract.md`（G 的数据口径底稿）使用，最终由 A 统稿合入设计报告第 5 章。

## 1. 操作流程总览

1. 数据库初始化后启动后端 8080 与前端 5173。
2. 真实联调需在 `frontend/.env.local` 设置 `VITE_USE_MOCK=false`（该文件已 gitignore）。
3. 投档执行：填写 G1/Δ/L/dataVersion → 发起投档 → 查看进度、余额表、结转流水。
4. 查询统计：统计五字段 / 考生查询 / 分数分布。

## 2. 投档执行页

- 入口：`/dispatch`
- 请求：`POST /api/runs` → 轮询 `GET /api/runs/{id}` → `GET /api/runs/{id}/plans`、`GET /api/runs/{id}/transfers`
- 字段：`RunDetailDTO` 的 `status/admittedCount/logCount/currentBatch/currentRound/progressPercent`；余额表 `PlanBalanceDTO` 含 `schoolName/batch/category/juniorName/initialQuota/transferredIn/transferredOut/admittedCount/remaining/completionRate`；结转表 `TransferDTO` 含来源/去向高中与批次，展开 `details` 显示初中明细。
- 错误码 1001~1008 由 `request.js` 统一 ElMessage；真实后端不接受 `triggerError`，模拟错误按钮仅在 mock 模式显示。

![投档执行真实接口](../screenshots/08-投档执行-真实接口-1.png)

## 3. 统计五字段页

- 入口：`/query` → 统计五字段
- 数据来源：先 `GET /runs/{runId}/plans` 取计划，再逐个 `GET /runs/{runId}/stats/plans/{planId}`。G 底稿原 `/stats/schools` 只返回学校×批次 `minScore`，不足展示完整五字段，联调已改为计划级端点。
- 字段：`planId / schoolName / batch / admittedCount / minScore / minScoreTieRank / lastAdmittedChoiceOrder / lastAdmittedScore / lastAdmittedTieRank`；无人录取五字段显示「无」。

![统计五字段真实接口](../screenshots/09-统计五字段-真实接口.png)

## 4. 考生查询页

- 入口：`/query` → 考生查询
- 数据来源：`GET /runs/{runId}/students/{studentId}`
- 展示：基本信息、是否录取、录取去向；未录取显示 `unadmittedReason`（后端 #73 对低于 L 返回「低于控制线」，null 兜底显示「无」，前端不推算）；逐轮 `trace` 展示 `batch/gradLevel/choiceRound/targetSchool/actionText/reason/balanceAfter/lastAdmittedInfo`；无日志显示「暂无逐轮投档日志」。

![考生查询真实接口](../screenshots/10-考生查询-低控制线.png)

## 5. 分数分布页

- 入口：`/query` → 分数分布
- 数据来源：`GET /runs/{runId}/stats/score-distribution`
- ECharts 柱状图：X 轴 `range`（50 分一档），Y 轴 `count`。
- 当前后端无 `batch` 参数，页面仅展示总体分布，不造批次数据。

![分数分布真实接口](../screenshots/11-分数分布-真实接口.png)

## 6. 对 G 底稿第 7 节待确认事项的结论

| # | 事项 | 联调后结论 |
|---|---|---|
| 1 | mock 开关 | 已由 `VITE_USE_MOCK !== 'false'` 控制；真实联调设 `VITE_USE_MOCK=false` |
| 2 | 数据管理页 | **已接真实接口（2026-12-22）**：6 类实体列表/分页/概览走 `GET /api/data/{entity}`，导入走 `POST /api/data/{entity}/import` 与 `POST /api/demo/suite/import`，已移除 mock 标注 |
| 3 | 投档执行页 | 已按真实 `POST /api/runs`、`RunDetailDTO`、`/plans`、`/transfers` 对齐；进度字段由后端真实返回 |
| 4 | 统计五字段页 | 已改为 `/plans` + 逐个 `/stats/plans/{planId}`，不再调用 `/stats/schools` |
| 5 | 分数分布页 | 只展示整体 50 分档，未造批次数据 |
| 6 | 对照实验页 | **已接真实接口（2026-12-22）**：改接 `GET /api/demo/run-snapshots` + `GET /api/demo/compare-snapshots`（运行结果快照对照，可跨 A/B 两版数据），已移除 mock 标注 |
| 7 | 导出界面 | 后端导出接口可用，前端暂未加按钮 |

## 7. 截图状态说明

- `docs/screenshots/01~07`：W16/W17 初期界面示意（mock），已标注“界面示意（mock），非 SC 验收证据”。
- `docs/screenshots/08~011`：本文件引用的新增截图。
- SC-05/06/10/11 封版数值验收仍待 G 的 #65/场景导入环境。
