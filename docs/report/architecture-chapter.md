# 设计报告 · 总体架构

> 本章是设计报告「总体架构」章节的 **A 底稿**，由组长统稿。
> 依据：`docs/contracts/api-contract.md` v1.0（REST 契约）、`docs/rules.md` v2.0（规则编号）、`docs/engine/engine-design.md`（引擎设计）、`docs/database/database-design.md` v1.0（13 表结构）、`backend/src/main/java/com/gzhu/admission` 当前实现。

---

## 一、总体分层

系统按「**计算与数据彻底分离**」的单向依赖分层，共四层，上层可依赖下层，下层**不得反向依赖**：

```
┌─────────────────────────────────────────────────────────────┐
│  接入层 Controller                                          │
│  RunController / StatsController / ResultController /        │
│  CompareController / ExportController / ImportController /    │
│  ChoiceController / StudentController / PlanController / ...  │
│  职责：参数绑定、HTTP 语义、统一响应体 Result<T>            │
└────────────────────────┬────────────────────────────────────┘
                         │ DTO（入参 / 出参，无 ORM 实体泄漏）
┌────────────────────────▼────────────────────────────────────┐
│  服务层 Service                                             │
│  RunExecutionService  ← 投档执行编排（本次新增，A）          │
│  RunQueryService / StatsService / ResultQueryService /       │
│  CompareService / ExportService / importer / SnapshotGuard   │
│  职责：事务边界、跨模块编排、DTO 装配                          │
└───────────┬──────────────────────────────┬──────────────────┘
            │                              │
            │ 纯内存 DTO 输入输出            │ 只读 Mapper
┌───────────▼──────────────┐   ┌───────────▼──────────────────┐
│  算法层 engine           │   │  数据层 mapper / statewriter  │
│  AdmissionEngine        │   │  StateWriter（接口，A 冻结）   │
│  BatchRoundRunner       │   │  → impl（MySQL 版，C 实现）   │
│  LadderEngine           │   │  13 表 Mapper / Entity        │
│  AdmitOrSkip            │   │  MyBatis-Plus                 │
│  ★ 不依赖数据库          │   │  ★ 唯一写库路径               │
└──────────────────────────┘   └──────────────────────────────┘
```

**关键设计**：算法层（`engine/` 包）**完全不认识数据库**——输入输出全是 DTO，任何写操作都通过 `StateWriter` 六方法接口。这带来两个直接收益：

1. **测试替身可行**：`InMemoryStateWriter`（F）在 `src/test` 中完整实现同一接口，引擎可脱离 MySQL 跑 12 场景全量回归；
2. **归因边界清晰**：算错归 B（引擎）、落库错归 C（数据层），看接口两侧即可定位，不必翻整个代码库。

---

## 二、投档执行主链路

这是本次 PR #77 落地的主链路，也是答辩演示的核心路径：

```
POST /api/runs {g1, delta, l}
  │
  ▼
RunExecutionService
  │
  ├─(1) validateParams      参数校验：g1/delta/l 合法性与边界
  │
  ├─(2) buildContext        读库组装 RunContext
  │       ├─ 读取计划、余额、志愿、资格、考生
  │       └─ 全部转 DTO，不把 Entity 传给引擎
  │
  ├─(3) engine.validate(ctx) ★ R-I06 预校验
  │       └─ 不通过 → 直接抛业务码，**不创建 run 记录**
  │
  ├─(4) createRun           创建 simulation_run，status=进行中
  │
  ├─(5) engine.execute(ctx)  真实主循环
  │       ├─ BatchRoundRunner：批次 1→4 轮转
  │       │    └─ LadderEngine：单批次单梯度内
  │       │         ├─ 排序键（引擎骨架伪代码 10 行排序键表）
  │       │         │    批次 asc → 梯度 desc → 志愿序号 asc
  │       │         │    → 总分 desc → 同分序号 asc
  │       │         └─ AdmitOrSkip → StateWriter.admit / skip
  │       ├─ 一批独立路径：按考核排名录取，不走梯度（R-F01）
  │       ├─ 二批「高中×初中」二维名额隔离（R-G01~G03）
  │       └─ 结转：transfer / transferBatch（幂等，只结转一次）
  │
  ├─(6) finish              StateWriter.finish(runId, summary)
  │       └─ ★ 内部复核 R-L04 名额守恒，不守恒即抛异常
  │
  └─(7) toDto               组装 RunDetailDTO 返回
```

### 2.1 同步执行语义（重要契约）

**`POST /api/runs` 是同步端点**：接口返回即投档已结束。因此：

| 字段 | 正常路径取值 |
|---|---|
| `status` | **恒为 2**（完成） |
| `progressPercent` | **恒为 100** |

进度字段（`currentBatch` / `currentRound` / `progressPercent`）**不是执行期实时上报**，而是投档结束后**从 `admission_log` 真实推导**的结果。三条硬约束（已写入 `docs/contracts/api-contract.md` §7.0）：

1. **只从 `admission_log` 推导** —— 依据 `MAX(batch)` 与 `MAX(batch, choice_round)`，不得由参数或内存计数器推算；
2. **完成态恒 100%** —— `status` 为完成时强制 100；
3. **失败态保留真实停点** —— 落库失败时 `markFailed` 只从「进行中」迁移，进度停在失败发生的那一批那一轮，不伪造为 100。

