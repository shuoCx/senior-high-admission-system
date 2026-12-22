# 现场演示数据集（Excel 导入用）

本目录是「中考招生录取模拟系统」课设项目**现场演示**用的可导入 Excel 数据集，共 3 组（另附 1 组可选进阶变体）：

| 目录 | 中文名 | 用途 |
|---|---|---|
| `A/` | 基线套 | = 演示小库 `admission_db` 当前的全量数据，作为基线投档 |
| `B/` | 对照套 | = A 套**逐字节相同**，仅 `choices.xlsx` 改了**一名考生的一条志愿**，用于演示"高分滑档" |
| `bad/` | 坏文件 | 故意写错的数据，用于演示导入校验与**错误明细** |
| `optional/` | 可选进阶变体 | 批次滑档变体（现场按需选用，非主流程） |

数据源：`admission_db`（MySQL 8.0.34，只读导出，脚本里只有 SELECT）。
生成脚本：`scripts/export-demo-data.py`（可重复执行，导出后自动自检）。

> 所有文件名均为 ASCII，避免现场 Windows / curl 上传中文名编码问题；中文对照见下表。

---

## 一、文件清单

### `A/` 基线套（13 个文件）

| 文件名 | 中文对照 | 数据行 | 工作表 | 对应库表 | 说明 |
|---|---|---|---|---|---|
| `junior-schools.xlsx` | 初中学校 | 2 | `data` | `junior_school` | **必须最先导入**：`students.junior_id`、`quota.junior_id` 都要求初中已存在 |
| `high-schools.xlsx` | 高中学校 | 4 | `data` | `high_school` | `plans`、`choices` 都要求高中已存在 |
| `students.xlsx` | 考生信息 | 20 | `data` | `student` | `student_id` 为数字 1~20 |
| `plans-01.xlsx` | 招生计划-01（H001 第一批） | 1 | `data` | `admission_plan` | → plan_id 1 |
| `plans-02.xlsx` | 招生计划-02（H001 第二批，**带名额分配**） | 1 | `data` + `quota`(2) | `admission_plan` + `quota_allocation` | → plan_id 2 |
| `plans-03.xlsx` | 招生计划-03（H001 第三批） | 1 | `data` | `admission_plan` | → plan_id 3 |
| `plans-04.xlsx` | 招生计划-04（H002 第一批） | 1 | `data` | `admission_plan` | → plan_id 4 |
| `plans-05.xlsx` | 招生计划-05（H002 第二批，**带名额分配**） | 1 | `data` + `quota`(2) | `admission_plan` + `quota_allocation` | → plan_id 5 |
| `plans-06.xlsx` | 招生计划-06（H002 第三批） | 1 | `data` | `admission_plan` | → plan_id 6 |
| `plans-07.xlsx` | 招生计划-07（H003 第四批） | 1 | `data` | `admission_plan` | → plan_id 7 |
| `plans-08.xlsx` | 招生计划-08（H004 第四批） | 1 | `data` | `admission_plan` | → plan_id 8 |
| `qualifications.xlsx` | 自主招生资格 | 10 | `data` | `admission_qualification` | 考生 1~10 获 H001 自招资格（考核排名 1~10） |
| `choices.xlsx` | 志愿表 | 85 | `data` | `application` | 全部考生的各批次志愿 |

### `B/` 对照套（13 个文件，与 A 套同名同结构）

除 `choices.xlsx` 外，其余 12 个文件与 `A/` **逐字节相同**（已用字节比对验证）。
`B/choices.xlsx` 仍为 85 行，只有 1 行内容不同（见第三节）。

### `bad/` 坏文件（2 个）

| 文件名 | 中文对照 | 数据行 | 命中错误 |
|---|---|---|---|
| `students-bad.xlsx` | 考生-错误示例 | 12 | 10 条（5 类错误） |
| `plans-bad-quota.xlsx` | 招生计划-名额绑定错误示例 | 2（`data`）+ 2（`quota`） | 4 条（3 类错误） |

