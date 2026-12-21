# 测试数据（E · 任务 #24）

**E（测试①·人工预期）的小数据集与 12 场景输入**

| 文件 | 内容 |
|---|---|
| `ds-00.json` | 全流程基线小数据集：2 初中 / 4 高中 / 19 考生 / 每条计划 1~3 人，覆盖一至四批 |
| `ds-00.xlsx` | 同一数据的录入底稿（初中/高中/考生/招生计划/志愿/自招资格 分表），供 D 造数、G 导入对照 |
| `scenes/sc-01.json ~ sc-12.json` | 12 个必测场景的输入切片，编号与 `docs/test/scenario-design.md` 的 SC-01~SC-12 一一对应 |

## 数据格式（JSON）

与 F 的 `backend/src/test/java/.../testsupport/ScenarioCatalog.java` 同构，字段一一对应：

| JSON | ScenarioCatalog | 说明 |
|---|---|---|
| `params.L / G1 / delta` | `builder(int l)`（G₁/Δ 由引擎参数传入） | R-B01~B03 |
| `students[]` | `StudentRule(studentId, name, juniorId, score, tieRank)` | 同分序号同分内唯一（R-E06） |
| `plans[]` | `PlanRule(planId, batch, category, controlLine, schoolId, juniorId, initialQuota, parentPlanId)` | 二批名额行 = 带 `juniorId` 的计划行（R-C05/R-G03） |
| `plans[]`（`initialQuota=0` 且无 `juniorId`） | 二批父计划 | 仅用于挂靠与志愿校验，不产生余额行 |
| `choices[]` | `ChoiceRule(studentId, batch, order, schoolId)` | 志愿指向「批次 + 高中」（R-D02） |
| `qualifications[]` | `builder.qual(studentId, schoolId, examRank)` | 自招资格与考核排名直接输入（R-A07） |

## 场景清单

| 场景 | 主规则 | 一句话 |
|---|---|---|
| SC-01 | R-E02/E05 | 梯度优先于志愿序号 |
| SC-02 | R-E03/E04 | 同梯度内志愿序号小者先录 |
| SC-03 | R-F02 | 一批控制线严格大于（等于不录） |
| SC-04 | R-F01/F04 | 一批按考核排名，不走梯度 |
| SC-05 | R-G01/G02/G03 | 二批名额按「高中×初中」隔离 |
| SC-06 | R-H03/H06/H08 | 二批先汇总各初中剩余再结转，只转一次 |
| SC-07 | R-H02/H05 | 一批只转本校三批；三、四批不互转 |
| SC-08 | R-D04/R-H01 | 前批录取即锁定退出 |
| SC-09 | R-D04 | 前批落选不影响后批 |
| SC-10 | R-K01/K02/K03 | 最低录取分 ≠ 末位考生分数 |
| SC-11 | R-K04 | 无人录取显示「无」（null，不是 0） |
| SC-12 | R-B05/B06/E06 | 边界分与同分序号 |

## 使用约定

1. **不得改预期**：这 12 份输入与 `docs/expected-results/scene-*.csv` 是同一份数据的两个视图，改了输入必须重算并重新封版（原 `pre-test-v1`；R-L04 转出项修正后当前版本为 `pre-test-v1.1`）。
2. **场景彼此独立**：每个场景只含本场景需要的考生与计划，不要把它们拼成一个大目录跑一遍。
3. **学校/初中编号全局统一**：101 广州市第一中学、102 广东实验中学、103 广州市第七中学、104 广州市培英中学；J01/J02 两所初中。
4. 场景设计中发现的口径问题（6 条）见 `docs/walkthrough/E-12场景人工推演.md` 第六节；已于 2026-12-15 由组长裁决、按 E 的临时口径生效，判例归档见 `docs/faq/FAQ.md`（FAQ-01~FAQ-06）。
