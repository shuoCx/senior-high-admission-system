# 数据库设计说明

**简化广州中考公办高中录取模拟系统 · ER 图与表结构 v1.0**

项目组（8 人）· 组长：陈晓烁    2026 年 12 月 1 日

---

## 一、设计总览

本设计共 **16 张表**，按职责分四区：静态基础数据（7 张，录入后基本不变）、运行与状态（3 张，橙色区，按 run 隔离）、日志与结转（3 张，紫色区，审计与解释依据）、**运行结果快照（3 张，2026-12-22 新增）**。对应 ER 图见 [er-diagram.puml](er-diagram.puml) / [er-diagram.png](er-diagram.png)。

> **运行结果快照（run_snapshot / run_snapshot_student / run_snapshot_plan）**
>
> 每次投档成功后把该次运行的录取结果、参数与数据版本固化成快照，供「对照实验」页比较**两版不同数据**（A 套 vs B 套）的结果。三点与前 13 张表不同：
>
> 1. **不加外键**——它引用的 simulation_run / student / admission_plan 都会被「重置演示数据」删掉，加了外键快照就跟着没了；
> 2. **用独立的 snapshot_run_id 自增编号**——重置后 run_id 归 1、run_no 会重复，只有快照编号能长期区分两次运行；
> 3. **不随重置删除**——重置只清 13 张基础表与运行相关表，快照不在其中。
>
> 建表脚本：`sql/01-schema.sql` §五、`sql/15-migrate-run-snapshot.sql`；接口契约见 `docs/contracts/api-contract.md` §7.8；规则口径见 `docs/rules.md` 补充口径 D。

| 设计决策 | 内容                                      | 依据                                      |
| ---- | --------------------------------------- | --------------------------------------- |
| 决策 1 | 静态定义与运行态分离：计划余额按 run 隔离（RunPlanBalance） | R-J01～J04 快照可复现；滑档对照实验需两次运行并存 diff      |
| 决策 2 | HighSchool / JuniorSchool 拆两张表          | FK 类型安全在数据库层兜底，脏数据无法静默入库                |
| 决策 3 | 志愿指向「批次+高中」，不存 plan_id                  | 第二批名额隔离在关联条件中自动成立（R-G03）；一校一批由 R-C03 保证 |
| 决策 4 | 投档日志逐轮记录当时余额                            | 落选原因四类解释的唯一数据源；任务书 §四.1 明文要求            |

## 二、静态基础数据

### 2.1 JuniorSchool 初中

| 字段        | 类型                   | 说明   |
| --------- | -------------------- | ---- |
| school_id | VARCHAR(16) PK       | 初中编号 |
| name      | VARCHAR(64) NOT NULL | 校名   |
| year      | SMALLINT             | 年度   |

### 2.2 HighSchool 高中

| 字段            | 类型                   | 说明                   |
| ------------- | -------------------- | -------------------- |
| school_id     | VARCHAR(16) PK       | 高中编号                 |
| name          | VARCHAR(64) NOT NULL | 校名                   |
| grade_type    | TINYINT              | 1=示范性（第三批）2=非示范（第四批） |
| recruit_batch | TINYINT              | 统招接收批次 3 或 4（R-C03）  |
| year          | SMALLINT             | 年度                   |

### 2.3 Student 考生

| 字段          | 类型                          | 说明              |
| ----------- | --------------------------- | --------------- |
| student_id  | BIGINT PK                   | 考生编号            |
| name        | VARCHAR(32) NOT NULL        | 虚构姓名            |
| junior_id   | VARCHAR(16) FK→JuniorSchool | 所属初中            |
| total_score | SMALLINT UNSIGNED           | 中考总分＝投档分（R-A03） |
| tie_rank    | SMALLINT                    | 同分序号，数值越小优先     |

> 约束：UNIQUE(total_score, tie_rank)——同分序号同分内唯一（R-E06/R-I05）；INDEX(junior_id)。

