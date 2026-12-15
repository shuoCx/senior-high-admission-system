# 引擎技术方案（B 展开版 + A 修订）

**简化广州中考公办高中录取模拟系统**

B 欧阳俊 初版（#46）· A 陈晓烁 按 #9 评审意见修订（P0/P1/P2 逐条回改）

> **评审基准**：`docs/engine/engine-design.md` §三（骨架伪代码）、§四（排序键表）、§五（状态更新时机表）。
> 本文回答 §七「待 B 展开区」的 5 项，并补齐初版遗漏的第一批流程与 StateWriter 调用点 `finish`。
> 修订对照见文末 §八。

---

## 1. DTO 精确字段与比较器

### 1.1 数据结构（纯内存，与 `ScenarioCatalog` / `statewriter.cmd` 字段同名同型）

| DTO | 字段 | 说明 |
|---|---|---|
| **Student** | `long studentId`、`String juniorId`、`int score`、`int tieRank` | 考生。`studentId` 与 `ScenarioCatalog.StudentRule`、`entity.Student.studentId`（Long）一致，**不是 String** |
| **Plan** | `long planId`、`long schoolId`、`int batch`、`String category`、`Integer controlLine`、`int initialQuota`、`String juniorId`、`Long parentPlanId` | 计划。`category`（自招 / 名额分配 / 统招）用于识别第一批；`controlLine` 仅第一批非空（R-F02 严格大于）；`juniorId!=null` 表示二批名额行；`parentPlanId` 挂靠父计划（父计划 `initialQuota=0` 不建余额行） |
| **Qual** | `long studentId`、`long schoolId`、`int examRank` | 自招资格。第一批候选筛选与排序都靠它（R-F01/F03） |
| **Choice** | `long studentId`、`int batch`、`int order`、`long schoolId` | 志愿。`order` 从 1 开始，上限 1/3/6/6（R-D01） |
| **Bal** | `long planId`、`String juniorId`、`int init`、`int in`、`int admitted`、`int remain` | 余额行。**按 (planId, juniorId) 键唯一**；一/三/四批 `juniorId=null`，二批每个初中一条。守恒 `remain = init + in − admitted`（R-L04） |

**全局态**（不属于任何 DTO，挂在一次运行的上下文里）：

| 名称 | 类型 | 作用 |
|---|---|---|
| `admittedSet` | `Set<Long>` | 已录取考生集合，防重复录取（R-L01）、前批录取即退出（R-H01） |
| `admitSeq` | `long` | 投档序号，全局递增（`AdmitCmd.admitSeq`），用于末位考生判定（R-K02） |
| `logSeq` | `long` | 日志序号，可选——契约不要求调用方传 seq（C 实现按 run 分配） |

> `admittedSet` 是全局态、不放在 `Student.isAdmitted` 布尔字段里：`Student` DTO 只描述静态输入，录取状态随时变，放集合里便于 O(1) 判断且天然与 `StudentRule`（无 isAdmitted 字段）对齐。
> `schoolId` 在输入侧为 `long`（`ScenarioCatalog.PlanRule.schoolId`）；落库时映射到 `high_school.school_id VARCHAR(16)`。

### 1.2 比较器

```java
/** 二至四批同一轮次组内排序键：总分降序 → 同分序号升序（R-E04，核心键） */
static final Comparator<Student> BY_SCORE_THEN_TIE =
        Comparator.comparingInt(Student::score).reversed()
                  .thenComparingInt(Student::tieRank);

/** 第一批候选排序键：考核排名升序（R-F01/F03）；排名仅在校内唯一，故只在同校范围内比较 */
static final Comparator<Student> BY_EXAM_RANK =
        Comparator.comparingInt(s -> qualRank(s.studentId(), schoolId));
```

- 用 `Comparator.comparingInt` 而不是 `s2.score - s1.score`：避免整型减法溢出，也让「降序 + 次序」组合更直观。
- 第一批的 `examRank` 是「校内唯一」（R-F03），排序只在该校候选集合内、且只取当校的 rank，不会跨校混排。

