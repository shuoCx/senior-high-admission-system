# 自动化测试套件（F · 测试②）

**简化广州中考公办高中录取模拟系统** · 本目录由 F（刘锴文）维护，对应责任卡「自动化与对照」。

---

## 一、目录与职责

```
backend/src/test/java/com/gzhu/admission/testsupport/
├── ScenarioCatalog.java        场景目录：考生/计划/名额行/志愿/资格（纯内存输入）
├── InMemoryStateWriter.java    StateWriter 内存替身（契约 §1 指定由 F 编写维护）
├── SystemInvariants.java       五条系统不变量 + 轮次顺序的可复用断言
├── EngineUnderTest.java        被测引擎契约（B 的适配点）
├── TestRun.java                一次运行的组装 + L3/L4 便捷断言
├── FakeEngine.java             参考实现的引擎替身（与 E 的核算器同结构，用于自测与对答案）
├── EPretestLoader.java         E 的 12 场景输入 + 预期 CSV 加载器
├── SlipCaseLoader.java         H 的滑档案例数据集加载器
├── InMemoryStateWriterTest.java  替身自身的契约自测（9 项）
├── SystemInvariantsTest.java     不变量正向全流程 + 反向抓错（10 项）
├── Scenario12BaselineTest.java   12 场景 × E 的预期逐条对答案（14 项）
├── SlipCaseCrossValidationTest.java  H 数据集端到端校验（9 项）
├── SceneComparator.java          逐考生对照器：固定三列 diff，不一致标红（W15 #40）
├── SceneCsvWriter.java           引擎实际结果导出为 E 同格式 CSV（W15 #40）
├── ScenarioCompareCli.java       流水线 CLI：读场景 → 跑引擎 → 逐考生 diff 报告（W15 #40）
└── SceneComparatorTest.java      流水线自测（7 项）
docs/test/scenario-design.md      12 个必测场景 → 断言清单（与 E 对齐用）
docs/dataset/ + docs/expected-results/   E 的输入与预期（当前最终版 tag pre-test-v1.1；原 pre-test-v1 保留为历史快照）
docs/test/slip-cases/              H 的滑档案例数据与预期
```

设计原则：**不依赖 MySQL、不启动 Spring 容器**。引擎是纯内存算法层（只经 StateWriter 写状态），
所以用内存替身就能在毫秒级跑完一个场景，把「对答案」的成本压到最低（W14 第一次对答案要用）。

## 二、怎么跑

```bash
cd backend
# 只跑测试基建（不需要数据库）
mvn -B test -Dtest="InMemoryStateWriterTest,SystemInvariantsTest"

# 全部测试
mvn -B test
```

当前 F 侧自有测试结果（均为绿；全仓 `mvn -B test` 另含 A/B/C/G 的测试类，共 109 项本机可跑 + 1 项真库集成）：

```
Tests run:  9, Failures: 0  InMemoryStateWriterTest          # 替身契约自测
Tests run: 10, Failures: 0  SystemInvariantsTest             # 不变量正向 + 反向抓错
Tests run: 14, Failures: 0  Scenario12BaselineTest           # 12 场景 × E 的预期（真实引擎）
Tests run:  9, Failures: 0  SlipCaseCrossValidationTest      # H 的数据集
Tests run:  7, Failures: 0  SceneComparatorTest              # W15 自动对照流水线
Tests run: 16, Failures: 0  ApiRejectTest                    # #55 异常输入拒绝（W16/W17）
Tests run:  2, Failures: 0  SlipRerunExperimentTest          # H 的滑档重跑驱动
```

### 2.1 E 的 12 场景数据从哪来

`Scenario12BaselineTest` 直接读仓库内 `../docs/dataset`（E 的 #43 已合并）。
数据版本关系：**`pre-test-v1.1`（`ed1f2fe`）为当前最终版**（#76 按 R-L04 补「转出」项后 E 复核重算并补打，依据规则而非引擎输出）；
原 `pre-test-v1`（`879e535`）保留为最初人工推演的历史快照、不移动。如需用某一版快照复现，例如：

```bash
# 在仓库根目录执行
git worktree add --detach ../.pretest-e pre-test-v1   # 历史版；最终版用 pre-test-v1.1
```

测试会自动回退到 `../../.pretest-e/docs/dataset`；也可以用环境变量显式指定：

```powershell
$env:PRETEST_DATA_DIR = "D:\...\senior-high-admission-system\.pretest-e\docs\dataset"
```

