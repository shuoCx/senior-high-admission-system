# 录取引擎骨架伪代码与设计说明

**简化广州中考公办高中录取模拟系统 · v1.0（A 起草 · B 展开）**

项目组（8 人）· 组长：陈晓烁    2026 年 12 月 1 日

---

## 一、结构决策

| # | 决策 | 依据 |
|---|---|---|
| 1 | 二至四批共用一个参数化引擎函数（第二批带初中隔离开关），不写三份重复逻辑 | 梯度/志愿/排序逻辑相同，出错面减小 2/3，修复只改一处 |
| 2 | 轮次＝梯度 g × 志愿序号 v 的组合；日志表 (batch, grad_level, choice_round) 三列即轮次坐标 | 与 E 的逐轮推演表同坐标系，对答案天然对齐 |
| 3 | 落选考生留在候选池继续后续轮次（下一志愿/下一梯度/下一批） | R-D04 前批落选者可以继续 |

> 定位：本骨架到能看出对错为止、不到能直接抄为止。规则编号（R-xxx）随行标注，是三权分立中设计预期一线；★ 号标记为展开时必须小心的边界点。

## 二、数据结构约定（B 翻译为 Java DTO，纯内存）

| 结构 | 字段 |
|---|---|
| 考生 Student | id, juniorId, score, tieRank, admitSeq |
| 计划 Plan | planId, schoolId, batch, category, controlLine |
| 名额行 Quota | planId, juniorId, quota（仅二批） |
| 资格 Qual | studentId, schoolId, examRank |
| 志愿 Choice | studentId, batch, order, schoolId |
| 余额 Bal | planId, juniorId?, init, in, admitted, remain |
| 全局态 | 已录取集合 admittedSet, 日志序号 seq, 投档序号 admitSeq |

## 三、骨架伪代码

### 3.0 主流程 RUN(runId, G1, Δ, L)

- 输入校验：重复考生/非法分数/重复志愿/无效计划/重复同分序号 → 不通过则中止，不得启动投档（R-I01~I06）
- stateWriter.initBalances(runId, 所有计划及二批名额行) —— 余额=初始（R-J01）
- admittedSet ← ∅；seq ← 0；admitSeq ← 0
- batch1_process() —— 第一批（不走梯度）
- transfer_1to3() —— 结转①
- gradient_engine(batch=2, 志愿上限=3, 隔离=true) —— 第二批
- transfer_2to3() —— 结转②
- gradient_engine(batch=3, 志愿上限=6, 隔离=false) —— 第三批
- gradient_engine(batch=4, 志愿上限=6, 隔离=false) —— 第四批
- stateWriter.finish(runId) —— 触发统计生成；返回运行结果摘要

### 3.1 第一批 batch1_process()

- 对每个自招计划 P（category=自招）：
  - 候选 = {s | s 志愿(batch=1, order=1) 指向 P.schoolId ∧ s ∈ P 资格名单 ∧ s.score > P.controlLine ∧ s ∉ admittedSet} —— ★严格大于，等号不录（R-F02，裁决 #1）
  - 候选.sort(考核排名 examRank 升序) —— R-F01/F03
  - for s in 候选：若余额>0 → admit(s, P, batch=1, choice=1)；否则 skip(原因=名额已满) —— ★第一批无梯度轮次概念，grad 固定记 0

### 3.2 梯度引擎 gradient_engine(batch, 志愿上限, 隔离)

- 池 = {s | s ∉ admittedSet ∧ s.score ≥ L} —— ★等号可参与（R-B06），与第一批不对称是有意的
- for 每个梯度 g（高→低）（R-E02）：
  - for v = 1 to 志愿上限（R-E03）：—— 轮次 (batch, g, v) 开始，日志三列坐标
    - plans = 池中考生第 v 志愿指向的计划集合
    - for P in plans：
      - 组 = {s ∈ 池 | 第 v 志愿指向 P.schoolId ∧ grad(s)==g}
      - 若隔离（batch==2）：组按 s.juniorId 分桶（R-G01/G03）；每桶用名额行 Bal(plan=P, junior=J) —— ★只能用本校名额（R-G02）
      - 处理考生组（同一计划/同一名额行共用）：
        - 组.sort(总分 desc → tieRank asc) —— ★核心排序键（R-E04）
        - for s in 组：若 s ∈ admittedSet → continue（R-L01）
          - 余额>0 → admit；否则 skip(原因=名额已满, 末位信息) —— 落选解释证据（R-K）
          - ★落选者留在池中继续后续轮次（R-D04）