---

## 2. 分组与索引结构

### 2.1 计划索引（键必须唯一）

`(schoolId, batch)` **不唯一**：一校可有多个批次计划（R-C03），二批还有多条同校名额行。改用下列索引：

| 索引 | 类型 | 用途 |
|---|---|---|
| `planById` | `Map<Long, Plan>` | 按 `planId` 直接取（志愿指向计划、能力查看） |
| `batchPlans` | `Map<Integer, List<Plan>>` → 过滤 `planRows` | 按批取可投档的计划行：二批只取名额行（`juniorId != null`），一/三/四批取普通计划行 |
| `quotaRowOf` (二批) | `Map<Long, Map<String, Plan>>` → `schoolId → juniorId → 名额行` | 二批按「高中×初中」定位名额行（R-G03） |

> 原版写「`planMap`（通过 schoolId + batch 找到计划）」在二批会因同校多行而冲突，已改为按 `planId` 主索引 + `(schoolId → juniorId)` 定位名额行。
> 志愿只指向 `schoolId`（决策 3），引擎按 `(batch, order, schoolId)` 找考生，再按 `(schoolId, juniorId)` 找该考生的名额行。

### 2.2 考生分组（四层键）

```java
// 层级：[梯度] -> [志愿序号] -> [学校ID] -> [初中ID] -> [考生列表]
Map<Integer, Map<Integer, Map<Long, Map<String, List<Student>>>>> groups;
```

- 前三层与骨架 §3.2 一致（`batch, grad, choice` 轮次坐标 + `schoolId`）。
- **第四层 `juniorId` 是二批必需的**：骨架 §3.2 要求 `batch==2` 时组内按 `juniorId` 分桶、用 `(plan, junior)` 名额行（R-G01/G02/G03）。一/三/四批该层固定 `""`（单桶）即可，不影响复用。
- 考生只按其**当前批次所有志愿**入组：`(batch, g(s.score), order, c.schoolId, s.juniorId)`；`g(s.score)` 由 §4.1 梯度归属算出；`s.score < L` 的考生不入组（R-B06）。

### 2.3 志愿索引

| 索引 | 类型 | 用途 |
|---|---|---|
| `choicesBySchool` | `Map<Long, List<Choice>>` → `schoolId → 志愿` | 扫校定位候选 |
| `choiceOf` | `Map<Long, Map<Integer, Long>>` → `studentId → (batch<<8 \| order) → schoolId` | 快速验「某生在某志愿是否报该校」 |

---

## 3. 池的增量维护 vs 每轮重建

**W15 阶段：每轮重建。** 每进入一个新轮次 `(batch, g, v)`，从 `students` 过滤：

```
池 = { s | s ∉ admittedSet ∧ s.score ≥ L }
```

再按 §2.2 的 `(g, v)` 取该轮次的组。

- 正确性不依赖池结构（是否增量只影响性能）；R-L01 用 `admittedSet` 判断即可，不重复录取。
- 复杂度（粗估，**不作为答辩口径**）：每轮扫 `N` 人 + 组内排序 `O(k log k)`，总 `O(轮次数 × N)`。`N=15 万`、约 30 轮时，仅「过滤」一项约 450 万次比较——但这只算了过滤，**没算每轮构建分组 Map/List 的分配与 GC、组内排序的比较次数**；实际 15 万规模下的瓶颈在 **Map/List 的每轮分配**（见下）。
- 留待 W16 的优化项：① 梯度预分桶复用（避免每轮重建分组 Map）；② `admittedSet` 惰性删除（不清空池，判断时看集合）；③ 三/四批共用同一份「分数 → 梯度」缓存；④ 15 万规模的性能结论以实测（JFR / JMH）为准，不在文档里报单点估算。

---

## 4. 梯度归属与第一批

### 4.1 梯度归属 `F(score)`（补齐）

> **实现以代码为准**：本节伪代码与 `FakeEngine.bandOf` 逐行对齐；两者如有出入，以 `FakeEngine.bandOf` 为权威，文档仅作说明，不另立口径。