### `optional/` 可选进阶变体（1 个）

| 文件名 | 中文对照 | 数据行 | 说明 |
|---|---|---|---|
| `choices-batch-slide.xlsx` | 志愿-批次滑档变体 | 85 | 考生 4 钟远勇（712 分）第 3 批第 1 志愿 H002 → **第 4 批第 2 志愿 H004**（batch/order 同步变化），结果他由第 3 批 H002 滑到第 4 批 H003。用法：导入 A 套其余 12 个文件 + 用本文件替换 `choices.xlsx` |

---

## 二、导入顺序（**必须按此顺序**）

```
① POST /api/demo/reset                      # 重置演示库
② A/junior-schools.xlsx    → entity=schools-junior
③ A/high-schools.xlsx      → entity=schools-high
④ A/students.xlsx          → entity=students
⑤ A/qualifications.xlsx    → entity=qualifications
⑥ A/plans-01.xlsx … A/plans-08.xlsx（严格按序号升序，逐个导入） → entity=plans
⑦ A/choices.xlsx           → entity=choices
⑧ POST /api/runs  {g1, delta, l}            # 跑一次投档
⑨ POST /api/demo/reset                      # 再重置
⑩ 重复 ②~⑦，但 ⑦ 用 B/choices.xlsx        # 导入 B 套
⑪ POST /api/runs  {g1, delta, l}            # 再跑一次投档（注意：见「五、两次运行不能同库并存」）
```

接口：`POST /api/data/{entity}/import`，multipart 字段名 `file`；
entity 取值：`schools-high` / `schools-junior` / `students` / `plans` / `qualifications` / `choices`。

> **一键脚本**（现场省事用）：`scripts\demo-run-baseline.ps1` 把「备份 → 重置 → 按序导入 13 个文件 → 跑一次投档」串成一步：
>
> ```powershell
> powershell -NoProfile -ExecutionPolicy Bypass -File scripts\demo-run-baseline.ps1          # A 套
> powershell -NoProfile -ExecutionPolicy Bypass -File scripts\demo-run-baseline.ps1 -Set B   # B 套（考生 8 志愿已改 H002）
> ```
>
> 参数：`-Port`（默认 8080）、`-G1/-Delta/-L`（默认 712/40/492）、`-SkipBackup`；
> 输出形如 `[4/4] 运行 RUN-000001（runId=1）录取 14 人 / 未录取 6 人`。

> **页面按钮**（2026-12-22 新增，最省事）：「数据管理」页右上角「一键导入演示数据」。
> 弹窗里选套件（A 套 / B 套）、是否「导入前重置」、是否「导入后跑一次」（可改 G1/Δ/L），点「开始导入」即可。
> 结果卡片逐个文件列出「成功行数 / 错误数 / 结果」，失败的文件会带错误明细和**下一步提示**。
> 后端接口：`GET /api/demo/suite`（清单）+ `POST /api/demo/suite/import`（执行），口径见 `docs/contracts/api-contract.md` §7.7。
> **顺序不归你管**：按钮走的是后端写死的 13 文件顺序；只有手点单文件导入时才会踩到「顺序错 → 整批回滚」的坑。

**为什么是这个顺序**（依赖均来自 `ExcelImportService` 的校验）：

- `junior-schools` 最先：`students.junior_id` 与 `quota.junior_id` 都要查库，初中不存在会报 400。
- `high-schools` 早于 `plans` / `choices` / `qualifications`：高中不存在会报 1004。
- `students` 早于 `qualifications` / `choices`：考生不存在会报 400。
- `plans` 早于 `choices`：志愿要校验批次与高中接收批次是否匹配。

### `plans` 的文件顺序 = plan_id 顺序

`plan_id` 由数据库自增决定，**导入顺序就是 plan_id 顺序**。`DemoDataResetService.reset()`
会 `DELETE` 各表并 `ALTER TABLE ... AUTO_INCREMENT = 1`，所以**先 reset 再按序导入**，plan_id 才从 1 开始。
本目录的文件已按原库 plan_id 1~8 排好：

