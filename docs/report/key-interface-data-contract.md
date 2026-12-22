# 设计报告 · 关键界面（G 撰写部分：数据口径与接口说明）

> 本文是设计报告「关键界面」章节的 **G 底稿**，负责数据口径与接口说明；界面截图、字段展示与操作流程由 D 补充，最终由 A 统稿合入设计报告。
>
> 依据：`docs/contracts/api-contract.md` v1.0（REST 契约，已冻结）、`docs/rules.md` v2.0（R-K 统计口径、R-J 运行快照等）、`backend/src/main/java/com/gzhu/admission` 当前实现、`frontend/src/views` 现有页面。
>
> 口径说明：当前前端 `frontend/src/api/request.js` 仍开启 `setupMock(request)`，下文「后端状态」按 `origin/main` 代码事实标注，最终以 D 完成联调后的界面为准。

---

## 1. 页面与接口对应关系

| 页面（入口） | 页面职责 | 对应接口 | 后端状态 | 备注 |
|---|---|---|---|---|
| 首页 / 系统状态（`Home.vue`） | 前后端连通性检测 | `GET /api/health` | 已实现 | 返回 `{status, service, time}` |
| 数据管理（`DataView.vue`，路由 `/data`） | 六类实体分页浏览、新增/修改/删除、Excel 导入 | `GET/POST/PUT/DELETE /api/data/{entity}`；`POST /api/data/{entity}/import`；`POST /api/demo/suite/import` | 已实现 | **2026-12-22 已切真实接口**：页面直接用 `request` 调后端，6 类实体分页/概览/导入均走真实数据，mock 标注已移除 |
| 投档执行（`DispatchView.vue`，路由 `/dispatch`） | 发起投档、查看进度、计划余额刷新、结转流水 | `POST /api/runs`；`GET /api/runs/{id}`；`GET /api/runs/{id}/plans`；`GET /api/runs/{id}/transfers` | **`POST /api/runs` 未实现**；其余只读接口已实现 | 页面当前由 mock 拦截器承接；`GET /api/runs/{id}` 返回 `RunDetailDTO`，页面原型的 `progressPercent/currentBatch/currentRound` 字段需 D 按真实返回适配；余额接口后端路径为 `/plans`，页面原型调用的是 `/balances`，联调时需对齐 |
| 查询统计（`QueryView.vue`，路由 `/query`） | 统计五字段、考生查询、分数分布三个标签页 | `GET /api/runs/{runId}/stats/schools`；`GET /api/runs/{runId}/students/{studentId}`；`GET /api/runs/{runId}/stats/score-distribution` | 已实现 | 三个子页面分别对应 `StatsFive.vue`、`CandidateQuery.vue`、`ScoreDist.vue` |
| 对照实验（`ExperimentView.vue`，路由 `/experiment`） | 两次运行结果并排 diff、差异高亮 | 契约：`GET /api/runs/{idA}/compare/{idB}`；快照对照：`GET /api/demo/run-snapshots`、`GET /api/demo/compare-snapshots` | 已实现 | **2026-12-22 已切真实接口**：页面用运行结果快照对照（重置演示数据不删快照），可跨 A/B 两版数据比较；字段为 `runA`/`runB`/`changeNote`、`planDiff` 平铺字段 |
| （预留）结果导出 | 录取名单、统计报表、未录取原因导出 | `GET /api/runs/{runId}/export?type=results\|stats\|reasons` | 已实现 | 目前为后端接口，D 可在界面增加导出入口或由验收脚本直接调用 |

> 接口契约总表见 `docs/contracts/api-contract.md` 第 6 节。G 的接口实现遵循冻结契约，未单方面修改字段名或返回结构。

---

## 2. 六类实体接口与分页/过滤规则

### 2.1 实体与端点

统一路径：`GET/POST/PUT/DELETE /api/data/{entity}`，实体键与字段如下：