### 2.4 AdmissionPlan 招生计划（静态定义）

| 字段             | 类型                        | 说明                    |
| -------------- | ------------------------- | --------------------- |
| plan_id        | BIGINT PK                 | 计划编号                  |
| year           | SMALLINT                  | 年度                    |
| high_school_id | VARCHAR(16) FK→HighSchool | 高中                    |
| batch          | TINYINT                   | 批次 1-4                |
| category       | TINYINT                   | 1=自主招生 2=名额分配 3=统招    |
| initial_quota  | SMALLINT                  | 初始名额（切分比例见 R-C01）     |
| control_line   | SMALLINT NULL             | 计划控制线，仅一/二批（≥L，R-B07） |

> 约束：UNIQUE(high_school_id, batch, category)——一校一批一类计划；余额不放本表（见决策 1）。

### 2.5 QuotaAllocation 名额分配子计划

| 字段              | 类型                          | 说明        |
| --------------- | --------------------------- | --------- |
| id              | BIGINT PK                   |           |
| plan_id         | BIGINT FK→AdmissionPlan     | 所属二批计划    |
| junior_id       | VARCHAR(16) FK→JuniorSchool | 名额到校      |
| allocated_quota | SMALLINT                    | 分给该初中的名额数 |

> 约束：UNIQUE(plan_id, junior_id)——「高中×初中」二维（R-G03）；提示文件第二批计划表的本体。

### 2.6 AdmissionQualification 自主招生资格

| 字段             | 类型                        | 说明   |
| -------------- | ------------------------- | ---- |
| id             | BIGINT PK                 |      |
| student_id     | BIGINT FK→Student         | 考生   |
| high_school_id | VARCHAR(16) FK→HighSchool | 高中   |
| qualified      | TINYINT                   | 资格状态 |
| exam_rank      | SMALLINT                  | 考核排名 |

> 约束：UNIQUE(high_school_id, exam_rank)——考核排名校内唯一（R-F03）；UNIQUE(student_id, high_school_id)。

### 2.7 Application 志愿

| 字段               | 类型                        | 说明                     |
| ---------------- | ------------------------- | ---------------------- |
| id               | BIGINT PK                 |                        |
| year             | SMALLINT                  | 年度                     |
| student_id       | BIGINT FK→Student         | 考生                     |
| batch            | TINYINT                   | 批次                     |
| choice_order     | TINYINT                   | 志愿序号（上限 1/3/6/6，R-D01） |
| target_school_id | VARCHAR(16) FK→HighSchool | 志愿目标（决策 3）             |

> 约束：UNIQUE(student_id, batch, choice_order)；UNIQUE(student_id, batch, target_school_id)——同批次重复志愿拒绝（R-D03，裁决 #3）；INDEX(target_school_id, batch)。

## 三、运行与状态（3 张表，按 run 隔离）

### 3.1 SimulationRun 模拟运行

| 字段           | 类型          | 说明                       |
| ------------ | ----------- | ------------------------ |
| run_id       | BIGINT PK   | 运行标识                     |
| run_no       | VARCHAR(32) | 运行编号（业务可读）               |
| params_json  | JSON        | 规则参数：G1 / Δ / L          |
| data_version | INT         | 输入数据版本快照（R-J02：输入不得静默修改） |
| status       | TINYINT     | 1=进行中 2=完成 3=失败          |
| created_at   | DATETIME    |                          |

### 3.2 RunPlanBalance 计划余额（按运行）

| 字段             | 类型                               | 说明                |
| -------------- | -------------------------------- | ----------------- |
| id             | BIGINT PK                        |                   |
| run_id         | BIGINT FK→SimulationRun          | 所属运行              |
| plan_id        | BIGINT FK→AdmissionPlan          | 计划                |
| junior_id      | VARCHAR(16) NULL FK→JuniorSchool | 仅二批子计划使用          |
| initial_quota  | SMALLINT                         | 初始名额（运行开始时快照）     |
| transferred_in | SMALLINT                         | 转入数（仅三批，R-H06）    |
| transferred_out | SMALLINT                        | 转出数（一/二批结转走的名额，R-H02/H03） |
| admitted_count | SMALLINT                         | 已录取数（四批不维护，裁决 #2） |
| remaining      | SMALLINT                         | 计划余额              |