| 导入次序 | 文件名 | 计划内容（高中 / 批次 / 类别 / 名额 / 控制线） | plan_id | quota 工作表 |
|---|---|---|---|---|
| 1 | `plans-01.xlsx` | H001 / 1 / 1 / 40 / 712 | 1 | — |
| 2 | `plans-02.xlsx` | H001 / 2 / 2 / 200 / 672 | 2 | J001=100, J002=100 |
| 3 | `plans-03.xlsx` | H001 / 3 / 3 / 160 / 空 | 3 | — |
| 4 | `plans-04.xlsx` | H002 / 1 / 1 / 40 / 712 | 4 | — |
| 5 | `plans-05.xlsx` | H002 / 2 / 2 / 200 / 672 | 5 | J001=100, J002=100 |
| 6 | `plans-06.xlsx` | H002 / 3 / 3 / 160 / 空 | 6 | — |
| 7 | `plans-07.xlsx` | H003 / 4 / 3 / 400 / 空 | 7 | — |
| 8 | `plans-08.xlsx` | H004 / 4 / 3 / 400 / 空 | 8 | — |

**为什么要拆成 8 个文件**：`validateQuotaBinding`（`ExcelImportService.java:641`）规定，
带 `quota` 工作表的文件，其第 1 个 sheet **只能有 1 行计划且该行 batch=2**。
所以第二、五条（二批）计划必须单独成文件；而它们在 plan_id 序列中间，
必须把文件插在正确位置（02 夹在 01 与 03 之间、05 夹在 04 与 06 之间），
才能让导入后的 plan_id 与原库完全一致（1~8）。
其余计划没有名额分配限制，本目录仍按"一计划一文件"拆分，便于现场逐步导入与讲解。

---

## 三、B 套改了哪一条志愿

| 项 | 内容 |
|---|---|
| 考生 | **8 号 姚轩静**，655 分，初中 J002，同分序号 1 |
| 批次 | **第三批** |
| 志愿 | **第 1 志愿** |
| 从 → 到 | **H001（广州市越秀区第1中学）→ H002（广州市荔湾区第1中学）** |
| 其余 | 成绩、tie_rank、计划、所有其他志愿、其余 12 个文件 **一个字节都没改** |

投档结果差异（用 `scripts/simulate-engine.py` 按 A/B 两套数据复算，L=492、G1=712、Δ=40）：

| | A 套（基线） | B 套（对照） |
|---|---|---|
| 考生 8 姚轩静（655 分） | 第 3 批 第 1 志愿 **H001** | 第 3 批 第 1 志愿 **H002** |
| 其余 19 名考生 | 完全一致 | 完全一致 |

**为什么这样改能体现"高分因志愿靠后落选、低分因志愿靠前被录"**

- 本演示库名额相对考生数**极度富余**（一批 40、二批每校每初中 100、三批 160、四批 400，而考生只有 20 人），
  因此**造不出"名额被挤占"型的滑档**（无人生成"未录取"）。库里唯一能做出来的强对比就是**因志愿落选**。
- 改后：655 分的姚轩静因为第 3 批第 1 志愿不再填 H001，被 H002 录取；
  而分数比她低的 **639 分石秀志、569 分程军宇、532 分苏萱宇、492 分邹梓伟** 仍然第 1 志愿就填 H001，
  照样被 H001 录取 —— 这正是"**高分因志愿靠后落选、低分因志愿靠前被录**"的对照。
- 合法性核对：
  - H002 为示范高中（`grade_type=1`、`recruit_batch=3`），可接收第 3 批（R-C03 / `batchMismatch`）；
  - 该考生第 3 批原本只有这 1 条志愿，改后**不与本批次其他志愿重复**（不会触发 1003）；
  - 第 3 批志愿序号上限为 6，改后仍是第 1 志愿；
  - 不影响她第 4 批的志愿（已在更早批次录取，第 4 批不再参与）。

