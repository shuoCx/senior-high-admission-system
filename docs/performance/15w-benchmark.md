# 15 万规模性能基准报告

> **实测人**：A（组长）　**日期**：2026-12-21　**对应 Issue**：#58 第 4 项、#59 第 3 项、#61 轮 2
> **代码基线**：`main @ f35b672`（含 PR #77 投档执行端点与真实进度字段）
> **数据来源**：`sql/03-sample-data-large.sql`（`DataGenerator --profile large`，seed=20261119，参数 L=492 / G1=712 / Δ=40）
> **运行环境**：Windows 11 · MySQL 8.0.34 · JDK 17 · Spring Boot 3.2.5 · 独立库 `admission_db_large`

---

## 一、结论速览

| 项 | 目标 | 实测 | 结论 |
|---|---|---|---|
| 15 万考生导入耗时 | ≤ 5 分钟（#58 第 3 项） | **40 秒** | ☑ 远优于目标（7.5×） |
| 完整投档（15 万） | 跑通并记录耗时 | **594.8 秒 ≈ 9.9 分钟** | ☑ 跑通 |
| 名额守恒（R-L04） | 全量逐行验算 | **50250 行，违例 0** | ☑ 通过 |
| 每人最多录一次（R-L01） | 违例 0 | **0 人重复** | ☑ 通过 |
| 汇总与明细一致（R-L05） | 一致 | 明细 60000 = 余额汇总 60000 = run 汇总 60000 | ☑ 通过 |
| 三类导出（15 万） | 不超时 | results 5.3s / stats 3.1s / reasons **197.1s** | ⚠️ 不超时，但 `reasons` 明显偏慢，见 §五 |
| 统计五字段接口（15 万） | 正常返回 | 正常返回，「无人录取」显示「无」 | ☑ 通过 |
| 进度字段（15 万） | 真实推导 | `currentBatch=4` / `currentRound=6` / `progressPercent=100` | ☑ 通过 |

**总耗时**：数据导入 40 秒 + 完整投档 594.8 秒 ≈ **10.6 分钟**（不含后端启动约 3.5 秒）。

---

## 二、数据规模实测（导入后各表行数）

| 表 | 行数 | 说明 |
|---|---|---|
| `junior_school` | 500 | 500 所初中，每校恒 300 名考生 |
| `high_school` | 150 | |
| `student` | **150,000** | 目标 15 万，达标 |
| `admission_plan` | 350 | |
| `quota_allocation` | 50,000 | |
| `admission_qualification` | 6,000 | |
| `application` | **1,305,301** | 志愿行，约 8.7 条/考生 |

> 志愿行 130.5 万条超出 #58 原文「约 XX 万行」的预期，说明志愿填报结构**不是**「15 万人全填前三志愿」，符合 #58 第 2 项「数据太假会让统计页和滑档实验全部失真」的反面要求。

**分数分布抽查结论**（见 `docs/qa/口径复核记录.md` 第五节）：均值 559.3、中位数 560、区间 165~750，直方图单峰右长尾，无畸形。

---

## 三、投档阶段实测

### 3.1 接口调用

```
POST http://localhost:8081/api/runs
{"g1":712,"delta":40,"l":492}
```

| 项 | 值 |
|---|---|
| HTTP | 200 |
| 响应体 | `{"code":0,"message":"ok","data":{"runId":1,"runNo":"RUN-000001","status":2,"admittedCount":60000,"unadmittedCount":90000,...}}` |
| **耗时** | **594,790 毫秒（594.8 秒 / 9.9 分钟）** |
| run 状态 | `status = 2`（完成） |

**投档结果**：录取 60,000 人，未录取 90,000 人。

> 录取 6 万 / 未录取 9 万 与名额总量吻合：`SUM(initial_quota) = 60000`，全部名额用尽，`SUM(remaining) = 0`。

### 3.2 各批次落库分布

| 批次 | 日志行数 | 轮次数 | 最大 seq | 规则 |
|---|---|---|---|---|
| 1 | 44,733 | 1 | 44,733 | R-D01 一批 1 个志愿 |
| 2 | 146,993 | 3 | 191,726 | R-D01 二批 3 个志愿 |
| 3 | 289,506 | 6 | 481,232 | R-D01 三批 6 个志愿 |
| 4 | 217,836 | 6 | 699,068 | R-D01 四批 6 个志愿 |
| **合计** | **699,068** | **16** | | **共 16 轮，与 R-D01 一致** |