```
if score < L → 不参与（R-B06，返回 -1 不入池）
if score >= G1 → 1
k = 1
while (G1 − k·Δ) >= L:
    if score >= G1 − k·Δ → return k+1      // 等号归较高梯度 R-B05
    k++
// 循环结束：k 为「最后一档」的序号（G1 − (k−1)·Δ 是最后一档的下界，且 < L 前的最后一档）
// 末档区间 = [L, G1 − (k−1)·Δ − 1]（上界为该档下界减 1）
return 最后一档（区间 [L, G1−(k−1)·Δ − 1]）
```

与 `FakeEngine.bandOf` 同一构造，保证与 E 的推演一致（实现时以 `FakeEngine.bandOf` 为准）。

### 4.2 第一批流程（初版遗漏，按骨架 §3.1 补齐）

```
for 每个第一批计划 P（batch=1）:
    候选 = ∅
    for 每条 (batch=1, order=1, schoolId=P.schoolId) 的志愿 c:
        s = student(c.studentId)
        if s ∈ admittedSet → continue
        rank = qualRank(s.studentId, P.schoolId)
        if rank == null:
            skip(s, P, batch=1, grad=0, order=1, "不在自招资格名单")      // 候选筛选阶段
        elif P.controlLine != null && s.score <= P.controlLine:
            skip(s, P, batch=1, grad=0, order=1, "未达计划控制线（须严格大于 " + P.controlLine + "）")
        else:
            候选.add(s)
    候选.sort(BY_EXAM_RANK)                                                // R-F01/F03 考核排名升序
    for s in 候选:
        if s ∈ admittedSet → continue
        if Bal(P, null).remain > 0 → admit(s, P, batch=1, grad=0, order=1)  // R-F04 grad 固定 0
        else:
            // 注意：rank 在上一个循环里定义，此处已出界，需重新取一次（O(1) 查表）
            Integer rank = qualRank(s.studentId, P.schoolId)
            skip(s, P, batch=1, grad=0, order=1, "名额已满（考核排名 " + rank + "）")
```

关键点：
- **第一批不走梯度、不做志愿轮次**，`grad` 固定记 0、`order` 恒为 1（R-F04），日志坐标占位 `(1, 0, 1)`。
- 控制线是 **严格大于**（`s.score > P.controlLine`，R-F02 裁决 #1）；二批的 `score ≥ L` 等号可参与（R-B06）——两边不对称是有意的。
- **候选筛选阶段的 skip 也要写日志**（`当时余额` 取投档前的值，OPEN-05 已裁决），供解释查询；`低于 L` 的考生不写日志（OPEN-04 已裁决）。
- `qualRank` 同时用于入队判断与「名额已满」原因里的排名展示（如 `名额已满（考核排名 3）`，与 E 的 `scene-04.csv` 一致）。

---

## 5. 末位信息缓存

- **写入时机**：每次 `admit()` 成功后，把该名额行的「末位信息」覆盖写入内存缓存：
  ```java
  lastAdmitted.put(key(planId, juniorId), new LastInfo(student.score, order, student.tieRank));
  ```
  其中 `key(planId, juniorId)`：一批 `planId|`、二批 `planId|juniorId`，与余额行同键。
- **读取时机**：`skip(原因=名额已满)` 时，按同一 `(planId, juniorId)` 取，拼成 `SkipCmd.lastAdmittedInfo`：
  ```
  "710分/志愿2/同分序31"
  ```
  （`SkipCmd` 只要求 String，格式由引擎定；`admission_log.last_admitted_info VARCHAR(128)`）。