找不到数据时，`Scenario12BaselineTest` 用 JUnit assumption **跳过**（不是失败），
不会因为别人的目录没就位而误报。

## 三、五条系统不变量的口径

与规则清单 R-L01~R-L05 一一对应，**任一破坏即一票否决**（R-L08）：

| # | 不变量 | 规则 | 数据来源 | 断言方法 |
|---|---|---|---|---|
| ① | 每人最多录一次 | R-L01/R-L06 | 录取记录 | `assertNoDuplicateAdmission()` |
| ② | 不超有效名额 | R-L02/R-L07 | 余额行 | `assertNoOverQuota()` |
| ③ | 录取记录对应有效志愿且满足资格与分数 | R-L03 | 录取记录 + 场景上下文 | `assertAdmissionsValid()` |
| ④ | 名额守恒（初始+转入−转出=已录+剩余）；转入/转出分别=流水合计 | R-L04 | 余额行 + 结转流水 | `assertQuotaConservation()` |
| ⑤ | 汇总与明细一致 | R-L05 | RunSummary + 明细 | `assertSummaryConsistent()` |

一次跑完用 `invariants.assertAll()`；失败消息会**按规则编号逐条列出全部违规**，不是只报第一条。

**R-L04 的口径说明（v1.1，已修正）**：结转时**来源侧与去向侧同时更新**——
去向计划的 `transferred_in += 金额`、`remaining += 金额`；
来源计划的 `transferred_out += 金额`、`remaining -= 金额`（结转后来源余额归零）。
因此逐行守恒式是 `initialQuota + transferredIn − transferredOut − admittedCount = remaining`，
与 `docs/rules.md` R-L04「初始名额＋转入−转出＝已录取人数＋剩余人数」完全一致。
另有一条交叉校验：余额行的 `transferredIn` / `transferredOut` 必须分别等于结转流水合计。

> **历史口径（v1.0，已废弃）**：早期实现只在去向侧累加转入、来源侧余额「保持历史值不动」，
> 逐行守恒式写成 `initialQuota + transferredIn − admittedCount = remaining`，
> 缺了「转出」项，与 R-L04 规则原文不一致——这会导致一批/二批结转后来源计划仍显示原余额
> （实测一批 40 个名额全部结转，仍显示剩余 40），前端「剩余余额」列与完成率分母全部失真。
> v1.1 起 `run_plan_balance` 增加 `transferred_out` 列，数据库 CHECK 约束同步改为
> `remaining = initial_quota + transferred_in − transferred_out − admitted_count`。

## 四、B 的引擎怎么接入（10 行适配器）

引擎的类名与签名由 B 决定，F 的用例只依赖 `EngineUnderTest` 这一个接口，所以两边可以并行：

```java
// B 在引擎就绪后新增（位置随意，只要在 src/test 里）
public final class RealEngineAdapter implements EngineUnderTest {
    @Override
    public void run(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer) {
        // 1. 把 ScenarioCatalog 转成引擎入参 DTO（engine-design.md 第二节的数据结构）
        // 2. 调用引擎，引擎内部只允许调 StateWriter 的六个方法
        // 3. 结束时 writer.finish(runId, summary) 必须调用（契约 S6）
    }
}
```

接入后，把 `SystemInvariantsTest#runMixed()` 与 `Scenario12BaselineTest#engine(...)`
里的 `FakeEngine` 换成适配器即可。**测试代码一行不用改。**
自动对照流水线（见第七节）会按全限定类名
`com.gzhu.admission.testsupport.RealEngineAdapter`（无参构造、实现 `EngineUnderTest`）
自动发现它；没有这个类就进入降级模式，不会假装有引擎结果。

对照口径：E 的推演已封版为 **`pre-test-v1.1`**（原 `pre-test-v1` 保留，v1.1 是 R-L04 转出项修正后的最终版），12 场景的预期结果就是验收规格书；
若 B 的引擎与预期不一致，按规划书「以 E 的封版推演为准」，差异写入对照报告并回给 B，而不是改预期。

## 五、与 C 的落库结果对接（跨过「内存替身」这一层）

内存替身证明的是「引擎算得对」；要证明「落库没写错」，需要把数据库里的实际状态喂给同一套断言。
C 只需提供一个导出/快照（SQL 即可，不必写 Java），F 用一个小工具类转成
`InMemoryStateWriter.BalanceRow / AdmitRecord / LogRow / TransferRecord` 的同构集合：