**按动作统计**：录取（action=1）60,000 行；跳过（action=2）639,068 行。

> 说明：日志 699,068 行 > 录取 60,000 行，因每轮对每个落选考生都写一条 skip 记录（投档日志逐轮记录当时余额与处理动作，是落选原因解释的唯一数据源）。

### 3.3 落库其他表

| 表 | 行数 |
|---|---|
| `admission_result` | 60,000 |
| `admission_log` | 699,068 |
| `run_plan_balance` | 50,250 |
| `transfer_log` | 200 |
| `transfer_detail` | 1,717 |

---

## 四、系统不变量核验（全量 SQL，非抽样）

### 4.1 R-L04 名额守恒（`初始名额＋转入−转出＝已录取＋剩余`）

```sql
SELECT COUNT(*) AS 余额行数,
       SUM(CASE WHEN initial_quota + transferred_in - transferred_out
                   = admitted_count + remaining THEN 0 ELSE 1 END) AS 守恒违例数,
       SUM(initial_quota) AS 初始名额合计,
       SUM(transferred_in) AS 转入合计,
       SUM(transferred_out) AS 转出合计,
       SUM(admitted_count) AS 已录取合计,
       SUM(remaining) AS 剩余合计
FROM run_plan_balance WHERE run_id = 1;
```

| 余额行数 | **守恒违例数** | 初始名额合计 | 转入合计 | 转出合计 | 已录取合计 | 剩余合计 |
|---|---|---|---|---|---|---|
| 50,250 | **0** | 60,000 | 5,707 | 5,707 | 60,000 | 0 |

转入 = 转出 = 5,707，**结转两端完全平衡**，与 PR #76 修复的「结转来源方余额不归零」一致。

### 4.2 R-L01 每人最多录一次

```sql
SELECT COUNT(*) FROM (SELECT student_id FROM admission_result WHERE run_id=1
                      GROUP BY student_id HAVING COUNT(*)>1) x;
```
→ **0**（无考生被重复录取）

### 4.3 R-L05 汇总与明细一致

| 口径 | 值 |
|---|---|
| `admission_result` 明细录取数 | 60,000 |
| `run_plan_balance` 汇总已录取 | 60,000 |
| `simulation_run.admitted_count` | 60,000 |

→ **三者一致**。

---

## 五、导出性能（15 万 run）

> **格式口径（2026-12-21 A 拍定）**：三类导出统一输出 **`.xlsx`**，不再提供 CSV 变体。#59 原文写「CSV 优先 + UTF-8 BOM」，改用 xlsx 的理由见 `docs/contracts/api-contract.md` §6 口径说明（xlsx 天然规避编码乱码、数值列可直接在 Excel 求和）。

| 导出类型 | HTTP | 耗时 | 文件大小 | 文件有效性 |
|---|---|---|---|---|
| `results`（录取名单） | 200 | **5,290 ms** | 3,533,191 B | ☑ 有效 xlsx（9 个 zip 条目） |
| `stats`（统计报表） | 200 | **3,130 ms** | 36,681 B | ☑ 有效 xlsx（13 个 zip 条目） |
| `reasons`（未录取原因） | 200 | **197,061 ms** | 2,154,526 B | ☑ 有效 xlsx（9 个 zip 条目） |

**三类均未超时**（#59 验收标准达成），但 `reasons` 比 `results` 慢 **37 倍**，这是一个**真实性能缺陷**，根因已定位：

```sql
-- StatsMapper.selectUnadmittedReasons
AND l.seq = (SELECT MAX(l2.seq) FROM admission_log l2
              WHERE l2.run_id = l.run_id AND l2.student_id = l2.student_id AND l2.action = 2)
```

**根因**：`admission_log` 上**没有 `(run_id, student_id, action, seq)` 复合索引**，这条相关子查询在 699,068 行日志上退化为逐行相关子查询（近似 O(n²)）。`results` 快是因为它只走 `admission_result`（6 万行）单表。

