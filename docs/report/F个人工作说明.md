# 个人工作说明（F｜测试② · 自动化与对照）

| 项 | 内容 |
|---|---|
| 姓名 / 账号 | 刘锴文 / @lkw5858 |
| 角色 | F｜测试② · 自动化与对照（贡献占比 11%） |
| 负责范围 | `InMemoryStateWriter` 测试替身；五条系统不变量断言；12 场景自动对照流水线；异常输入拒绝测试；预期/实际对照报告 |
| 分支与 PR | `feature/test-inmemory-f`、`feature/compare-pipeline-f`、`feature/w17-qa-final-f`、`fix/qa-facts-w17`、`fix/qa-pretest-v11-f`；PR #36、#45、#51、#74、#83（本说明与 `pre-test-v1.1` 同步的 PR 为 `fix/qa-pretest-v11-f`） |
| 关键提交 | `eb1553d`（#36 测试基建）、`ecf76db`（#45 12 场景接入）、`b53bb67`（#51 自动对照流水线）、`fff6b5d`（#55 ApiRejectTest）、`53c60c3`（#62 对照报告）、`cc177b1`（#83 过时事实更新） |
| 验证环境 | JDK 21 + Maven 3.9.16；本机无 MySQL / Node（所以我的测试全部不依赖数据库与 Spring 容器） |

---

## 一、职责与边界

我的交付围绕「**让测试不用等数据库、让对答案不用靠人眼**」展开：

1. **测试基建**：按契约 §1 实现 `InMemoryStateWriter`（StateWriter 的纯内存替身）与 `ScenarioCatalog`，让 B 的纯内存引擎可以毫秒级跑完场景；定义 `EngineUnderTest` 适配接口，使测试用例不绑定引擎签名。
2. **不变量断言**：把 R-L01~L05 落成可复用的 `SystemInvariants`（正向全流程 + 反向注入违规自证会报错）。
3. **自动化对照**：`SceneComparator`（三列 diff）、`SceneCsvWriter`（实际输出与 E 预期同格式 CSV）、`ScenarioCompareCli` 与 `scripts/run-compare.*` 一键流水线。
4. **异常输入测试**：`ApiRejectTest`（独立 MockMvc：真实 Controller + Bean Validation + GlobalExceptionHandler），覆盖 1002/1003/1004/1005 + 400 参数校验 + `POST /api/runs` 拒绝建 run。
5. **终版对照报告**：`docs/qa/预期实际对照报告-终版.md`（12 场景、五个不变量、bug 复盘、滑档实验整合、覆盖率自评）。

**边界**：不写生产代码（引擎 / 落库 / 接口 / 前端）；不改 E 的人工预期值——预期只由 E 封版（`pre-test-v1.1`，`ed1f2fe`；原 `pre-test-v1` 保留）。我的代码全部在 `backend/src/test` 与 `scripts/`、`docs/test`、`docs/qa` 内。

---

## 二、实际交付

### 2.1 测试基建（阶段 0，#36 → PR #36，`eb1553d`、`6fe6524`、`cdd6b80`、`5a7b37c`）

- `backend/src/test/java/com/gzhu/admission/testsupport/`（共 19 个类，测试代码全组 63%）：`InMemoryStateWriter`、`ScenarioCatalog`、`EngineUnderTest`、`SystemInvariants`、`TestRun`、`FakeEngine`、`EPretestLoader`、`SlipCaseLoader`、`SceneComparator`、`SceneCsvWriter`、`ScenarioCompareCli` 等；
- `SystemInvariantsTest` 10 项（正向全流程 + 反向抓错：重复录取、超额、低于 L、一批无资格、跨初中挤占、守恒破坏、汇总不一致，证明每条不变量都能真的报错）；
- `InMemoryStateWriterTest` 9 项（S1~S6 契约：余额/录取/日志三写、skip 只写日志、结转幂等、finish 汇总复核 + 只读封版）；
- 文档：`docs/test/README.md`、`docs/test/scenario-design.md`（12 场景 → 断言清单）。

### 2.2 12 场景自动对照与 H 数据交叉校验（#45 → PR #45，`ecf76db`）

