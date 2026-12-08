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
├── FakeEngine.java            自测用引擎替身（证明测试基建能跑通，不是 B 的实现）
├── InMemoryStateWriterTest.java  替身自身的契约自测（9 项）
└── SystemInvariantsTest.java     不变量正向全流程 + 反向抓错（10 项）
docs/test/scenario-design.md      12 个必测场景 → 断言清单（与 E 对齐用）
```

设计原则：**不依赖 MySQL、不启动 Spring 容器**。引擎是纯内存算法层（只经 StateWriter 写状态），
所以用内存替身就能在毫秒级跑完一个场景，把「对答案」的成本压到最低（W14 第一次对答案要用）。

## 二、怎么跑

```bash
cd backend
# 只跑测试基建（不需要数据库）
mvn -B test -Dtest="InMemoryStateWriterTest,SystemInvariantsTest"

# 跑全部测试（后续接入 12 场景后）
mvn -B test
```

当前预期结果：

```
Tests run: 9,  Failures: 0  -- InMemoryStateWriterTest
Tests run: 10, Failures: 0  -- SystemInvariantsTest
```

## 三、五条系统不变量的口径

与规则清单 R-L01~R-L05 一一对应，**任一破坏即一票否决**（R-L08）：

| # | 不变量 | 规则 | 数据来源 | 断言方法 |
|---|---|---|---|---|
| ① | 每人最多录一次 | R-L01/R-L06 | 录取记录 | `assertNoDuplicateAdmission()` |
| ② | 不超有效名额 | R-L02/R-L07 | 余额行 | `assertNoOverQuota()` |
| ③ | 录取记录对应有效志愿且满足资格与分数 | R-L03 | 录取记录 + 场景上下文 | `assertAdmissionsValid()` |
| ④ | 名额守恒（初始+转入−已录=剩余） | R-L04 | 余额行 + 结转流水 | `assertQuotaConservation()` |
| ⑤ | 汇总与明细一致 | R-L05 | RunSummary + 明细 | `assertSummaryConsistent()` |

一次跑完用 `invariants.assertAll()`；失败消息会**按规则编号逐条列出全部违规**，不是只报第一条。

**R-L04 的口径说明（与 C 的落库实现对齐）**：结转只更新「去向计划」的 `transferred_in` 与 `remaining`，
来源计划的余额行保持历史值不动，转出量记在 `transfer_log` 流水里（R-H07 证据链）。
因此对本系统而言，逐行守恒式是 `initialQuota + transferredIn − admittedCount = remaining`，
另有一条交叉校验：余额行的 `transferredIn` 必须等于流水合计。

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

接入后，把 `SystemInvariantsTest#runMixed()` 里的 `FakeEngine` 换成适配器、再填
`Scenario12BaselineTest` 的 12 组数据即可。**测试代码一行不用改。**

## 五、与 C 的落库结果对接（跨过「内存替身」这一层）

内存替身证明的是「引擎算得对」；要证明「落库没写错」，需要把数据库里的实际状态喂给同一套断言。
C 只需提供一个导出/快照（SQL 即可，不必写 Java），F 用一个小工具类转成
`InMemoryStateWriter.BalanceRow / AdmitRecord / LogRow / TransferRecord` 的同构集合：

| 断言需要的数据 | 对应表 | 关键列 |
|---|---|---|
| 余额行 | `run_plan_balance` | plan_id, junior_id, initial_quota, transferred_in, admitted_count, remaining |
| 录取记录 | `admission_result` | student_id, plan_id, batch, choice_order, admit_seq |
| 投档日志 | `admission_log` | seq, student_id, plan_id, batch, grad_level, choice_round, action, reason, balance_after |
| 结转流水 | `transfer_log` / `transfer_detail` | from_plan_id, to_plan_id, amount, junior_id |

接口约定：C 提供 `GET /api/runs/{id}/...` 或直接给 SQL 结果文件均可；
F 侧不猜字段，以 `docs/database/database-design.md` 为准。

## 六、12 个必测场景

见 [`docs/test/scenario-design.md`](../test/scenario-design.md)（与 E 的小数据集、人工推演一一对应）。
`Scenario12BaselineTest` 是骨架：12 个场景已占位并标注规则号，**等 E 的推演封版后填数据即可启用**。

## 七、预期/实际对照报告模板

收尾交付物（责任卡 F「预期/实际对照报告」）建议结构：

```
1. 环境与版本：commit hash、runId、参数 g1/delta/L、数据版本
2. 12 场景总览：SC-01…SC-12，每个 预期结论 / 实际结论 / 是否一致
3. 五条不变量：逐条 通过/不通过 + 证据（日志 seq、余额行）
4. 差异清单：不一致项 → 归因（引擎 B / 落库 C / 接口 G / 推演 E）+ 修复 commit
5. 附：SystemInvariants.report() 输出原文
```

`SystemInvariants.report()` 已经按「逐条规则 + 通过/不通过 + 违规明细」生成文本，可直接贴进报告。
