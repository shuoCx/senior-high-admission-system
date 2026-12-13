# 倒挂分析：名额分配 vs 统招最低分对比

**H（测试③）· 对应 Issue #22 第二项验收「回复倒挂端点字段确认」**
数据来源：`slip-cases` 基线运行（`expected/run-baseline.json`），参数 `G1=712 / Δ=40 / L=492`

---

## 一、什么叫倒挂

同一所高中：

- **二批（名额分配）** 的名额分到各初中，只在**本初中内部**竞争（R-G01/G02）；
- **三批（统招）** 是全市考生同场竞争。

正常情况下，名额分配的录取门槛应**低于或接近**统招（校内小池子、低分也能进名校）。如果出现

```
二批最低录取分  >  三批最低录取分
```

就是**倒挂**：名额分配反而比统招更难进。这是答辩点名检查项，也是「滑档」与「名额分配政策」两个话题的交汇点。

## 二、本数据集的实际结果

| 高中 | 二批录取数 | 二批最低分（谁） | 三批录取数 | 三批最低分（谁） | 差值（二批−三批） | 判定 |
|---|---|---|---|---|---|---|
| H101 广州市越秀区第1中学 | 5 | 660（魏丽佑） | 4 | 601（许嘉禾） | +59 | **倒挂** |
| H102 广州市荔湾区第1中学 | 5 | 644（吴佳宁） | 4 | 640（郑文博） | +4 | **倒挂** |

**两所学校都出现倒挂**，但成因完全不同，这正好是可以讲清楚的一组对照：

### 2.1 H101：倒挂 +59，由滑档直接造成

- 三批最低分是 **601（许嘉禾）**，他并不是「分数够低所以被录」，而是**在第四梯度第 1 志愿轮抢到了最后 1 个名额**（详见 `slip-cases.md` 第四、六节）；
- 630 / 628 / 626 三名同梯度考生，因为把 H101 放在第二志愿，全部「名额已满」落选；
- 于是三批的「最低录取分」被 601 这个**结构性异常值**拉低，与二批的 660 形成 59 分的倒挂。

**结论**：这个 +59 不是「名额分配太容易」，而是「统招末位被滑档拉低」。倒挂在这里是滑档的**温度计**。

### 2.2 H102：倒挂 +4，小样本噪声

- 二批最低分 644 出自 **J002 名额行**（709 / 650 / 644），J002 生源整体偏弱，校内名额行被 644 分占满；
- 三批最低分 640，只比 644 低 4 分，且两者的录取人数都是 4–5 人。
- 4 分的差值在真实规模（15 万考生、每校每初中几十个名额）下会被大量样本抹平；在本小数据集里它是**样本量不足导致的波动**，不能当作政策结论。

### 2.3 二批按初中拆解（倒挂归因的必要明细）

| 高中 | 名额行 | 分配名额 | 录取数 | 最低分 | 剩余 |
|---|---|---|---|---|---|
| H101 广州市越秀区第1中学 | J001 | 3 | 3 | 660 | 0 |
| H101 广州市越秀区第1中学 | J002 | 2 | 2 | 684 | 0 |
| H102 广州市荔湾区第1中学 | J001 | 2 | 2 | 690 | 0 |
| H102 广州市荔湾区第1中学 | J002 | 3 | 3 | 644 | 0 |

> 拆解后能看出 H101 的 660 来自 J001（703/676/660），684 来自 J002（697/684）——**同一个二批计划内，两个初中的门槛相差 24 分**，这正是「名额到校」的真实形态，也是倒挂分析必须按初中拆开看的原因。

## 三、倒挂与滑档的关系（答辩口径）

| 现象 | 本质 | 谁受影响 |
|---|---|---|
| 滑档 | 同梯度内志愿靠后的高分者被挤掉 | 考生个体：630 分落榜、601 分录取 |
| 倒挂 | 二批（名额分配）最低分高于三批（统招） | 学校层面统计：最低分被滑档拉低 |

两者是同一枚硬币：**滑档让统招末位失真，倒挂把这个失真显性化**。因此「倒挂分析」不是独立的统计玩具，它的数据会直接暴露引擎是否按 R-E02/E03 正确实现了「轮次优先」。

## 四、倒挂端点字段确认（请 A 拍板）

契约（`docs/contracts/api-contract.md` §6）里已冻结端点 `GET /api/runs/{id}/stats/inverted-compare`，但 §7 只给了 7.1~7.4 四个示例，**这个端点的字段还没定**。以下是我作为消费方（H 倒挂分析 + 答辩图表）提出的字段清单，请 A 确认后由 G 实现：