**想演示"批次滑档"（从第 3 批掉到第 4 批）**：改用 `optional/choices-batch-slide.xlsx`
（考生 4 钟远勇 712 分，第 3 批第 1 志愿 H002 → 第 4 批第 2 志愿 H004），
结果他由"第 3 批 H002"变为"第 4 批 H003"。
注意它同时改了 `batch` 与 `choice_order`，严格来说已不是"仅改目标高中"的口径，故只作可选演示。

---

## 四、坏文件包含的错误

### 4.1 `bad/students-bad.xlsx`（10 条错误 / 5 类）

表头**完全正确**（列名写错会被表头校验直接拦下，只报 1 条错误，没法演示"多条错误明细"），
错误全部落在数据行上；编号用 101~109、分数用 600/610/620/630/640/650/590，
**均不与库中已有考生冲突**。

> ⚠️ **错误条数取决于库里有没有初中**：坏文件里 `junior_id` 有 `J001`（库里确有此初中）
> 和 `J999`（不存在）两种。先导完 `junior-schools.xlsx`（推荐演示顺序）时是
> **10 条**（下表）；若在**空库**上直接导，会额外多出 7 条
> 「初中不存在：J001」（第 3、5、6、7、9、10、13 行），共 **17 条**。

错误顺序与 `ExcelImportService` 一致：**先格式层（`validateRows`），后业务层（`validateStudents`）**。

格式层（`ExcelImportService.java:291`）：

| 行号 | 列 | 错误码 | 说明 |
|---|---|---|---|
| 2 | `total_score` | **1002** | `total_score=800` → 超出取值范围：0~750 |
| 8 | `name` | **400** | 姓名为空 → 必填列不能为空（`RowErrorDTO` 三参构造默认 400） |
| 11 | `total_score` | **1002** | `total_score=六百五十分` → 必须为整数（`formatCode` 把 students.total_score 归 1002） |
| 12 | `total_score` | **1002** | `total_score=-10` → 超出取值范围：0~750 |

业务层（`ExcelImportService.java:402`）：

| 行号 | 列 | 错误码 | 说明 |
|---|---|---|---|
| 4 | `junior_id` | **400** | `junior_id=J999` → 初中不存在：J999 |
| 6 | `student_id` | **1001** | `student_id=104` 与第 5 行重复 → 文件内考生编号重复：104 |
| 6 | `tie_rank` | **1005** | 620 分/序号 1 与第 5 行重复 → 与第 5 行同分且同分序号相同（620 分 / 序号 1） |
| 7 | `tie_rank` | **1005** | 620 分/序号 1 与第 5 行重复 → 与第 5 行同分且同分序号相同（620 分 / 序号 1） |
| 9 | `student_id` | **400** | `student_id=0` → 考生编号必须为正整数：0 |
| 10 | `student_id` | **400** | `student_id=S01`（文本）→ 考生编号必须为正整数：S01 |

> 一次导入即可返回 `errorCount=10`（空库 17）、`successCount=0`：**任一错误即整文件拒绝、整批回滚**，
> 正好用来演示"导入错误明细"列表。

### 4.2 `bad/plans-bad-quota.xlsx`（4 条错误 / 3 类）

| 行号 | 位置 | 错误码 | 说明 |
|---|---|---|---|
| 2 | `data.high_school_id` | **1004** | `H099` 高中不存在 → 高中不存在：H099 |
| 3 | `data.category` | **400** | 第 1 批却填类别 2 → 批次与计划类别不匹配：第 1 批应为类别 1 |
| 3 | `quota.junior_id` | **400** | `J001` 与第 2 行重复 → 文件内名额分配初中重复：J001 |
| 2 | 绑定校验 | **400** | 第 1 个 sheet 有 2 行计划 → quota 工作表仅支持配合单条招生计划导入（`validateQuotaBinding:646`） |