| entity | 中文 | 主要字段 | 列表过滤参数（除 `page/size` 外） |
|---|---|---|---|
| `schools-high` | 高中 | `schoolId, name, gradeType, recruitBatch, year` | `gradeType, recruitBatch, keyword` |
| `schools-junior` | 初中 | `schoolId, name, year` | `keyword` |
| `students` | 考生 | `studentId, name, juniorId, totalScore, tieRank` | `juniorId, minScore, maxScore, keyword` |
| `plans` | 招生计划 | `planId, year, highSchoolId, batch, category, initialQuota, controlLine, quotaAllocations[]` | `batch, category, highSchoolId, keyword` |
| `qualifications` | 自主招生资格 | `id, studentId, highSchoolId, qualified, examRank` | `highSchoolId, studentId, keyword` |
| `choices` | 志愿 | `id, year, studentId, batch, choiceOrder, targetSchoolId` | `studentId, batch, targetSchoolId, keyword` |

- 分页：`page` 默认 1，`size` 默认 20，响应 `data = {list, total}`。
- 删除：存在外键或运行引用时返回业务错误，不直接抛 500。
- 写操作统一经过 `SnapshotGuard`：存在已完成运行（`status=2`）时拒绝修改并返回业务码 **1008**（R-J02）。
- `plans` 第二批（`batch=2`）在 `quotaAllocations` 中维护「高中×初中」名额分配子表，列表/详情会回填。

### 2.2 Excel 导入

`POST /api/data/{entity}/import`（multipart，字段名 `file`，仅 `.xlsx`）：

- 校验顺序：表头 → 行级格式 → 业务规则，**一次性返回全部错误**（`errors[]`：`code / row / field / message`）。
- **存在任何错误时整文件拒绝、不写库**，`successCount=0`；全部通过后在同一事务写入对应静态表，`successCount` 为实际落库行数。
- 导入顺序需满足外键：高中 → 初中 → 考生 → 招生计划 → 资格/志愿。
- `招生计划.xlsx` 的 `quota` 子表仅配合单条第二批计划导入，随主表一并落库。
- 存在已完成运行时导入返回 **1008**。
- 响应结构：`{code, message, data:{successCount, errorCount, errors[]}}`。

---

## 3. 查询统计口径（核心界面）

### 3.1 计划级五字段（R-K01~R-K04、R-K06）

每个招生计划必须分别给出以下五个字段，**最低分与末位考生是两组独立字段，分别计算，不得混算**：

| 字段（DTO） | 口径定义 | 易错点 |
|---|---|---|
| `minScore` 最低录取分 | 该计划已录取考生 `total_score` 的最小值 | 不能用「最后一个被录取的人」代替 |
| `minScoreTieRank` 最低分同分序号 | 最低分考生的 `tie_rank` | 同分时必须由同分序号唯一确定 |
| `lastAdmittedChoiceOrder` 末位考生志愿序号 | 按该计划**实际录取顺序**（`admit_seq` 最大）最后录取的考生命中志愿的 `choice_order` | 末位考生不一定是录取最低分考生 |
| `lastAdmittedScore` 末位考生分数 | 末位考生的 `total_score` | 可能高于最低分 |
| `lastAdmittedTieRank` 末位考生同分序号 | 末位考生的 `tie_rank` | — |

**无人录取时五字段一律返回「无」，不得用 0 分代替**（当前后端 `StatsService` 直接返回字符串 `"无"`；契约示例中前端兼容 `null` 显示为「无」，联调时统一按「无」展示）。

任务书最低测试示例（必须能复现）：G₁=720、第二梯度线 680、L=600、A 校统招 2 人；甲 690 第一志愿报 A，乙 710 第二志愿报 A → 先录甲再录乙 →
**最低录取分 690（甲），末位考生为乙、710 分、志愿序号 2**。

对应端点：`GET /api/runs/{runId}/stats/plans/{planId}`，响应 `PlanStatDTO`，同时带计划余额字段 `initialQuota / transferredIn / admittedCount / remaining`。

### 3.2 统计分层（R-K05）

学校总体统计必须与分批、分类计划统计清楚区分，**不能混算**：