```json
GET /api/runs/{runId}/stats/inverted-compare

{
  "code": 0,
  "message": "ok",
  "data": {
    "runId": 1,
    "params": { "g1": 712, "delta": 40, "l": 492 },
    "schools": [
      {
        "schoolId": "H101",
        "schoolName": "广州市越秀区第1中学",
        "batch2": {
          "planId": 102, "minScore": 660, "minScoreTieRank": 1,
          "minScoreStudentId": 17, "minScoreStudentName": "魏丽佑",
          "initialQuota": 5, "admittedCount": 5, "remaining": 0, "controlLine": 492
        },
        "batch3": {
          "planId": 103, "minScore": 601, "minScoreTieRank": 1,
          "minScoreStudentId": 21, "minScoreStudentName": "许嘉禾",
          "initialQuota": 4, "transferredIn": 0, "admittedCount": 4, "remaining": 0
        },
        "gap": 59,
        "gapRatio": 1.098,
        "inverted": true,
        "byJunior": [
          { "juniorId": "J001", "juniorName": "广州市越秀区第1初级中学",
            "allocatedQuota": 3, "admittedCount": 3, "remaining": 0, "minScore": 660 },
          { "juniorId": "J002", "juniorName": "广州市荔湾区第1初级中学",
            "allocatedQuota": 2, "admittedCount": 2, "remaining": 0, "minScore": 684 }
        ]
      }
    ],
    "summary": {
      "schoolCount": 2, "invertedCount": 2, "normalCount": 0, "undeterminedCount": 0,
      "maxGap": { "schoolId": "H101", "schoolName": "广州市越秀区第1中学", "gap": 59 }
    }
  }
}
```

### 4.1 字段说明与口径（逐条可验收）

| 字段 | 类型 | 口径 / 取值约定 |
|---|---|---|
| `schools[]` | array | 只返回**同时有二批计划与三批计划**的高中；四批高中不参与倒挂对比 |
| `batch2.minScore` | int / null | 该校二批（名额分配）**全部初中合并**后的最低录取分；无人录取 = `null`（**不得为 0**，R-K04） |
| `batch2.byJunior[]` | array | 二批按初中拆解：`allocatedQuota / admittedCount / remaining / minScore`；这是倒挂归因的唯一依据，缺了它无法解释「哪个初中拉高了门槛」 |
| `batch3.minScore` | int / null | 该校三批（统招）最低录取分；无人录取 = `null` |
| `batch3.transferredIn` | int | 三批的转入数（R-H06）。**必须给**：转入会把名额放大、进而压低分数，解释倒挂时必须能看到它 |
| `gap` | int / null | `batch2.minScore − batch3.minScore`；任一为 `null` 时 `null` |
| `gapRatio` | decimal(4,3) / null | `batch2.minScore / batch3.minScore`，保留 3 位；给答辩图表用，避免前端自己算 |
| `inverted` | bool / null | `gap > 0` 为 `true`；`gap == 0` 为 `false`；`gap == null` 时 `null`（**不要用 false 冒充「未倒挂」**，两者语义不同） |
| `summary.invertedCount / normalCount / undeterminedCount` | int | 三个计数相加 = `schoolCount`，便于前端画汇总卡片 |
| `summary.maxGap` | object / null | 倒挂最严重的学校；无倒挂时为 `null` |
| 排序 | — | `schools[]` 按 `gap` 降序，`null` 排最后；答辩时第一屏就是最刺眼的那个 |

### 4.2 我不需要的字段（明确排除，避免 G 过度设计）

- 不需要三批按志愿序号分组的明细（滑档分析用 `GET /api/runs/{id}/students/{sid}` 的 trace 就够了）；
- 不需要二批的「计划控制线 vs 实际最低分」对比（控制线取 L，与 R-B06 重合，没有信息量）；
- 不需要跨校汇总的全市倒挂率（小数据集无统计意义，15 万规模时需要另立端点）。

### 4.3 依赖的数据

| 字段 | 依赖表 | 说明 |
|---|---|---|
| `batch2/batch3.minScore` | `admission_result` + `student.total_score` | 按 `(run_id, plan_id)` 聚合取 min，**不能取「最后一条录取」**（R-K03 明确这两者是两个字段） |
| `byJunior` | `run_plan_balance`（junior_id 非空行） | 名额行余额与录取数同源，避免与 `admission_result` 口径打架 |
| `transferredIn` | `run_plan_balance.transferred_in` | 三批专用列（R-C06） |
| `params` | `simulation_run.params_json` | 快照参数，保证历史 run 可追溯（R-J02） |

### 4.4 给 F 的断言建议

1. `sum(byJunior[].admittedCount) == batch2.admittedCount`（汇总与明细一致，R-L05）；
2. `batch2.minScore == min(byJunior[].minScore 非 null 项)`；
3. `gap == batch2.minScore − batch3.minScore`（两者非 null 时）；
4. 无倒挂的学校 `inverted == false` 且 `gap <= 0`；
5. 本数据集的两条硬断言：`H101.gap == 59`、`H102.gap == 4`（**可作为 F 的回归基线**，任何引擎改动导致这两个数字变化都要解释原因）。

---

## 五、15 万规模下的预期（写进报告用）

| 规模 | 倒挂表现 | 说明 |
|---|---|---|
| 本案例（32 考生 / 2 校） | 2/2 校倒挂，最大 +59 | 名额行只有 2–3 个名额，单点异常即可决定最低分 |
| 小数据集（12–20 考生） | 大概率倒挂 | E 的小数据集同样会命中，这也是 SC 里没单列倒挂场景的原因 |
| 15 万考生 / 大规模数据 | 倒挂应显著减少 | 名额行样本变大，最低分趋于稳定；仍会出现在「初中生源极弱 + 名额极少」的组合上 |

**答辩准备的一句话**：倒挂不是 bug，是「名额分配 + 梯度投档」两个机制的耦合结果；能定位到具体初中名额行，才算真的会做倒挂分析。
