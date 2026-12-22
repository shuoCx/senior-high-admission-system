# 设计报告 · 数据库设计（组员C：落库与数据一致性）

> 本文是设计报告的"数据库设计"章节底稿，撰写依据：`docs/database/database-design.md` v1.0（表结构权威文档）、`docs/contracts/api-contract.md` v1.0（StateWriter 契约）、`docs/rules.md` v2.0（规则编号引用）。任务书原文为最终依据。

## 1. 职责范围

| 阶段 | 职责 | 交付物 |
|---|---|---|
| 阶段0 | 表结构（A定稿）落地为 DDL；MyBatis-Plus 实体与 Mapper；结转流水表设计 | `sql/01-schema.sql`、entity/mapper 包 |
| 课程内 | StateWriter 六方法实现；结转流水与幂等；投档日志逐轮落库；运行快照只读；事务边界 | `statewriter` 包 |
| 收尾 | 数据一致性复核（不变量④：初始＋转入−转出＝已录取＋剩余） | `finish()` 内置复核 + 本节 §7 |

## 2. 总体结构：16 张表，四区划分

| 区 | 表 | 说明 |
|---|---|---|
| 静态基础数据（7张） | junior_school、high_school、student、admission_plan、quota_allocation、admission_qualification、application | 录入后基本不变；G 负责录入/导入/生成 |
| 运行与状态（3张） | simulation_run、run_plan_balance、admission_result | 按 run 隔离，支持滑档对照两次运行并存（决策 1） |
| 日志与结转（3张） | admission_log、transfer_log、transfer_detail | 审计与解释依据；C 写入、G 只读 |
| 运行结果快照（3张） | run_snapshot、run_snapshot_student、run_snapshot_plan | **2026-12-22 新增**：每次投档成功后固化该次运行的结果、参数与数据版本；**不加外键**（指向的表会被重置删除）、用独立的 `snapshot_run_id` 自增编号；**不随「重置演示数据」删除**，因此 A/B 两版数据仍可在「对照实验」页对照（契约 §7.8、规则补充口径 D） |

## 3. 关键设计决策（承接 database-design.md 决策 1–4）

1. **静态定义与运行态分离**：计划余额不放 admission_plan，按 run 存于 run_plan_balance。任意历史 run 的余额、结果可追溯，滑档对照实验需要同数据两次运行并存 diff（R-J01～J04）。
2. **HighSchool / JuniorSchool 拆表**：FK 类型安全在数据库层兜底，脏数据无法静默入库。
3. **志愿指向「批次＋高中」**：application 不存 plan_id，第二批名额隔离在关联条件中自动成立（R-G03）。
4. **投档日志逐轮记录当时余额**：admission_log.balance_after 是落选四类解释的唯一数据源，任务书 §四.1 明文要求；G 的解释查询只读本表，不得自行推算。

## 4. 落地实现说明（相对 database-design.md v1.0 的执行层补充）

以下三点是 DDL 落地时的工程决策，已在 `sql/01-schema.sql` 中实现：

| # | 变更/决策 | 原因 |
|---|---|---|
| 1 | **admission_log 新增 `last_admitted_info VARCHAR(128) NULL`** | 契约 SkipCmd 携带 `lastAdmittedInfo`（末位考生信息，落选解释证据 R-K），v1.0 表结构未含对应列。变更已在此注明，建议 A 评审后同步回 database-design.md |
| 2 | **run_plan_balance 增加 `uk_junior` 生成列**：`COALESCE(junior_id,'')` VIRTUAL，唯一索引建在 `(run_id, plan_id, uk_junior)` | MySQL 唯一索引对 NULL 不生效——一/三/四批 junior_id 为 NULL 的行若不加处理会互相冲突（database-design.md §六.1 原方案） |
| 3 | **主键策略**：school_id（VARCHAR 业务编号）INPUT；student_id / plan_id / run_id 及各代理表 AUTO 自增 | 生成器与 CRUD 兼容；如 G 的生成器需指定考生编号，可在生成器侧显式插值，不影响表结构 |

**关于"学生表三列冗余"**：分工文档早期版本要求 student 表实时维护"是否已录取/录取批次/录取学校"三列。**最终版 database-design.md v1.0 已取消该设计**——录取状态按 run 隔离，由 admission_result 统一维护（决策 1），student 表保持纯静态。本实现以 database-design.md 为准。

## 5. StateWriter 实现（statewriter 包）

### 5.1 六方法落库映射与事务边界

| 方法 | 落库动作 | 事务/一致性机制 | 契约条款 |
|---|---|---|---|
| initBalances | 批量 INSERT run_plan_balance（每计划一行，二批每名额行一行） | @Transactional；UNIQUE(run_id, plan_id, uk_junior) 拦截重复初始化 | R-J01 |
| admit | ① UPDATE run_plan_balance（admitted+1/remaining−1 单语句，WHERE remaining>0）② INSERT admission_result ③ INSERT admission_log | **三写合一同事务**，任一失败整体回滚；②命中 UNIQUE(run_id, student_id) 即 R-L01 红线；①影响行数为 0 即 R-L02 拦截 | S1 / R-L01 / R-L02 |
| skip | 仅 INSERT admission_log（action=2，含当时余额/原因/末位信息） | 只写日志，不碰余额与结果；内存缓冲 1000 行/批 | S2 / S4 |
| transfer | INSERT transfer_log → UPDATE to 计划（transferred_in/remaining 累加，单语句） | **幂等**：命中 UNIQUE(run_id, from_plan_id) 重复键 → 安全忽略（不加额、不中止）；to 行不存在即抛异常 | S3 / R-H08 / R-H06 |
| transferBatch | 同 transfer + INSERT transfer_detail（按初中明细） | 幂等同上；明细行即 R-H03 汇总证据链 | S3 / R-H03 / R-H08 |
| finish | flush 缓冲日志 → 一致性复核 → UPDATE run 状态=完成 | 复核不过抛异常；状态仅允许「进行中→完成」，天然拒绝重复 finish；此后写入被拒绝（只读封版） | S6 / R-K |