> 约束：UNIQUE(run_id, plan_id, junior_id 空值合并列)；CHECK(remaining = initial_quota + transferred_in − transferred_out − admitted_count)——守恒（R-L04）；CHECK(admitted_count ≤ initial_quota + transferred_in)——不超额（R-L02）。提示文件的五张分批余额表统一为本表。
>
> **transferred_out 的引入（v1.1）**：原表只有 transferred_in，CHECK 写作 `remaining = initial_quota + transferred_in − admitted_count`，
> 与 `docs/rules.md` R-L04「初始名额＋转入−转出＝已录取人数＋剩余人数」不一致——**转出项无处表达**，
> 导致一/二批结转后来源计划余额不归零（实测一批 40 个名额全部结转，仍显示剩余 40），
> R-L04 在真实数据中即已违反，且 finish 复核因公式缺项而无法发现。
> 本次补 `transferred_out` 列并把 CHECK 补齐转出项：结转时来源行 `transferred_out += amount, remaining -= amount`，
> 去向行 `transferred_in += amount, remaining += amount`，两侧同时更新以维持 CHECK 恒等式（R-H08 幂等由 UNIQUE(run_id, from_plan_id) 兜底）。

### 3.3 AdmissionResult 录取结果

| 字段           | 类型                      | 说明         |
| ------------ | ----------------------- | ---------- |
| id           | BIGINT PK               |            |
| run_id       | BIGINT FK→SimulationRun |            |
| student_id   | BIGINT FK→Student       |            |
| plan_id      | BIGINT FK→AdmissionPlan |            |
| batch        | TINYINT                 | 录取批次       |
| choice_order | TINYINT                 | 录取所用志愿序号   |
| admit_seq    | BIGINT                  | 投档顺序（全局递增） |

> 约束：UNIQUE(run_id, student_id)——每名考生每次运行最多录取一次（R-L01）；INDEX(run_id, plan_id)。

## 四、日志与结转（3 张表，审计依据）

### 4.1 AdmissionLog 投档日志（逐轮）

| 字段                                | 类型                      | 说明                         |
| --------------------------------- | ----------------------- | -------------------------- |
| id                                | BIGINT PK               |                            |
| run_id                            | BIGINT FK→SimulationRun |                            |
| seq                               | BIGINT                  | 全局处理顺序                     |
| batch / grad_level / choice_round | TINYINT                 | 批次 / 梯度层级 / 志愿轮次           |
| plan_id                           | BIGINT FK→AdmissionPlan | 计划                         |
| junior_id                         | VARCHAR(16) NULL        | 仅二批                        |
| student_id                        | BIGINT FK→Student       | 考生                         |
| action                            | TINYINT                 | 1=录取 2=跳过                  |
| reason                            | VARCHAR(64) NULL        | 跳过原因：名额已满/不在自招资格名单/未达计划控制线（不含「低于控制线」「前批已录取」，见契约 §7.2.1） |
| balance_after                     | SMALLINT                | 当时余额（决策 4，任务书 §四.1 明文）     |

> 索引：INDEX(run_id, plan_id, choice_round)、INDEX(run_id, student_id)。只记「该轮实际处理的考生」，空轮不记。

### 4.2 TransferLog / TransferDetail 结转流水（主子表）

