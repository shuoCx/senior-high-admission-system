# 个人工作说明（D｜前端开发）

| 项 | 内容 |
|---|---|
| 姓名 / 账号 | 林培鑫 / @linpeixin1314 |
| 角色 | D｜前端：四大界面、投档执行页、滑档对照 diff、ECharts 图表 |
| 负责范围 | Vue3+Vite+Element Plus 前端工程与路由布局；数据管理/投档执行/查询统计/对照实验四页；Mock 数据层与单一 Mock 开关；统计五字段、考生查询、分数分布图；按 E 的界面口径对齐并交付截图 |
| 分支与 PR | `feature/frontend-d` PR #35；`feature/run-28` PR #37；`feature/w16-query-stats-d` PR #66；`feature/w17-e-acceptance-d` PR #75；`fix/w17-screenshot-label-d` PR #78； `fix/w17-real-mode-ui-d` PR #81 |
| 主要提交 |
58348e0 docs(web): 将 W17 mock 截图标注为界面示意，非 SC 验收证据 (#64) (#78)
e7fa3f7 feat(web): 查询统计三页与分数分布图 (#56) (#66)
300cb8f feat(web): 投档执行页联调 (#28) (#37)
410e802 feat(web): 四页路由框架 (#17) 与 四大界面 mock 数据渲染 (#18) (#35)

## 一、职责与边界

前端按 A 冻结的 REST 契约实现四页：数据管理、投档执行、查询统计、对照实验。请求统一经 `frontend/src/api/request.js`（`baseURL=/api`）；Mock 阶段使用 `mock-mock-interceptor.js` 单一开关文件，真实联调通过 `VITE_USE_MOCK=false` 关闭。前端不推算业务口径：落选原因、最低分/末位考生、无人录取「无」均按后端返回展示；发现字段缺口反馈 A/G，不用假数据冒充真实接口。

## 二、我完成的工作

### 2.1 前端工程与路由布局
- 初始化 Vue3 + Vite + Element Plus 工程（`frontend/package.json`、`vite.config.js`、`src/main.js`）。
- 新增 `src/Layout.vue`，实现持久侧边栏与可收起展开；`src/router/index.js` 配置 `/data`、`/dispatch`、`/query`、`/experiment` 四页路由。
- Issue #17 / PR #35。

### 2.2 投档执行页与 Mock 机制
- `src/views/DispatchView.vue`：G1/Δ/L/dataVersion 输入、发起投档、轮询运行状态、展示已录取人数/日志条数/当前批次/当前轮次/进度百分比、计划余额表与结转流水表。
- `src/api/request.js`：业务码 1001~1008 统一映射 ElMessage，不使用原生 alert。
- `src/api/mock-mock-interceptor.js`：自定义 Axios adapter 实现集中 Mock；`VITE_USE_MOCK=false` 一键切真实接口。
- 按真实 DTO 对齐：`/runs/{id}/plans` 展示学校/批次/类别/二批初中/转入/转出/完成率；`/runs/{id}/transfers` 展示来源/去向高中与批次并展开 `details`；状态按 Integer 1/2/3 映射；后端 `RunDetailDTO` 已提供真实进度字段，页面展示真实值。
- Issue #28 / PR #37；E 口径对齐 PR #75。

### 2.3 查询统计三页与分数分布
- `StatsFive.vue`：先 `GET /runs/{runId}/plans` 取计划，再逐个 `GET /runs/{runId}/stats/plans/{planId}`，展示 `minScore / minScoreTieRank / lastAdmittedChoiceOrder / lastAdmittedScore / lastAdmittedTieRank`，无人录取显示「无」。
- `CandidateQuery.vue`：`GET /runs/{runId}/students/{studentId}` 展示考生去向与逐轮 `trace`；`unadmittedReason=null` 显示「无」，trace 为空显示「暂无逐轮投档日志」，不自行推算。
- `ScoreDist.vue`：ECharts 50 分档柱状图，数据来自 `/runs/{runId}/stats/score-distribution` 的 `range/count`；当前后端无 batch 参数，页面仅展示总体分布，不造批次数据。
- Issue #56 / PR #66、#75。

### 2.4 界面口径对齐与截图交付
- 按 E 的 W17 界面口径完成 P0/P1 前端修改；mock 截图统一标注“界面示意（mock），非 SC 验收证据”（PR #78）。
- 本地启动 Docker MySQL(13306) + 后端 8080，设 `VITE_USE_MOCK=false` 完成真实接口联调并补充真实接口截图。

## 三、测试与验证记录（本人执行）

| 验证项 | 方式 | 结果 |
|---|---|---|
| 四页路由与布局 | `npm run dev` 点击侧边栏 | 四页可导航，侧边栏可折叠 |
| 投档执行 mock | 发起投档 + 模拟错误 1003 | 进度/余额/结转正常，1003 走 ElMessage |
| 查询统计三页 | mock 999/996/998/997 | 五字段、trace、ECharts 正常 |
| 真实联调 | Docker MySQL 13306 + 后端 8080 + `VITE_USE_MOCK=false` | `POST /api/runs` 返回真实 runId；投档执行、统计五字段、考生查询、分数分布均以真实接口展示 |
| 考生低控制线 | 真实接口查询低于 L 考生 | 落选原因显示「低于控制线」，trace 空态显示「暂无逐轮投档日志」 |

> 测试均本机实际执行；未伪造测试输出或协作记录。默认 `03-sample-data.sql` 不是 E 封版 SC-05/06/10/11 场景，SC 最终数值验收待 G 的 #65/场景导入环境。

## 四、AI 使用环节说明

- **使用方式**：使用 AI 辅助生成初版组件代码、Mock 拦截器方案、ECharts 修复建议与文档草稿。
- **人工把关**：接口路径、DTO 字段、业务口径均对照 `api-contract.md`、后端 DTO 与 E 验收清单确认；AI 代码均本地运行验收后提交。
- **未使用 AI 生成**：虚构测试结果、协作记录或 Git 提交；截图均来自真实运行页面。
- **边界**：不改后端算法/落库，不推算落选原因，不伪造 SC 封版数据；缺口反馈 A/G/E。

## 五、未完成事项与后续计划

| 事项 | 现状 | 计划 |
|---|---|---|
| SC-05/06/10/11 封版数值验收 | 默认小数据集非 E 封版场景 | 等 G 的 #65/场景导入环境后重截最终验收图 |
| `/score-distribution` 按批次筛选 | 后端无 batch 参数 | 后端补参数后再做，当前不造数据 |
| 对照实验页真实接口 | **已完成（2026-12-22）**：改接运行结果快照对照（`/api/demo/run-snapshots`、`/api/demo/compare-snapshots`），mock 标注已移除 | — |
| 数据管理页真实 CRUD/导入 | **已完成（2026-12-22）**：6 类实体分页/概览/CRUD + Excel 导入 + 一键导入演示数据，mock 标注已移除 | — |
| 导出界面入口 | 后端导出可用，前端暂无按钮 | 视演示需要补导出入口 |

## 六、收获与反思

- 真实联调让我认识到不能只看契约示例，必须以实际 DTO 字段为准。
- 单一 Mock 开关对并行开发很关键；真实模式下默认 runId、测试提示等 mock 遗留必须清理。
- 踩坑：ECharts 隐藏 tab 初始化宽度为 0、`v-if` 销毁 DOM 导致图表空白，使用 `lazy` + `v-show` + `ResizeObserver` 解决；Mock 必须替换 adapter 才能真正阻断网络请求。
- 不足：真实模式下的默认值和演示文案清理偏晚；SC 场景数据环境依赖需更早沟通。