**演示前置条件**：需要库里已有高中 `H001`，否则第 3 行只会报"高中不存在"
（空库实测 `errorCount=5`，多一条 `H001 高中不存在`）；初中同理，
空库会多一条「初中不存在：J001」（共 5 条）。
建议在"reset → 导入 `junior-schools` + `high-schools`"之后演示这个文件。

---

## 五、现场对照实验怎么做（运行结果快照方案）

`POST /api/demo/reset` 会**连运行记录一起删**（并把 `simulation_run` 自增归 1），
所以按上面「二、导入顺序」跑完 A 套 → 重置 → B 套之后，**库里只剩 B 套那一次运行**，
`GET /api/runs/{idA}/compare/{idB}` 这种"两次运行对比"用不上（先跑的那次已经没了）。

**解决办法（已实现）**：每次运行成功后，系统会把结果固化成一份**运行结果快照**
（`run_snapshot` / `run_snapshot_student` / `run_snapshot_plan` 三张表），
快照**不随重置删除**——于是 A 套与 B 套两次运行的对照依据长期留在库里，
「对照实验」页读快照即可比较。

现场操作（三步，都在页面上点）：

| 步骤 | 操作 | 结果 |
|---|---|---|
| 1 | 数据管理页 → 一键导入 → 选 **A 套** → 勾「先重置」+「导入后立即跑一次投档」 | 库 = A 套数据，生成快照 #1（标签「A 套」） |
| 2 | 再点一键导入 → 选 **B 套** → 同样勾「先重置」+「跑一次」 | 库 = B 套数据，生成快照 #2（标签「B 套」）；**快照 #1 仍在** |
| 3 | 进「对照实验」页 → 默认已选好「快照 #1（A 套）」与「快照 #2（B 套）」 | 显示真实差异：1 名考生变化、19 名未变、2 条计划名额差异 |

> 页面对应的接口是 `GET /api/demo/run-snapshots`（快照下拉）与
> `GET /api/demo/compare-snapshots?snapshotA=&snapshotB=`（对照），
> 契约与口径见 `docs/contracts/api-contract.md` §7.8。

> **⚠️ 演示前先清一次快照**：页面默认自动选中「最近两条快照」。如果上一轮演示留下了快照，
> 「对照实验」页会默认选中那两条（内容相同 → 差异显示为空），看起来像"没变化"。
> 重置按钮**不清快照**（见 `docs/rules.md` 补充口径 D），所以每次现场演示前手动清一次：
>
> ```powershell
> # 方式一：脚本（先打印现有快照再确认；加 -ResetIds 可把快照编号也归 1）
> .\scripts\clear-demo-snapshots.ps1
>
> # 方式二：直接跑 SQL
> mysql -uroot -p --default-character-set=utf8mb4 < scripts/clear-demo-snapshots.sql
> ```
>
> 只对演示小库 `admission_db` 生效，**不动 15 万大库 `admission_db_large`**；执行前建议先跑
> `scripts\backup-demo-db.bat` 备份。

另外两条仍然可用的路线：

| 做法 | 怎么做 | 优点 | 限制 |
|---|---|---|---|
| **① 参数对照** | 同一版数据（导入 A 套后不重置）连跑两次：`{g1:712,delta:40,l:492}` 与 `{g1:712,delta:20,l:492}` | 两次运行都在库里，也可用 `GET /api/runs/1/compare/2` | 只对比参数差异，不对比数据差异 |
| **② 文件并排比对** | A 套跑完导出录取名单 → 重置 → 导 B 套 → 再跑 → 两个名单文件并排看 | 不依赖任何新表 | 对照在文件层面做，不是在对照页 |
本库"数据对照"的具体差异（已实测，见下表）：

| 套 | run | 录取 | 未录取 | 考生 8 姚轩静（655 分）落点 |
|---|---|---|---|---|
| A 套 | `RUN-000001` | 14 | 6 | plan 3（H001）第 3 批第 1 志愿 |
| B 套 | `RUN-000001` | 14 | 6 | plan 6（H002）第 3 批第 1 志愿 |