| 字段                         | 类型             | 说明                   |
| -------------------------- | -------------- | -------------------- |
| TransferLog.transfer_id    | BIGINT PK      | 结转流水                 |
| TransferLog.run_id         | BIGINT FK      | 所属运行                 |
| TransferLog.from_plan_id   | BIGINT FK      | 来源：一/二批计划            |
| TransferLog.to_plan_id     | BIGINT FK      | 去向：本校三批统招（R-H02/H03） |
| TransferLog.amount         | SMALLINT       | 结转名额数                |
| TransferDetail.transfer_id | BIGINT FK      | 明细行（仅二批）             |
| TransferDetail.plan_id     | BIGINT NULL    | 名额行编号（定位来源余额行用；NULL 表示余额行落在父计划上） |
| TransferDetail.junior_id   | VARCHAR(16) FK | 初中                   |
| TransferDetail.amount      | SMALLINT       | 该初中剩余名额（汇总证据链）       |

> 约束：UNIQUE(run_id, from_plan_id)——结转幂等，每来源计划每运行只转一次（R-H08）；UNIQUE(transfer_id, junior_id)。
>
> **TransferDetail.plan_id 的引入（v1.1）**：二批的余额行按「高中×初中」拆在**名额行自己的编号**上（如 1201/1202），
> 而结转流水的 `from_plan_id` 记的是**父计划号**（如 1200，FAQ-06 已裁决）——
> 仅凭「父计划号 + 初中」定位不到来源余额行，来源侧的 `transferred_out` 更新会失败。
> 故明细行必须带上名额行编号，才能精确执行「来源行转出 + 余额归零」。
> 为 null 时落库侧回退用父计划号定位（余额行直接落在父计划上的场景）。

## 五、运行结果快照（3 张表，2026-12-22 新增）

快照三表不参与投档计算，只在每次运行成功后固化一份结果，供「对照实验」页跨数据版本对照（A 套 vs B 套）。字段与注释取自 `sql/01-schema.sql` §五。

### 5.1 RunSnapshot 运行结果快照（头：一次运行 = 一条快照）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| snapshot_run_id | BIGINT PK AUTO_INCREMENT | 快照运行标识（独立自增，跨重置不复用） |
| run_id | BIGINT NOT NULL | 当时的 simulation_run.run_id（仅作追溯，重置后会复用） |
| run_no | VARCHAR(32) NULL | 当时的运行编号（同样可能因重置而重复） |
| data_version | INT NOT NULL DEFAULT 1 | 输入数据版本（R-J02） |
| params_json | JSON NULL | 规则参数 G1 / Delta / L |
| admitted_count | SMALLINT NOT NULL DEFAULT 0 | 录取人数 |
| unadmitted_count | SMALLINT NOT NULL DEFAULT 0 | 未录取人数 |
| data_label | VARCHAR(64) NULL | 数据版本标签（如 A 套 / B 套；手动运行为空） |
| captured_at | DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP | 快照时间 |

> 索引：INDEX(run_id)、INDEX(captured_at)。

### 5.2 RunSnapshotStudent 快照-考生结果（每名考生一行）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK AUTO_INCREMENT | |
| snapshot_run_id | BIGINT NOT NULL | 所属快照 |
| student_id | BIGINT NOT NULL | 考生编号（当时） |
| student_name | VARCHAR(64) NOT NULL | 考生姓名（当时） |
| score | INT NULL | 中考总分（当时） |
| tie_rank | INT NULL | 同分序号（当时） |
| admitted | TINYINT NOT NULL DEFAULT 0 | 是否被录取 |
| school_name | VARCHAR(64) NULL | 录取高中校名（当时） |
| batch | TINYINT NULL | 录取批次 |
| choice_order | TINYINT NULL | 录取所用志愿序号 |
| unadmitted_reason | VARCHAR(255) NULL | 未录取原因（快照时即固定，不依赖后续日志） |

> 索引：INDEX(snapshot_run_id, student_id)。存的是**当时的**姓名、分数、学校名与未录取原因，不依赖当前基础表，所以重置重导之后旧快照展示的仍是旧一版数据。