| 端点 | 维度 | 返回要点 |
|---|---|---|
| `GET /api/runs/{runId}/stats/schools` | 学校 × 批次 | `schoolId, schoolName, batch, planCount, initialQuota（含三批转入）, admittedCount, completionRate, minScore`；无人录取 `minScore="无"` |
| `GET /api/runs/{runId}/stats/batches` | 批次 | `batch, planCount, admittedCount, completionRate, unadmittedCount` |
| `GET /api/runs/{runId}/stats/categories` | 计划类别（1 自招 / 2 名额分配 / 3 统招） | `category, planCount, admittedCount, completionRate` |
| `GET /api/runs/{runId}/stats/summary` | 全局总览 | `planCount, planQuotaTotal（初始+转入）, admittedCount, completionRate, unadmittedCount（考生总数−已录取数）` |
| `GET /api/runs/{runId}/stats/score-distribution` | 分数分布直方图 | 已录取考生按 **50 分一档**升序，`{range:"700-749", count}` |
| `GET /api/runs/{runId}/stats/inverted-compare` | 倒挂分析 | 同校二批与三批最低分并排，`batch2MinScore / batch3MinScore / diff`；缺失一侧为「无」，`diff="无"` |

- 完成率 `completionRate`：`已录取 / 名额合计`，范围 0~1，保留 4 位小数；分母为 0 时返回 `0.0000`。
- 统计接口只读，不修改任何运行数据；运行不存在返回 `404`。
- 当前 `ScoreDist.vue` 已注明：分数分布接口只按 `runId` 返回整体分布，未支持 `batch` 参数，前端不自行造批次数据。

### 3.3 考生查询与结果查询

`GET /api/runs/{runId}/students/{studentId}` → `StudentResultDTO`：

| 字段 | 说明 |
|---|---|
| `studentId / name / juniorName / score / tieRank` | 考生基本信息 |
| `admitted` | 是否被录取 |
| `admission{schoolName, batch, choiceOrder, admitSeq}` | 录取去向；未录取时为 `null` |
| `trace[]` | 逐轮投档记录：`{batch, gradLevel, choiceRound, targetSchool, actionText(录取/跳过), reason?, balanceAfter, lastAdmittedInfo?}`，按 `seq` 升序 |
| `unadmittedReason` | 未录取原因，仅取投档日志中最后一条跳过记录的 `reason`，无则为 `null` |

其他结果查询端点：

| 端点 | 用途 |
|---|---|
| `GET /api/runs/{runId}/plans` | 各计划余额与完成率；第二批按「高中×初中」拆行并返回 `juniorId/juniorName` |
| `GET /api/runs/{runId}/plans/{planId}/admissions` | 计划录取名单（按 `admitSeq` 升序）+ 计划余额信息 |
| `GET /api/runs/{runId}/juniors/{juniorId}` | 按初中查考生录取情况与名额使用 |
| `GET /api/runs/{runId}/transfers` | 结转流水及明细（二批按初中明细） |

### 3.4 未录取原因四类（只读日志表）

- 四类原因：**低于控制线、名额已满、资格不符、前批已录取**。
- 数据来源：**只读 C 写入的 `admission_log.reason`**（及 `last_admitted_info`、`balance_after` 等审计证据），G 的解释查询不基于成绩与计划自行推算。
- 考生查询页的 `trace` 列表直接展示每轮跳过原因、当时余额与末位考生信息；未录取考生的 `unadmittedReason` 取最后一条跳过日志的 `reason`。

---

## 4. 结果导出

端点：`GET /api/runs/{runId}/export?type=results|stats|reasons`，返回 `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`（`.xlsx`），`type` 缺省为 `results`。

| type | 文件名 | 工作表与列 |
|---|---|---|
| `results` 录取名单 | `录取名单-run{id}.xlsx` | 「录取名单」：考生编号、姓名、初中、总分、同分序号、批次、类别、高中、计划编号、志愿序号、录取顺序（`admitSeq`） |
| `stats` 统计报表 | `统计报表-run{id}.xlsx` | 「总览」（计划数/计划名额合计/已录取数/未录取人数/完成率）；「计划级统计」五字段 + 余额；「分批统计」；「分类统计」；「学校分批统计」 |
| `reasons` 未录取原因 | `未录取原因-run{id}.xlsx` | 「未录取原因」：考生编号、姓名、初中、总分、原因（投档日志） |

- 导出数值与对应接口口径一致（不另算）：统计表直接复用 `StatsService` 的逻辑，原因表直接查询 `admission_log`。
- 非法 `type` 返回 `400`；运行不存在返回 `404`。

---

## 5. 通用响应与错误码