其余 19 名考生在两套里**完全一致**。因此现场只要说清"改了考生 8 的第 3 批第 1 志愿，
录取学校从 H001 变成 H002，其余 19 人不变"，对照就成立。

> 注：重置后 `run_id` 会复用（都叫 `RUN-000001`），这是预期行为——重置把运行时内存态
> 一并清空了（`StateWriter.resetRuntimeState()`），否则新运行会命中上一版"已完成"的缓存
> 并被 S6 只读封版拒绝。口径见 `docs/rules.md` 补充口径 C。

---

## 六、数据里有没有会让导入失败的坑（已规避）

| # | 坑 | 规避方式 |
|---|---|---|
| 1 | 导入器**只读第 1 个 sheet**（`getSheetAt(0)`） | 所有文件第 1 个 sheet 名为 `data`；`quota` 一律放第 2 个 sheet |
| 2 | 带 `quota` 的文件第 1 个 sheet 只能 1 行且 `batch=2` | 二批计划 `plans-02` / `plans-05` 单独成文件 |
| 3 | `plan_id` 自增，导入顺序即 plan_id | 8 个 plans 文件按 plan_id 升序命名并按序导入；且必须先 `reset`（reset 会把自增重置为 1） |
| 4 | `student_id` 业务层必须是**正整数** | `students.xlsx` 用 1~20 的数字；文本 `S01` 只出现在坏文件里用来演示 400 |
| 5 | **所有列必填**（只有 `plans.control_line` 可空） | 每个文件的必填列都填满；空单元格只出现在坏文件里演示"必填列不能为空" |
| 6 | 志愿序号上限（R-D01）：一批 ≤1、二批 ≤3、三/四批 ≤6 | A/B 套志愿均在限内；B 套改动后仍是第 3 批第 1 志愿 |
| 7 | 同考生同批次不能重复同一高中、不能重复同序号（1003） | B 套改动后该考生第 3 批仅 1 条志愿，不与其他志愿冲突 |
| 8 | 批次必须与高中接收批次匹配：1/2 批→`recruit_batch=3`，3 批→3，4 批→4 | A/B 套的 `plans` 与 `choices` 完全按此配；坏文件里才故意造错 |
| 9 | 库有 `UNIQUE(total_score, tie_rank)`，同分考生 tie_rank 必须互不相同 | A/B 套沿用原库数据；坏文件里 620 分三人同序号 1 用来演示 1005 |
| 10 | 不 reset 就重导会撞库 | A 套 → 投档 → reset → B 套；若不 reset，导 `students` 会报 1001「考生编号已存在」、导 `plans` 会报「库中已存在该高中同批次同类别计划」、导 `choices` 会报 1003 |
| 11 | 坏文件不能混进正常流程 | `bad/` 只在专门演示校验时单独导入 |
| 12 | 第一批"没人录取"不是数据错 | 第一批控制线 712 要求分数**严格大于** 712，而第一批只有 712 分及以下考生填报；这是数据本身的设计，A/B 两套都如此 |

另外两个现场容易困惑但**不是错误**的点：

- `plans` 的 `control_line` 为空的单元格是允许的（`optionalDecRange`，唯一可空列）；
- 库里有 `H003`（第四批高中）但第三批没有任何学校，第四批只有 H003/H004 两所，这是演示库原始设计，A/B 套一致。

---

## 七、重新生成数据集

```powershell
# 导出 + 自检（对 admission_db 只做 SELECT）
python scripts/export-demo-data.py
# 只自检已有文件
python scripts/export-demo-data.py --check
```

脚本会：只读导出 `admission_db` → 生成 `A/`、`B/`、`bad/`、`optional/` →
自检（表头与 sheet 名、各文件行数与库一致、plans 的 quota 绑定、A/B 逐文件字节比对、
B 只改 1 行且改动合法、两个坏文件按 `ExcelImportService` 规则逐条复算错误明细）。
自检全部通过时退出码为 0。