| 断言需要的数据 | 对应表 | 关键列 |
|---|---|---|
| 余额行 | `run_plan_balance` | plan_id, junior_id, initial_quota, transferred_in, transferred_out, admitted_count, remaining |
| 录取记录 | `admission_result` | student_id, plan_id, batch, choice_order, admit_seq |
| 投档日志 | `admission_log` | seq, student_id, plan_id, batch, grad_level, choice_round, action, reason, balance_after |
| 结转流水 | `transfer_log` / `transfer_detail` | from_plan_id, to_plan_id, amount, junior_id |

接口约定：C 提供 `GET /api/runs/{id}/...` 或直接给 SQL 结果文件均可；
F 侧不猜字段，以 `docs/database/database-design.md` 为准。

## 六、12 个必测场景

见 [`docs/test/scenario-design.md`](../test/scenario-design.md)（与 E 的小数据集、人工推演一一对应）。

- 输入：`docs/dataset/scenes/sc-01.json ~ sc-12.json`
- 预期：`docs/expected-results/scene-01.csv ~ scene-12.csv`
- 执行：`Scenario12BaselineTest` 逐场景比对「逐轮日志（批次/梯度/志愿轮次/计划/动作/当时余额/原因）
  + 计划余额 + 结转条数与金额」，并先校验五条系统不变量。

当前 12 个场景全部与 E 的预期一致（`Scenario12BaselineTest#engine` 已切到 B 的 `RealEngineAdapter`；#76 v1.1 口径下复跑仍全绿）。

## 七、自动对照流水线（W15 #40）

**一键跑**（在仓库根目录）：

```powershell
# 默认 auto：有 RealEngineAdapter 就用 B 的引擎；没有则输出「引擎未接入」的降级报告（退出码 2）
scripts\run-compare.bat

# 用 F 的 FakeEngine 自检流水线本身（退出码 0；注意这不是 B 的引擎验收）
scripts\run-compare.bat -Engine reference

# 指定输出目录 / 数据集目录
scripts\run-compare.ps1 -Engine auto -OutDir D:\tmp\compare -DataDir D:\...\docs\dataset
```

Linux / macOS：`scripts/run-compare.sh [auto|reference]`。

流程（`ScenarioCompareCli`）：

1. 读 12 场景输入 `docs/dataset/scenes/sc-*.json`；
2. 调引擎（`--engine auto` 反射加载 `RealEngineAdapter`，`reference` 用 `FakeEngine`）；
3. 把引擎实际输出写成与 E 同格式的 CSV：`<out>/actual/scene-01.csv ~ scene-12.csv`
   （`SceneCsvWriter`：投档 / 计划结算 / 结转 / 汇总四类行）；
4. `SceneComparator` 按**逐考生去向**比对预期 CSV 与实际结果，
   输出 `<out>/compare-report.md`。

**报告口径**：固定三列 `考生号 | 预期去向 | 实际去向`，不一致行标红（HTML span）并带 ❌，
文末汇总不一致数；去向写作 `批X·计划P·志愿V` 或 `未录取`（缺引擎时 `引擎未接入`）。

**退出码**：`0` 全部一致；`1` 存在不一致；`2` 数据缺失或引擎未接入（阻塞，不是口径失败）。

**为什么没有 `src/test/resources/scenes/scene-*.csv` 副本**：E 的预期 CSV 已合并到
`docs/expected-results/`，直接读它就是唯一权威来源；再拷一份模板会出现两份预期、
改一处忘另一处的漂移风险。`SceneComparatorTest` 的「修改预期后应报出不一致」用例
即验证比较器只依赖这份权威 CSV。

**当前状态**：`--engine reference` 12 场景 0 处不一致（流水线自检通过）；
`--engine auto` 因 main 上还没有 `RealEngineAdapter`，进入降级模式，等 B 提供引擎后自动转为正式对照。

## 八、预期/实际对照报告模板

收尾交付物（责任卡 F「预期/实际对照报告」）建议结构：

```
1. 环境与版本：commit hash、runId、参数 g1/delta/L、数据版本
2. 12 场景总览：SC-01…SC-12，每个 预期结论 / 实际结论 / 是否一致
3. 五条不变量：逐条 通过/不通过 + 证据（日志 seq、余额行）
4. 差异清单：不一致项 → 归因（引擎 B / 落库 C / 接口 G / 推演 E）+ 修复 commit
5. 附：SystemInvariants.report() 输出原文
```

`SystemInvariants.report()` 已经按「逐条规则 + 通过/不通过 + 违规明细」生成文本，可直接贴进报告。