> **契约 S5「宁停勿错」**：`StateWriter` 抛 `StateWriteException` → 立即 `markFailed(runId)` 并中止整个 run，**不吞异常、不部分成功**。

### 2.2 轮次总数

R-D01 志愿上限：一批 1 / 二批 3 / 三批 6 / 四批 6 = **共 16 轮**。

> 注意：**进度推导不能用「梯度档数」**。一批走考核排名不走梯度（R-F01），`grad_level` 在一批恒为 0。轮次口径是「批次内的志愿序号」，不是梯度。

---

## 三、投档日志：解释能力的唯一数据源

`admission_log` 逐轮记录**当时的余额与处理动作**（`balance_after`、`last_admitted_info`）。这是任务书 §四.1 明文要求的能力，也是全局的一条硬边界：

> **投档日志表由 C 写入、G 只读；一切解释类查询一律走日志表，任何人不得自行推算。**

因此「未录取原因」这类查询是从 `admission_log` 读出来的**既有事实**，不是重新跑一遍规则算出来的。这样保证「用户看到的解释」与「系统当时做的决策」严格一致。

由此派生的性能事实（见 `docs/performance/15w-benchmark.md` §五）：15 万规模下 `admission_log` 有 **699,068 行**，未录取原因导出的相关子查询会退化为近似 O(n²)，耗时 197 秒。这是**已知限制**，根因与修法已记录在案。

---

## 四、数据模型要点

完整 13 表设计见 `docs/report/database-design-chapter.md`（C 主笔）。架构层面只强调三条决策：

| 决策 | 内容 | 架构收益 |
|---|---|---|
| 静态定义与运行态分离 | 计划余额不放 `admission_plan`，按 run 存 `run_plan_balance` | 任意历史 run 的余额与结果可追溯，**滑档对照两次运行可并存 diff**（R-J01~J04） |
| 志愿指向「批次＋高中」 | `application` 不存 `plan_id` | 第二批名额隔离在关联条件中**自动成立**（R-G03），无需额外校验 |
| 高/初中拆表 | `high_school` / `junior_school` 独立 | FK 类型安全在数据库层兜底，脏数据无法静默入库 |

---

## 五、前端结构

Vue 3 + Element Plus + Vite，按四大界面组织：

| 页面 | 路由 | 职责 |
|---|---|---|
| `Home.vue` | `/` | 前后端连通性检测（`GET /api/health`） |
| `DataView.vue` | `/data` | 六类实体分页浏览、增删改、Excel 导入 |
| `DispatchView.vue` | `/dispatch` | 发起投档、查看进度、计划余额刷新、结转流水（**演示核心页**） |
| `QueryView.vue` | `/query` | 统计五字段 / 考生查询 / 分数分布 三个标签页 |
| `ExperimentView.vue` | `/experiment` | 两次运行结果并排 diff、差异高亮 |

**单一 Mock 开关**（`frontend/src/api/request.js`）：

```js
if (import.meta.env.VITE_USE_MOCK !== 'false') {
  setupMock(request)
}
```

D 在阶段 0 依据冻结的 REST 契约用 mock 数据并行开发前端；联调时在 `.env.local` 设 `VITE_USE_MOCK=false` 即切到真实后端。**A 的 15 万实测与浏览器实测均已关闭 mock 走真实链路**（见 `docs/release/v1.0-integration-log.md`）。

---

## 六、契约冻结与协作边界

| 契约 | 分界 | 作用 |
|---|---|---|
| `StateWriter` 接口 | B 调用 / C 实现 | 引擎算错归 B、落库错归 C |
| 投档日志表 | C 写入 / G 只读 | 解释类查询走日志表，不自行推算 |
| REST 契约 | A 冻结 / D 依赖 | D 基于 mock 并行开发；改契约须全组知会 |

**技术强制**：`.github/CODEOWNERS` 按路径自动指派评审人——引擎与数据层路径（`algorithm/`、`engine/`、`sql/`、`entity/`、`mapper/`、`statewriter/`）自动指派 B/C + A 双人评审，配合分支保护的「Require review from Code Owners」形成强制，**不再依赖口头提醒**。

---

## 七、已知限制（本章相关）

见 `docs/release/v1.0-integration-log.md` §五 的 10 项汇总，其中与架构直接相关的三项：

| # | 限制 | 影响 |
|---|---|---|
| 1 | 未录取原因导出在 15 万下 197 秒（`admission_log` 缺复合索引） | 不阻塞 v1.0，已定位根因 |
| 7 | ~~对照实验页仍走 mock~~ **已解决（2026-12-22）**：`ExperimentView.vue` 改接真实接口 | 新增运行结果快照三表（`run_snapshot*`），对照页改用 `GET /api/demo/run-snapshots` + `GET /api/demo/compare-snapshots`，可跨数据版本（A 套 vs B 套）对照 |
| 10 | 贡献占比仍是规划书 W14 预估值，非实际 Git 统计 | A 按实际提交重算 |