### 3.3 梯度归属函数 F(score)

- 若 score ≥ G1 → 梯度 1
- k=1；while (G1 − k·Δ) ≥ L：若 score ≥ G1 − k·Δ → 梯度 k+1（★等号归较高梯度 R-B05），否则 k++
- score < L 已在池过滤排除，理论上不达此处

### 3.4 统一录取/跳过函数

- admit(s, 名额行, batch, choice)：bal.remain−−；bal.admitted++ —— ★先改内存态；admitSeq++；admittedSet.add(s)；stateWriter.admit(..., 当时余额=bal.remain) —— ★当时余额入日志；C 实现：余额、结果、日志同事务落库（R-L01/L02）
- skip(s, 轮次坐标, 原因, 末位信息)：seq++；stateWriter.skip(runId, s, 轮次坐标, 原因, 当时余额, 末位信息) —— 决策 4：解释查询唯一数据源

### 3.5 结转 transfer_1to3() / transfer_2to3()

- transfer_1to3：对每个有自招计划的高中 H：r = 一批余额；若 r>0 → stateWriter.transfer(from=一批P, to=三批统招T, amount=r)（R-H02）；T.bal.in += r；T.bal.remain += r（R-H06）
- transfer_2to3：对每个有二批计划的高中 H：r = Σ 各初中余额 —— ★先汇总（R-H03）；若 r>0 → stateWriter.transferBatch(from=二批P, to=T, amount=r, 各初中明细)；T 同上更新
- ★每来源计划只转一次（调用序保证）；DB 层 UNIQUE(run_id, from_plan_id) 兜底（R-H08）
- ★第三、四批余额不受一、二批影响；三四批余缺不互转（R-H05）

## 四、排序键表

| 比较场景 | 键（按优先级） | 规则依据 |
|---|---|---|
| 第一批候选排序 | 考核排名 asc | R-F01/F03 |
| 二至四批同轮次组内 | 总分 desc → 同分序号 asc | R-E04（核心键） |
| 梯度归属判定 | ≥G₁→1 档；G₁−Δ≤分＜G₁→2 档……等号归高档 | R-B04/B05 |
| 二至四批参与资格 | 总分 ≥ L（等号可参与） | R-B06 |
| 第一批资格 | 总分 > 计划控制线（严格大于） | R-F02（裁决 #1） |
| 轮次执行顺序 | 梯度 asc → 志愿序号 asc | R-E02/E03 |
| 投档顺序号 | admit_seq 全局递增 | §四.1 |
| 末位考生 | 该计划 max(admit_seq) 的记录 | R-K02 |
| 最低录取分 | 该计划 min(总分) | R-K01 |
| 第二批名额定位 | (高中, 考生所属初中) 二维行 | R-G03 |

## 五、状态更新时机表（StateWriter 契约）

| 时机 | 动作 | 方法 | 依据 |
|---|---|---|---|
| 运行开始 | 初始化全部 RunPlanBalance | initBalances | R-J01 |
| 每次录取 | 余额−1、已录数+1、写结果、写日志、考生入已录集合 | admit | R-L01/L02 |
| 每次跳过 | 只写日志（含当时余额+原因+末位信息） | skip | 解释查询依据 |
| 一批结束 | 剩余→三批：写结转流水、三批转入数+ | transfer | R-H02/H07 |
| 二批结束 | 按高中汇总各初中余额→三批（含明细） | transferBatch | R-H03 |
| 运行结束 | 状态置完成、触发统计生成 | finish | R-K |

## 六、评审清单（组长核对 5 处）

1. 第一批候选筛选 ">" 严格大于（R-F02，裁决 #1）——E 的推演边界场景须对应。
2. 池过滤 "score ≥ L" 等号可参与——与第一批不对称是有意的。
3. 第二批隔离发生在 "计划内按初中分桶" 、用高中×初中名额行——不是过滤层。
4. admit 先改内存再落库——保证同轮次后续考生看到新余额。
5. transfer_2to3 先汇总各初中再转——顺序反了就把某初中剩余单独转了。

## 七、待 B 展开区

1. DTO 精确字段与比较器（Comparator 实现）
2. plans 分组的性能结构（预索引：schoolId→计划）
3. 池的增量维护 vs 每轮重建（15 万考生性能取舍）
4. 末位信息缓存（录取时随手记，避免 skip 时反查）
5. 异常输入的枚举与报错信息

本骨架与规则清单 v2.0、数据库设计说明配套入库 docs/；B 的引擎 PR 由组长与 C 双人评审，评审基准即本文档第三、四节。