- `Scenario12BaselineTest`（14 项）：读 E 的输入 JSON 与预期 CSV，逐场景比对**逐轮日志**（批次/梯度/志愿轮次/目标高中/计划/动作/当时余额/原因）+ 计划余额 + 结转条数金额，先过五条系统不变量；
- `SlipCaseCrossValidationTest`（9 项）：H 的滑档案例三方交叉校验（H 推演 → F 不变量查预期自洽 → 引擎复算一致），覆盖 baseline / A1 / B1 / B2 四个运行；
- 发现并解决两处建模问题：二批「高中×初中」二维名额行被压平（见「三、问题与解决」）。

### 2.3 自动对照流水线与一键脚本（W15 #40 → PR #51，`b53bb67`）

- `SceneComparator`：固定三列 `考生号 | 预期去向 | 实际去向`，不一致行标红 + ❌，文末汇总不一致数；
- `SceneCsvWriter`：把引擎实际输出写成与 E 的预期同格式 CSV（16 列，投档/计划结算/结转/汇总四类行）；
- `ScenarioCompareCli`：`--engine auto`（反射找 B 的 `RealEngineAdapter`，找不到则降级报告标「引擎未接入」、退出码 2）/ `--engine reference`（用 `FakeEngine` 自检流水线）；真实退出码 0/1/2 由 `exit-code.txt` 还原（`mvn exec:java` 会吞掉 `System.exit` 码）；
- 一键脚本：`scripts/run-compare.ps1`（UTF-8 BOM，兼容 PowerShell 5.1）/`.bat`/`.sh`；`SceneComparatorTest` 7 项；
- 实测：`run-compare -Engine auto` → **real 引擎，12 场景 0 处不一致，退出码 0**。

### 2.4 异常输入拒绝测试（W16/W17 #55 → PR #74、#83，`fff6b5d`、`cc177b1`）

- `ApiRejectTest` **16 项**（`backend/.../controller/ApiRejectTest.java`）：
  - 1003 重复志愿 ×4（同批同校 / 更新撞键 / 志愿序号越界 / 序号 0）；
  - 1002 非法分数 ×2（790 超上限 / 负分）；1005 重复同分序号 ×1；
  - 400 参数校验 ×3（批次越界 / 目标高中空白 / 非 JSON）；
  - `POST /api/runs` 参数拒绝 ×3（g1<l、delta=0、缺 l）；
  - `POST /api/runs` 运行前校验拒绝 ×3（重复同分序号 1005、同批重复报统一高中 1003、志愿指向无计划学校 1004）——装配真实 `RunController` + 真实 `RunExecutionService`（mock mapper），走完「参数校验 → 组装 RunContext → `AdmissionEngine.validate` → 业务码映射」链路，并 `verify(runMapper, never()).insert(any())` 确认拒绝不建 run（R-I06）。
- 每条断言 HTTP 状态码 + 统一响应体 `code` + `message` 非空；不依赖任何手写 INSERT 数据；
- 按 `ErrorCode` 实际口径而非 #55 任务文的举例写（见「三、问题与解决」）；仍无契约触发入口的 data_version / 1006 / 1007 如实登记为未覆盖。

### 2.5 预期/实际对照报告终版（#62 → PR #74、#83，`53c60c3`、`cc177b1`）

- `docs/qa/预期实际对照报告-终版.md`：12 场景真实引擎对照 12/12 一致、五条不变量、3 篇 bug 复盘（现象/根因/修复）、H 的滑档重跑结论整合、异常输入矩阵、覆盖率自评（本机可跑 **109 项通过** + 1 项真库集成需 MySQL）；
- 2026-12-22 按 `pre-test-v1.1` 与最新 main 事实同步数据版本与 tag 说明（分支 `fix/qa-pretest-v11-f`）。

### 2.6 实测汇总（2026-12-22，main @ `43d22f9`）

```
ApiRejectTest                 16 项  通过
Scenario12BaselineTest        14 项  通过 （真实引擎 RealEngineAdapter，pre-test-v1.1 预期）
SystemInvariantsTest          10 项  通过
SceneComparatorTest            7 项  通过
SlipCaseCrossValidationTest    9 项  通过
SlipRerunExperimentTest        2 项  通过（H 的滑档重跑驱动）
InMemoryStateWriterTest        9 项  通过
（以上为 F 侧相关测试；全仓本机可跑 109 项通过 + TransferOutDbVerifyTest 1 项需真实 MySQL）
```