### 5.3 RunSnapshotPlan 快照-计划余额（每个计划一行）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK AUTO_INCREMENT | |
| snapshot_run_id | BIGINT NOT NULL | 所属快照 |
| plan_id | BIGINT NOT NULL | 计划编号（当时） |
| school_name | VARCHAR(64) NULL | 高中校名（当时） |
| batch | TINYINT NULL | 批次 |
| admitted_count | SMALLINT NOT NULL DEFAULT 0 | 已录取数 |
| remaining | SMALLINT NOT NULL DEFAULT 0 | 剩余名额 |

> 索引：INDEX(snapshot_run_id, plan_id)。

三表**故意不加外键**（指向的 simulation_run / student / admission_plan 会被「重置演示数据」删掉）；快照**不随重置删除**（不在重置的 13 张表之列），要彻底重来需手动 `DELETE FROM run_snapshot_student; DELETE FROM run_snapshot_plan; DELETE FROM run_snapshot;`。

## 六、规则到约束的映射

| 任务书规则                 | 数据库约束                                                   | 防住的事故         |
| --------------------- | ------------------------------------------------------- | ------------- |
| R-E06/R-I05 同分序号同分内唯一 | Student UNIQUE(total_score, tie_rank)                   | 两人同分同序号，排序不稳定 |
| R-F03 考核排名校内唯一        | Qualification UNIQUE(high_school_id, exam_rank)         | 一批录取顺序自相矛盾    |
| R-D03/R-I03 重复志愿拒绝    | Application UNIQUE(student_id, batch, target_school_id) | 同批重复报同一校      |
| R-L01 每人最多录取一次        | Result UNIQUE(run_id, student_id)                       | 重复录取（一票否决红线）  |
| R-L02 不超额             | RunPlanBalance CHECK                                    | 超额录取（一票否决红线）  |
| R-L04 名额守恒            | RunPlanBalance CHECK(恒等式)                               | 余额与已录数对不上     |
| R-H08 结转幂等            | TransferLog UNIQUE(run_id, from_plan_id)                | 重复执行二次加名额     |
| R-C03 一校一批一类计划        | Plan UNIQUE(high_school_id, batch, category)            | 计划表脏数据        |
| R-G03 名额二维隔离          | QuotaAllocation UNIQUE(plan_id, junior_id)              | 名额串初中         |
| R-J02 输入不可静默修改        | Run.data_version 快照引用                                   | 跑完后改数据、结果对不上  |

五条系统不变量中的三条（R-L01/L02/L04）由数据库层直接兜底，自动化断言只需覆盖其余两条与跨表一致性。

## 七、工程注意事项（C 落库必读）

1. MySQL 唯一索引对 NULL 不生效：RunPlanBalance 的 UNIQUE(run_id, plan_id, junior_id) 中 junior_id 为 NULL 的行（一/三/四批）不受约束。解决：建生成列 uk_junior TINYINT AS (IFNULL(1,0)) 或 VARCHAR AS COALESCE(junior_id,'')，唯一索引建在 (run_id, plan_id, uk_junior)。
2. CHECK 约束需 MySQL 8.0.16+ 才强制执行；低于该版本时守恒校验由应用层事务+断言兜底。
3. 日志量级：15 万考生 × 最多 16 轮处理 ≈ 240 万行/次运行 ≈ 150 MB。写入必须批量（1000 行/批），MyBatis-Plus 用 batch 模式或手写多值 INSERT。
4. params_json 用 MySQL JSON 类型：G1/Δ/L 随 run 存档，保证任意历史 run 的规则参数可追溯。
5. 四批不维护 admitted_count（裁决 #2）：余额=初始−已录取由 remaining 单列直接维护，守恒 CHECK 按该批次简化。
6. 可选优化：对 HighSchool/JuniorSchool 建视图或直接双菜单管理页，对应 G 的两套 CRUD。

本设计说明与 ER 图（[er-diagram.puml](er-diagram.puml) 源文件、[er-diagram.png](er-diagram.png)）一并入库 docs/ 目录，作为 C 编写 DDL 与 B/F 理解数据结构的统一依据。