### 5.2 关键实现细节

- **日志 seq**：由实现按 run 递增分配（`AtomicLong`，run 隔离），与引擎每 run 从 1 计数的口径一致；契约命令对象未携带 seq，避免改契约。
- **批量写入**：skip 日志经 `ExecutorType.BATCH` 独立连接提交，依赖 JDBC URL 的 `rewriteBatchedStatements=true`（已在 application-dev.yml 固化）。240 万行量级（15 万考生 × 16 轮）的写入性能条款由该链路承接。
- **admit 不缓冲**：admit 的结果写与日志写随 S1 事务实时落库，与缓冲隔离（契约 S4 明文）。
- **run 状态缓存**：内存缓存避免 15 万考生场景每次写入附加状态查询；引擎异常后立即中止（S5），缓存陈旧不会造成误写。
- **CHECK 恒等式与 UPDATE 顺序**：所有余额变更均为**单条 UPDATE 同时改多列**，语句级原子，不会出现违反 CHECK 的中间态；MySQL 8.0.16+ 强制执行 CHECK（本机 8.0.34）。
- **第四批口径**：统一余额表下四批 transferred_in 恒为 0，守恒恒等式对全部批次一致成立（database-design.md §六.5 的"按批简化"不再需要，统一处理更简洁）。

## 6. 规则到约束的映射（数据库层兜底清单）

| 任务书规则 | 数据库约束 | 防住的事故 |
|---|---|---|
| R-E06/R-I05 同分序号同分内唯一 | student UNIQUE(total_score, tie_rank) | 两人同分同序号，排序不稳定 |
| R-F03 考核排名校内唯一 | admission_qualification UNIQUE(high_school_id, exam_rank) | 一批录取顺序自相矛盾 |
| R-D03/R-I03 重复志愿拒绝 | application UNIQUE(student_id, batch, target_school_id) | 同批重复报同一校 |
| **R-L01 每人最多录取一次（红线）** | admission_result UNIQUE(run_id, student_id) + 实现捕获重复键抛 StateWriteException | 重复录取 |
| **R-L02 不超额（红线）** | run_plan_balance CHECK(admitted ≤ initial+transferred) + UPDATE WHERE remaining>0 | 超额录取 |
| **R-L04 名额守恒（不变量④）** | CHECK(remaining = initial+transferred−admitted) + finish 应用层复核 | 余额与已录数对不上 |
| R-H08 结转幂等 | transfer_log UNIQUE(run_id, from_plan_id) | 重复执行二次加名额 |
| R-C03 一校一批一类 | admission_plan UNIQUE(high_school_id, batch, category) | 计划表脏数据 |
| R-G03 名额二维隔离 | quota_allocation UNIQUE(plan_id, junior_id) | 名额串初中 |
| R-J02 输入不可静默修改 | simulation_run.data_version 快照 + S6 只读封版（assertRunWritable） | 跑完后改数据、结果对不上 |

五条系统不变量中，R-L01/L02/L04 三条由数据库层直接兜底，应用层复核双保险；R-L03（录取对应有效志愿且满足资格分数）与 R-L05 由引擎正确性 + finish 汇总校验覆盖，自动化断言（F）只需重点覆盖这两条与跨表一致性。

## 7. 数据一致性复核清单（收尾职责落点）

`finish()` 在状态迁移前逐项校验，任一不过抛 `StateWriteException`（run 置失败，宁停勿错）：

- [ ] R-L04 守恒：每行 remaining = initial_quota + transferred_in − admitted_count
- [ ] R-L02 不超额：admitted_count ≤ initial_quota + transferred_in
- [ ] R-L05 汇总一致：DB 已录合计 = 引擎 RunSummary.admittedCount
- [ ] run 存在且余额行非空；重复 finish 被拒绝

## 8. 使用与启用说明

```bash
# 1. 建库建表（MySQL 8.0.16+）
mysql -uroot -p < sql/01-schema.sql

# 2. backend/src/main/resources/application-dev.yml 填本机账号密码

# 3. 启用数据库两处开关：
#    a) application.yml 删除 spring.autoconfigure.exclude 两行
#    b) AdmissionApplication 放开 @MapperScan 注解
```

说明：保持组长骨架"开箱可启动"的设计意图，默认仍不连库；上述三步完成后数据层自动装配。

## 9. 待与组内对齐的事项

| # | 事项 | 相关人 |
|---|---|---|
| 1 | admission_log 新增 last_admitted_info 列——请 A 评审后同步回 database-design.md 并更新 ER 图 | A |
| 2 | StateWriter 接口与命令对象由本分支先落码（包 `com.gzhu.admission.statewriter`），B 的引擎按此 import；如 A 希望接口挪包或改签名，冻结前提出 | A / B |
| 3 | 结转重复调用的语义按"安全忽略（不加额、不中止）"实现；如组内评审认为应"抛异常中止运行"，改一行 catch 即可 | A / B |
| 4 | student_id / plan_id 自增策略如与 G 的生成器冲突（生成器需指定编号），由 G 反馈后调整为 INPUT | G |
| 5 | AdmissionLog.seq 由实现按 run 递增分配，B 无需传入；如引擎希望持有 seq 语义，需走契约变更（PR + 全组知会） | B |