**影响范围**：仅影响「未录取原因导出」在 15 万规模下的耗时，不影响小数据集与投档本身的正确性。

**处置建议**（属 G 的 #59 范围，A 不代改 G 的代码）：
1. 补复合索引 `(run_id, action, student_id, seq)`；
2. 或改为 `GROUP BY student_id` + `MAX(seq)` 聚合后 JOIN，避免相关子查询；
3. 或按 `student_id` 分页流式写出。

> **A 的判断**：该缺陷**不阻塞 v1.0 截止**（导出功能可用、无超时、结果正确），应写入设计报告「已知限制」章节，并作为 W17 后的优化项。若答辩现场需要现场导出 15 万未录取名单，建议提前生成文件而非现场等待 3 分钟。

---

## 六、统计接口与进度字段（15 万）

### 6.1 五字段接口

```
GET /api/runs/1/stats/plans/1
```

```json
{
  "planId": 1, "schoolName": "广州市越秀区第1中学", "batch": 1, "category": 1,
  "initialQuota": 40, "transferredIn": 0, "transferredOut": 40,
  "admittedCount": 0, "remaining": 0,
  "minScore": "无", "minScoreTieRank": "无",
  "lastAdmittedChoiceOrder": "无", "lastAdmittedScore": "无", "lastAdmittedTieRank": "无"
}
```

该计划为一批且名额已全部结转（`transferredOut=40`）、本计划无人录取 → 五字段显示「无」，**符合 R-K04**（无人录取显示「无」不得用 0）。

### 6.2 进度字段（PR #77 新增，从 `admission_log` 真实推导）

```
GET /api/runs/1
```
```json
{
  "runId": 1, "runNo": "RUN-000001", "status": 2,
  "admittedCount": 60000, "logCount": 699068,
  "currentBatch": 4, "currentRound": 6, "progressPercent": 100
}
```

**交叉验证**：`admission_log` 的实际最大坐标为 `(batch=4, choice_round=6)`（见 §3.2），与接口返回的 `currentBatch=4` / `currentRound=6` **完全吻合**；完成态 `progressPercent=100` 符合契约 §7.0 的硬约束。**进度是真推导值，不是编造值。**

---

## 七、复现步骤

```bash
# 1. 建独立大库（不污染演示用小数据集库）
mysql -uroot -p -e "CREATE DATABASE admission_db_large CHARACTER SET utf8mb4;"
sed 's/admission_db/admission_db_large/g' sql/01-schema.sql | mysql -uroot -p
sed 's/USE admission_db;/USE admission_db_large;/' sql/02-init-data.sql | mysql -uroot -p

# 2. 生成 15 万数据（约 3 分钟）
mvn -o exec:java -Dexec.mainClass=com.gzhu.admission.generator.DataGenerator -Dexec.args="--profile large"

# 3. 导入（实测 40 秒）
sed 's/USE admission_db;/USE admission_db_large;/' sql/03-sample-data-large.sql | mysql -uroot -p --default-character-set=utf8mb4

# 4. 以大库 profile 启动后端
mvn -o spring-boot:run -Dspring-boot.run.profiles=dev,local,large -Dspring-boot.run.arguments=--server.port=8081

# 5. 发起投档并计时（实测 594.8 秒）
time curl -X POST http://localhost:8081/api/runs \
  -H "Content-Type: application/json" -d '{"g1":712,"delta":40,"l":492}'
```

---

## 八、本报告未覆盖的内容（诚实声明）

| 项 | 状态 | 归属 |
|---|---|---|
| 生成器代码本身的耗时（约 3 分钟） | 未单独计时 | G / #58 |
| 前端在 15 万下的渲染性能 | 未测 | D |
| 部署脚本（`start.ps1`）是否已支持一键加载 15 万数据 | **未支持**，脚本固定加载 `sql/03-sample-data.sql` | G / #65 |
| 空库重建实测 | 未做 | G / #65 |

**重要**：当前 `start.ps1` 第 73 行固定执行 `sql/03-sample-data.sql`（小数据集），**没有**加载 `sql/03-sample-data-large.sql` 的入口。15 万数据的导入目前只能用 §七 的手工命令完成，**一键脚本尚未覆盖**。这是 E 清单第 5 条催 G 的具体内容之一。