- **格式口径（已核实，待 B 确认）**：上面这个 `"710分/志愿2/同分序31"` 取自 `SkipCmd.java` 的注释示例（C 写的契约注释），**不是 E 的封版 CSV**——核实过 `docs/expected-results/scene-*.csv` 共 16 列，**没有「末位信息」这一列**；F 的 `EPretestLoader.TraceRow` 与 `Scenario12BaselineTest` 都只比 `reason` 和 `sameReason`，**不比对 `lastAdmittedInfo`**。所以当前 12 场景对照不会因为该列格式报 diff；格式仍以 `SkipCmd` 注释为准（`VARCHAR(128)` 内）。若后续把末位信息纳入对照，以本文档写明的格式为准，并在对照前与 E 对齐。
- **为什么缓存**：skip 时若反查「该计划最大 admitSeq 的录取记录」，在 240 万条日志量级上是 O(计划数 × 日志) 全扫；录取时顺手记一份是 O(1) 读，符合骨架 §3.4「末位信息缓存」的意图。
- **注意**：`skip` 的原因不止「名额已满」——「未达计划控制线」「不在自招资格名单」这类筛选阶段的 skip **没有**末位信息（该计划此时还没录满、或还没开始投），`lastAdmittedInfo` 传 null；二批按 `(planId, juniorId)` 各自独立一份末位信息。

---

## 6. 异常输入的枚举与报错信息

`EngineException extends RuntimeException`，`enum Code` 逐一对应 R-I01~R-I05：

| 枚举 | 触发条件 | 规则 | 校验阶段 |
|---|---|---|---|
| `DUPLICATE_STUDENT` | 同一 `studentId` 出现两次 | R-I01 | 3.0 输入校验 |
| `INVALID_SCORE` | `score < 0` 或超过上限（非法分数） | R-I02 | 3.0 输入校验 |
| `DUPLICATE_CHOICE` | 同考生同批次同 `order` 重复，或同批次同 `schoolId` 重复 | R-I03 / R-D03（裁决 #3） | 3.0 输入校验 |
| `INVALID_PLAN` | 志愿指向的 `schoolId` 在该批次没有招生计划；或 `initialQuota < 0` | R-I04 | 3.0 输入校验 |
| `DUPLICATE_TIE_RANK` | 同分序号在同分内重复（`(score, tieRank)` 不唯一） | R-I05 | 3.0 输入校验 |

**校验顺序**：`RUN()` 入口先做 3.0 输入校验，抛 `EngineException` 即中止——**不得启动投档、不得调 `initBalances`**（R-I06）。校验失败的 run 由上层置失败状态。

---

## 7. StateWriter 调用点（含 `finish`）

| 时机 | 方法 | 入参要点 | 规则 |
|---|---|---|---|
| 运行开始 | `initBalances(runId, inits)` | 每个余额行一条 `PlanBalanceInit{planId, juniorId?, initialQuota}`；二批父计划 `initialQuota=0` 不建行 | R-J01 / §3.0 |
| 每次录取 | `admit(cmd)` | `AdmitCmd{runId, studentId, planId, juniorId?, batch, choiceOrder, admitSeq, gradLevel, choiceRound, balanceAfter}`；**先改内存余额再落库**（同轮次后续考生看到新余额） | R-L01/L02 / S1 |
| 每次跳过 | `skip(cmd)` | `SkipCmd{runId, studentId, planId, juniorId?, batch, gradLevel, choiceRound, reason, balanceAfter, lastAdmittedInfo?}` | 决策 4 / S2 |
| 第一批结束 | `transfer(cmd)` | `TransferCmd{runId, fromPlanId, toPlanId, amount}`，来源=一批计划、去向=本校三批统招 | R-H02/H07 |
| 第二批结束 | `transferBatch(cmd)` | `TransferBatchCmd{runId, fromPlanId, toPlanId, amount, details[{juniorId, amount}]}`，来源=二批**父计划**（OPEN-06 裁决），先按高中汇总各初中剩余再转 | R-H03/H06/H08 |
| 运行结束 | **`finish(runId, summary)`** | `RunSummary{admittedCount, unadmittedCount, planCount, finishedAt}`；**必须调用**——不调会触发只读封版断言失败（契约 S6），C 的 `finish` 里做守恒/超额/汇总复核 | S6 / R-K |