---

## 三、遇到的问题与解决

1. **二批「高中×初中」二维名额行在测试基建里被压平成一行**：接入 H 的数据集后，二批录取全被判「跨初中挤占名额」或多余/缺失各 10 条。根因是 `ScenarioCatalog` 最初把二批建模成一条计划一行余额，而 DB 是 `(plan_id, junior_id)` 二维。改为「普通计划 Map + 二批名额行 Map<planId, Map<juniorId, PlanRule>>」，`SystemInvariants.findPlan` 按 `juniorId` 精确定位。修复后 H 四个运行与 E 12 场景全过。
2. **结转守恒口径三方不一致 → 最终由 A 按 R-L04 修实现（#76）**：F 最初按规则原文写 `初始+转入−转出=已录+剩余`，发现与当时落库实现（只更新去向、来源余额保持历史值）不一致后，一度把不变量迁就了实现口径（旧报告曾记录该口径）。这条口径本身就是缺陷：A 在 #76 加 `transferred_out` 列、来源侧归零，F 同步更新 `SystemInvariants`/`InMemoryStateWriter` 并把报告复盘 2 改写为如实记录。这件事提醒我：不变量应锚定规则原文，口径不一致应上报而不是迁就。
3. **PR 合入后事实继续前进，报告一度过时**：PR #74 合入后数小时内 #76/#77/#58 落地，报告与测试曾写「`POST /api/runs` 未实现」「15 万未跑通」。按组长 #60 评论逐项更新：删除 `documentedGap_*` 用例，新增 6 项 `POST /api/runs` 拒绝测试，报告 §4.2/§4.3/§5/§6 全部按实际重写并标注被替代的旧结论。
4. **测试任务文与代码实际口径不一致**：#55 任务文写的「1001=data_version 不存在、1002=考生号不存在、1005=志愿序号越界」与 `ErrorCode` 实际定义不符（1001=重复考生、1002=非法分数、1003=重复志愿、1005=重复同分序号）。按代码实际口径写测试并在报告 §4.1 列对照表；越界实际返回 1003（已覆盖）。不伪造不存在的业务码语义。
5. **无 MySQL 环境**：用 `MockMvcBuilders.standaloneSetup`（真实 Controller + Bean Validation + GlobalExceptionHandler）替代 `@SpringBootTest + @Sql`，Service 层用真实类 + mock mapper 或按契约抛 `BizException`；所有测试不依赖任何手工 INSERT 的残留数据。

---

## 四、收获与不足

- **收获**：测试基建的价值在 B 的引擎空钩那几天就已兑现——即使引擎还没写，也能先用 `FakeEngine` 验证「E 的预期 + 断言基建」自洽；真实引擎一接入，`run-compare -Engine auto` 直接给出 12 场景 0 不一致。另外「反向抓错」用例（手工注入违规状态验证不变量会报错）让我对断言本身有了信心。
- **不足**：
  - 本机没有 MySQL / Node，`mvn -B test` 在本机是 109 项通过 + 1 项 `TransferOutDbVerifyTest` 连接失败（需真库）；真库全链路与 15 万实测是 A 在集成机完成的，不是我本人自动化跑出来的；
  - 我仍无法通过 API 验证 data_version 不存在 / 资格不符 1006 / 前批已录 1007 的拒绝码——契约没有定义对应码与触发入口，只能登记为未覆盖；
  - `ApiRejectTest` 的 Service 层多用 mock mapper 驱动，与真实数据库的约束交互（如 FK / UNIQUE 抛错转业务码）只覆盖到单元级。
- **AI 使用说明**：按 A 的 `docs/report/ai-usage-statement.md`，测试断言与用例设计由本人负责、以本人实跑输出为准。本说明中的数字均来自 2026-12-22 本机实际执行的 `mvn -B test` 与 `scripts/run-compare.*` 输出（109 项通过 / 12 场景 0 不一致），未使用 AI 编造测试结果或协作记录；测试代码与报告文档在 AI 辅助下起草和修订，提交前逐项核对。

---

> 本说明对应的 PR（`fix/qa-pretest-v11-f`）同时把报告/测试文档中的 `pre-test-v1` 数据版本同步为 `pre-test-v1.1`（见 `docs/walkthrough/W17-预期数据修订记录.md`）。