- 统一响应：`{code, message, data}`，`code=0` 成功；`4xx` 参数/资源错误；`5xx` 系统错误；业务码 `1xxx` 区分校验拒绝。
- 分页响应：`data = {total, list}`；分页参数 `page/size`（默认 1 / 20）。
- 全局异常由 `GlobalExceptionHandler` 转为统一响应体，不返回 Spring 默认错误页。

| 业务码 | 含义 | 典型场景 |
|---|---|---|
| 400 | 参数/格式错误 | 文件为空、表头缺列、类型不符、不支持的导出类型 |
| 404 | 资源不存在 | 运行、计划等不存在 |
| 500 | 系统错误 | 未预期异常 |
| 1001 | 重复考生 | 考生编号文件内或库中重复 |
| 1002 | 非法分数 | 非数值、负数、超过总分上限、非整数总分 |
| 1003 | 重复志愿 | 同考生同批次志愿序号重复，或同批重复报同一高中 |
| 1004 | 无效计划 | 高中/计划不存在、批次与高中接收批次不符 |
| 1005 | 重复同分序号 | 同分且同分序号相同 |
| 1006 | 资格不符 | 自主招生资格相关 |
| 1007 | 前批已录取 | 已被前面批次录取 |
| 1008 | 输入已锁定 | 存在已完成运行，静态数据/导入被拒绝 |

---

## 6. 运行与快照数据口径

- 运行记录 `GET /api/runs`（分页）返回 `runId, runNo, status(1 进行中/2 完成/3 失败), dataVersion, createdAt, paramsJson`；`GET /api/runs/{id}` 额外返回 `admittedCount`（录取结果计数）与 `logCount`（投档日志条数）。
- 规则参数 `G1 / Δ / L` 随 run 存档在 `params_json`，不因后续参数修改而改变历史运行（R-J01）。
- 已完成运行的输入只读：CRUD、导入等写接口经 `SnapshotGuard` 拒绝并返回 1008（R-J02）。
- 结果、余额、日志、结转全部按 `runId` 隔离，滑档对照的两次运行可并存且互不影响。

---

## 7. 前端联调现状与待确认事项（交 D / A）

| # | 事项 | 现状 | 建议 |
|---|---|---|---|
| 1 | mock 开关 | `request.js` 保留 `setupMock(request)` 代码，但 `.env.local` 已设 `VITE_USE_MOCK=false`（默认即真实接口） | 演示环境保持关闭即可；如需纯前端演示再打开 |
| 2 | 数据管理页 | **已解决（2026-12-22）**：`DataView.vue` 改用 `request` 调 `/api/data/{entity}`、`/api/data/{entity}/import`、`/api/demo/suite/import`，mock 标注已移除 | — |
| 3 | 投档执行页 | `POST /api/runs` 未实现；`/runs/{id}/balances` 后端无此路径（实际为 `/plans`）；`RunDetailDTO` 字段与页面原型字段不一致 | 待 `POST /api/runs` 落地后 D 按真实 `RunDetailDTO`/`PlanBalanceDTO` 对齐 |
| 4 | 统计五字段页 | `StatsFive.vue` 调用 `/stats/schools`，该接口仅提供学校×批次的 `minScore`，不返回完整五字段 | 若页面需展示五字段，D 应改为按计划调用 `/stats/plans/{planId}` 或由 A/D 确认展示口径 |
| 5 | 分数分布页 | 后端仅支持按 run 整体 50 分档，无 `batch` 参数 | 页面已用提示说明，不自行造批次数据 |
| 6 | 对照实验页 | **已解决（2026-12-22）**：改用运行结果快照对照 `/api/demo/run-snapshots` + `/api/demo/compare-snapshots`（可跨 A/B 两版数据） | — |
| 7 | 导出界面 | 后端导出接口已可用，前端暂无导出按钮 | D 可补导出入口，或由验收/演示脚本直接调用 |

---

## 8. 待 D 补充内容（合稿清单）

- [ ] 各关键界面截图（数据管理、投档执行、查询统计三标签页、对照实验）
- [ ] 界面操作流程（从导入/生成数据 → 发起投档 → 查询统计 → 导出/对照）
- [ ] 联调后的真实字段展示与上述第 7 节待确认事项的结论
- [ ] 与 G 部分合并为完整「关键界面」章节并交 A 统稿