> 原版「补充说明（StateWriter 调用点）」只列了 initBalances / admit / skip / transfer / transferBatch，**漏了 `finish`**——契约 S6 明文要求运行结束调用，否则只读封版类断言直接失败。

**第一批的 grad 固定 0**：`AdmitCmd.gradLevel = 0`、`SkipCmd.gradLevel = 0`（R-F04），与 E 的 `(1,0,1)` 日志坐标对齐。

---

## 8. 对 #9 评审意见的修订对照

| 评审项 | 级别 | 修订情况 |
|---|---|---|
| 1. 代码块未闭合 | P0 | ✅ 全文重排，所有代码块闭合 |
| 2. 缺 `Bal` 结构 | P0 | ✅ §1.1 补 `Bal{planId, juniorId, init, in, admitted, remain}`，并说明键与守恒式 |
| 3. `Plan` 缺 `controlLine`/`category` | P0 | ✅ §1.1 补齐（`controlLine` 仅第一批非空、`category` 识别自招） |
| 4. 第一批整体缺失 | P1 | ✅ 新增 §4.2 第一批流程（含候选筛选、考核排名、控制线严格大于、grad=0） |
| 5. 缺 `Qual` 结构 | P1 | ✅ §1.1 补 `Qual{studentId, schoolId, examRank}` |
| 6. 二批初中隔离未进分组结构 | P1 | ✅ §2.2 四层键加 `juniorId` 维，注明二批分桶、一/三/四批空桶 |
| 7. 预索引键冲突 | P1 | ✅ §2.1 改 `planById` 主索引 + `batchPlans` + `(schoolId → juniorId)` 名额行索引 |
| 8. `Student` 缺 `admitSeq`、admittedSet 归属 | P1 | ✅ §1.1 全局态单列 `admittedSet`/`admitSeq`，`Student` 只留静态字段 |
| 9. 字段类型 `String` | P1 | ✅ 改 `long studentId/planId/schoolId`，与 `ScenarioCatalog`、`entity` 对齐 |
| 10. 异常枚举没列全 | P2 | ✅ §6 列全 R-I01~I05 五个枚举 + R-I06 校验时机 |
| 11. StateWriter 调用点漏 `finish` | P2 | ✅ §7 补 `finish(runId, summary)` |
| 12. 末位信息缺同分序号、未说键 | P2 | ✅ §5 补 `LastInfo(score, order, tieRank)`、`planId|juniorId` 键、筛选类 skip 传 null |
| 13. 池重建复杂度未估 | P2 | ✅ §3 补复杂度 O(轮次×N) 与 W16 优化项 |
| 14. 比较器写法 | P2 | ✅ §1.2 改 `Comparator.comparingInt(...).reversed().thenComparingInt(...)` |

**结论**：P0~P2 全部处理完毕，本文即可作为 `com.gzhu.admission.algorithm` 包实现的依据。

---

## 9. v3 二次修订（对修订稿自身的 4 条反馈）

| # | 反馈 | 处理 |
|---|---|---|
| 15 | §4.2 `rank` 变量出界（`for s in 候选` 循环内引用了上一个循环的局部变量） | ✅ 第二个循环内重取 `Integer rank = qualRank(s.studentId, P.schoolId)`，并注明 O(1) 查表 |
| 16 | §5 末位信息格式来源需要确认 | ✅ 已核实：`docs/expected-results/scene-*.csv` 共 16 列**无「末位信息」列**，`EPretestLoader.TraceRow` 只到 `reason`，12 场景对照**不比对**该字段；格式口径来自 `SkipCmd` 注释，已在 §5 写明来源与「若纳入对照以本文档为准」 |
| 17 | §4.1 梯度伪代码末档区间易读错 | ✅ 加注「实现以 `FakeEngine.bandOf` 为准」，并解释 k 在循环结束后的含义 |
| 18 | §3 复杂度 450 万次偏乐观（未算分组 Map/List 分配与排序） | ✅ 改为「仅过滤项粗估、**不作为答辩口径**」，并写明实际瓶颈是每轮 Map/List 分配、15 万规模以实测（JFR/JMH）为准 |
