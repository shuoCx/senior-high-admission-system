# 接口契约文档

**StateWriter 契约 + REST API 契约 · v1.0 · 已冻结（2026-12-08）**

项目组（8 人）· 组长：陈晓烁 2026 年 12 月 1 日

---

## 第一部分 StateWriter 契约（引擎 ↔ 数据库责任边界）

### 1. 定位与铁律

- 本契约是 B（引擎）与 C（落库）的唯一责任分界：B 只调用、C 只实现。引擎算错归 B，落库错归 C，看接口两侧定位。
- 引擎为纯内存算法层：输入输出全 DTO，数据库读写只经本接口。
- 只到签名与语义层，不规定实现（事务编排、SQL、批量策略由 C 决定，但须满足第 3 节硬条款）。
- 测试替身：B/F 的引擎测试使用 InMemoryStateWriter（F 编写维护），绕过 MySQL 直测引擎。

### 2. 接口骨架（Java）

命令对象传参，字段名即文档；全部方法失败时仅抛 StateWriteException。

| 方法 | 命令对象字段 | 调用时机（B） |
|---|---|---|
| initBalances(runId, inits) | PlanBalanceInit{planId, juniorId?, initialQuota} | 运行开始，一次性初始化全部余额行 |
| admit(cmd) | AdmitCmd{runId, studentId, planId, juniorId?, batch, choiceOrder, admitSeq, gradLevel, choiceRound, balanceAfter} | 每次录取 |
| skip(cmd) | SkipCmd{runId, studentId, planId, juniorId?, batch, gradLevel, choiceRound, reason, balanceAfter, lastAdmittedInfo?} | 每次跳过 |
| transfer(cmd) | TransferCmd{runId, fromPlanId, toPlanId, amount} | 第一批结束（一→三） |
| transferBatch(cmd) | TransferBatchCmd{runId, fromPlanId, toPlanId, amount, details[{planId?, juniorId, amount}]} | 第二批结束（按初中汇总后）。`details[].planId` 是名额行自己的编号（余额行落在这里），用于精确定位来源余额行；为空时回退用父计划号定位 |
| finish(runId, summary) | RunSummary{admittedCount, unadmittedCount, …} | 运行结束 |

### 3. 语义条款与硬条款

| # | 条款 | 依据 |
|---|---|---|
| S1 | admit 为三写合一：余额更新 + 写 AdmissionResult + 写 AdmissionLog，必须同事务落库；任一失败整体回滚 | R-L01 / R-L02 |
| S2 | skip 只写 AdmissionLog，不改任何余额与结果 | 解释查询唯一数据源 |
| S3 | transfer / transferBatch 幂等：同一 (runId, fromPlanId) 只成功一次，重复调用由 DB 层 UNIQUE(run_id, from_plan_id) 兜底拒绝 | R-H08 |
| S4 | 日志写入允许批量缓冲（1000 行/批），但 finish 前必须 flush 完毕；缓冲不适用于 admit 的结果写 | 240 万行量级性能条款 |
| S5 | 失败语义：抛 StateWriteException 后引擎立即中止整个 run，置失败状态。不做降级、不做重试——宁停勿错 | R-J03 一致性保证 |
| S6 | finish 触发统计生成；run 状态迁移为「完成」，此后该 run 输入只读 | R-J02 / R-K |

### 4. 落库映射表（C 实现对照）

| 方法 | 目标表 | 说明 |
|---|---|---|
| initBalances | RunPlanBalance（批量 INSERT） | 每计划一行；二批每名额行一行（juniorId 非空） |
| admit | RunPlanBalance 更新 + AdmissionResult + AdmissionLog | 同事务；Result 的 UNIQUE(run_id, student_id) 兜底 R-L01 |
| skip | AdmissionLog | action=跳过，balance_after 为当时余额 |
| transfer | TransferLog + RunPlanBalance（from/to 双侧更新） | to 侧 `transferred_in += amount`、`remaining += amount`；**from 侧 `transferred_out += amount`、`remaining -= amount`**（结转后来源余额归零，R-L04 守恒式含转出项） |
| transferBatch | TransferLog + TransferDetail + RunPlanBalance（from/to 双侧更新） | 明细行按初中，汇总证据链 R-H03；明细带名额行编号（`planId`）用于定位来源余额行，from 侧逐明细更新 |
| finish | SimulationRun 状态 + 统计生成 | 统计口径见规则清单 R-K01~K06 |

## 第二部分 REST API 契约（前端 ↔ 后端数据格式合同）

### 5. 通用约定

- 统一响应包：{code, message, data}。code=0 成功；4xx 参数错误；5xx 系统错误；业务码 1xxx 起区分八类校验拒绝（`1001` 重复考生、`1002` 非法分数、`1003` 重复志愿、`1004` 无效计划、`1005` 重复同分序号、`1006` 资格不符、`1007` 前批已录取、`1008` 输入已锁定）。
- 分页统一：page + size，响应 data.list / data.total。
- 日期时间：ISO 8601 字符串。
- 本契约冻结后修改须全组知会（变更走 PR 引用端点名）；D 依此 mock 并行开发，F 依此写断言。

### 6. 端点总表（六板块 20 端点）

| 板块 | 方法与路径 | 用途 | 主要消费方 |
|---|---|---|---|
| 数据管理 | GET/POST/PUT/DELETE /api/data/{entity} | 6 类实体 CRUD+分页（schools-high/schools-junior/students/plans/qualifications/choices） | D 界面 / G 实现 |
| 数据导入 | POST /api/data/{entity}/import | Excel 导入+校验（校验失败返回错误码 1001~1005 明细） | G |
| 数据导入 | POST /api/data/generate | 生成器：seed、规模、可复现（R-I07） | G |
| 演示辅助 | POST /api/demo/reset | 清空演示库（仅 `admission_db`；`large` profile 下本端点不注册）→ 现场重新导入新一版数据 | D 演示 |
| 演示辅助 | GET /api/demo/suite | 演示数据包清单：套件（A/B）、目录路径、13 个文件的固定导入顺序 | D 演示 |
| 演示辅助 | POST /api/demo/suite/import | 一键导入：可选先重置 → 按序导入 13 个 xlsx → 可选跑一次投档 | D 演示 |
| 演示辅助 | GET /api/demo/run-snapshots | 运行结果快照列表（重置演示数据不会删除它） | D 对照实验页 |
| 演示辅助 | GET /api/demo/compare-snapshots?snapshotA=&snapshotB= | 两次**快照**的 diff（跨数据版本对照，结构同 §7.3） | D 对照实验页 |
| 投档执行 | POST /api/runs | 创建并执行：{g1, delta, l}（运行前校验不过返回 1001~1005，**不创建运行记录**，R-I06） | D 演示核心 |
| 投档执行 | GET /api/runs/{id} | 状态+进度（当前批次/轮次、已录人数、进度百分比，见 §7.0） | D 进度页 |
| 投档执行 | GET /api/runs | 运行历史列表 | D |
| 结果查询 | GET /api/runs/{id}/students/{sid} | 录取去向+逐轮处理记录（落选四类解释） | D/E |
| 结果查询 | GET /api/runs/{id}/plans/{pid}/admissions | 计划录取名单（含末位考生信息） | D/E |
| 结果查询 | GET /api/runs/{id}/plans | 各计划余额与完成率 | D/E |
| 结果查询 | GET /api/runs/{id}/juniors/{jid} | 按初中查名额使用与录取情况 | D/E |
| 统计 | GET /api/runs/{id}/stats/plans/{pid} | 计划五字段统计（R-K06） | H/D |
| 统计 | GET /api/runs/{id}/stats/schools | 学校分批统计（最低分/完成率区分批次） | H/D |
| 统计 | GET /api/runs/{id}/stats/score-distribution | 分数分布直方图数据 | D 图表 |
| 统计 | GET /api/runs/{id}/stats/inverted-compare | 倒挂对比：高中×批次最低分并排（二批名额分配 vs 三批统招） | H 倒挂分析 |
| 统计 | GET /api/runs/{id}/stats/summary | 总览：计划数/录取数/完成率/未录取数 | D/E |
| 结转 | GET /api/runs/{id}/transfers | 结转流水+明细（R-H07） | D/E |
| 对照实验 | GET /api/runs/{idA}/compare/{idB} | 两次运行 diff：结果并排+差异列表+差异原因（**同一库内**的两次运行） | H 演示核心 |
| 对照实验 | GET /api/demo/compare-snapshots?snapshotA=&snapshotB= | 两次**运行结果快照**的 diff：**跨数据版本**对照（A 套 vs B 套），重置演示数据后依然可对照 | H/D 演示核心 |
| 导出 | GET /api/runs/{id}/export?type= | 结果/统计导出（**xlsx**，type=results\|stats\|reasons） | E/验收 |

> **导出格式口径（2026-12-21 A 拍定）**：三类导出统一输出 **`.xlsx`**（POI 生成），**不再提供 CSV 变体**。
>
> **与早期 issue 表述的差异**：#59 原文写「CSV 优先，注意 UTF-8 BOM 头」，实现改为 xlsx。**理由**：
> ① xlsx 本身是 zip 封装的 XML，**不存在字符编码问题**——CSV 需要 BOM 才能让 Windows Excel 正确识别 UTF-8，xlsx 天然规避了这个坑；
> ② 15 万规模下一次导出就是 6 万行 × 6 列起步，CSV 与 xlsx 的体积差异远小于「打开后一片乱码」的风险成本；
> ③ 统计类导出含多表头与数值格式，xlsx 的单元格类型（数字而非字符串）能让 Excel 直接做排序与求和，CSV 全是文本列。
>
> **实测（`docs/performance/15w-benchmark.md` §五）**：三类均输出有效 xlsx（zip 条目 9 / 13 / 9），HTTP 200 无超时。
>
> **单元测试（2026-12-22 补齐）**：`ExportServiceTest`（6 项：三类导出各 1 项、type 大小写与空白归一化、不支持类型拒绝、缺 run 拒绝）与 `ExportControllerTest`（2 项：type/runId 透传、type 缺省透传）已入库，#59 产物第 1 项已关闭。

### 7. 核心端点 JSON 示例

#### 7.0 投档执行与进度 GET /api/runs/1

**POST /api/runs** 请求体：`{g1, delta, l, dataVersion}`；响应 data：

| 响应 data 字段 | 示例值 |
|---|---|
| runId / runNo | 19 / RUN-000019 |
| status | 2（1=进行中 2=完成 3=失败） |
| admittedCount / unadmittedCount | 14 / 6 |
| params{g1,delta,l} | {712, 40, 492}（同时原样存档进 `simulation_run.params_json`，R-J01） |
| dataVersion | 1 |

**GET /api/runs/{id}** 响应 data（在上述字段外追加进度）：

| 响应 data 字段 | 示例值 | 口径 |
|---|---|---|
| currentBatch | 3 | 投档日志中出现过的**最大批次**（1~4） |
| currentRound | 1 | 该批次内出现过的**最大志愿序号**（一轮 = 某批次 × 某志愿序号） |
| progressPercent | 100 | 已完成轮次 / 总轮次；总轮次 = 16（R-D01：一批 1 + 二批 3 + 三批 6 + 四批 6） |

**进度口径的三条硬约束**（D 不得显示假进度）：

1. 进度**只从 `admission_log` 真实推导**，不得由前端估算或后端编造；
2. `status = 2`（完成）时 `progressPercent` **恒为 100**；
3. `status = 3`（失败）时保留**真实停点**（停在哪一批哪一轮），用于定位失败位置；此时百分比按停点计算，不强制 100。

> **同步执行说明**：`POST /api/runs` 当前为**同步执行**——接口返回即投档已结束，正常路径下 `status` 恒为 2、进度恒为 100%。进度字段对**失败态**（引擎中途抛错置为失败）最有价值：可读出它停在了哪一批哪一轮。

#### 7.1 计划五字段统计 GET /api/runs/1/stats/plans/101

"最低录取分=690、末位考生=乙 710 分志愿 2"的任务书示例：

| 响应 data 字段 | 示例值 |
|---|---|
| planId / schoolName / batch / category | 101 / A校 / 3 / 统招 |
| minScore | 690（无人录取时为 null，前端显示"无"，禁用 0） |
| minScoreTieRank | 159 |
| lastAdmittedChoiceOrder | 2 |
| lastAdmittedScore | 710 |
| lastAdmittedTieRank | 31 |
| initialQuota / transferredIn / transferredOut / admittedCount / remaining | 2 / 12 / 0 / 98 / 0 |

#### 7.2 考生录取查询 GET /api/runs/1/students/S001

| 响应 data 字段 | 示例值 |
|---|---|
| studentId / name / juniorName / score / tieRank | S001 / 小H / 育才中学 / 705 / 288 |
| admitted | true / false |
| admission{schoolName, batch, choiceOrder, admitSeq} | 真光中学 / 3 / 4 / 1024（未录取时为 null） |
| trace[逐轮记录] | 每轮：{batch, gradLevel, choiceRound, targetSchool, action(录取/跳过), reason?, balanceAfter, lastAdmittedInfo?}——投档决策的原始证据；未被投档的批次不产生记录（见下方口径说明） |
| unadmittedReason | 低于控制线 / 名额已满 / 资格不符 / 前批已录取 / null（取值口径见下方说明） |

##### 7.2.1 落选原因口径（unadmittedReason）

契约承诺五类，但**投档日志（admission_log）并不覆盖全部五类**——因为「低于控制线」与「前批已录取」
这两类考生**从未产生过投档决策**，故不写 skip 日志（FAQ-04 已裁决；E 封版预期一致，如
SC-11 全场零日志、SC-08 的 S01 在一批录取后其二/三批志愿无跳过行）。因此服务端按下表
**推导**取值，日志 reason 仅在日志确实存在时采用，且**原样透传不二次归并**，
以保证 reason 与「当时余额 / 末位考生信息」同源可追溯。

| 取值 | 判定来源 | 说明 |
|---|---|---|
| `null` | — | 已录取（admitted=true）时恒为 null；或该考生无任何投档痕迹 |
| `低于控制线` | 服务端实时判定 | `score < 本次 run 的 L`（L 取自 `simulation_run.params_json`，R-J01）。**不依赖日志**（FAQ-04：低于 L 不进候选池、不写 skip 日志） |
| `名额已满` | 日志 `admission_log.reason` | 取该考生**最后一条 action=2 的跳过记录**的 reason 原值。此类判定依赖时序与余额，无法事后重算，故以日志为唯一数据源 |
| `资格不符` | 日志 `admission_log.reason` | 同上，日志原文为「不在自招资格名单」（一批自招资格校验，R-F01） |
| `前批已录取` | 服务端实时判定（**计划维度**） | 按 R-H01，考生被前批录取即锁定退出后续批次，在后续批次被静默跳过、不写日志。该原因**在考生查询端点不可达**（前批已录取者 `admitted=true`，此时 unadmittedReason 为 null），而应体现在**计划维度**：见 §7.4 计划录取名单的 `earlierBatchAdmitted` |

> **关于「未达计划控制线」**：一/二批存在**计划控制线**（`admission_plan.control_line`，R-F02，
> 须严格大于），与「低于控制线」（全市最低控制线 L，R-B06）是两回事。日志原文为
> 「未达计划控制线（须严格大于 N）」，属于日志直取类，原样透传，不归并入「低于控制线」。

#### 7.3 对照实验 GET /api/runs/1/compare/2

| 响应 data 字段 | 示例值 |
|---|---|
| runA / runB | {runId, runNo, status, params{g1,delta,l}, dataVersion}；**快照对照**时另带 `snapshotRunId` 与 `dataLabel`（数据版本标签，如「A 套」） |
| diffStudents[{studentId, name, score, tieRank, runA, runB, changeNote}] | 仅列出两次结果不同的考生（滑档案例主角） |
| unchangedCount | 两次结果一致的考生数 |
| planDiff[{planId, schoolName, batch, runAAdmittedCount, runARemaining, runBAdmittedCount, runBRemaining}] | 计划层面差异（**平铺字段**，不是嵌套对象） |

其中单侧结果的字段为 `runA` / `runB`：`{admitted, schoolName, batch, choiceOrder, unadmittedReason}`
（未录取时只有 `admitted=false` 与 `unadmittedReason`；`changeNote` 是变化说明文案）。

> **字段名订正（2026-12-22）**：本节原先写的 `runA结果` / `runB结果` / `变化说明` 是前端 mock 的中文键，
> **真实接口的键是 `runA` / `runB` / `changeNote`**（D 的 mock 与本契约不一致，以本节为准）。

> **两套对照接口的区别**：`GET /api/runs/{idA}/compare/{idB}` 要求两次运行**同时在库里**
> （演示库重置会删掉运行记录）；`GET /api/demo/compare-snapshots` 读的是**运行结果快照**，
> 重置不影响，因此能对照「A 套 vs B 套」两版数据——见 §7.8。

#### 7.4 计划录取名单 GET /api/runs/1/plans/101/admissions

| 响应 data 字段 | 示例值 |
|---|---|
| planId / schoolName / batch / category | 101 / 真光中学 / 3 / 3 |
| initialQuota / transferredIn / transferredOut / admittedCount / remaining | 60 / 5 / 0 / 62 / 3 |
| admissions[{studentId, name, score, tieRank, choiceOrder, admitSeq}] | 录取名单（按 admitSeq 升序） |
| earlierBatchAdmitted[{studentId, name, score, tieRank, earlierBatch, earlierSchoolName}] | **报考本计划但因「前批已录取」而退出**的考生（R-H01；按分数降序）。这类考生投档时被静默跳过、不写 skip 日志，故只能由服务端实时推导——用于回答「为何本计划没录到某高分考生」 |

#### 7.5 CRUD 模板（其余实体类推）

`GET /api/data/students?page=1&size=20&keyword=` → data{list[{id,name,juniorId,totalScore,tieRank}],total}；`POST /api/data/students` 请求体即实体字段 JSON，校验失败返回 `{code:1002, message:'非法分数：790 超出上限'}`（字段级错误明细放 data.errors[]）。其余五类实体同构，字段见数据库设计说明。

#### 7.6 演示库重置 POST /api/demo/reset

用途：现场演示前把演示小库清空，再从 Excel 导入「A 套基线 / B 套对照」数据，使每一轮演示都是**新一版数据**。

请求体：无。响应 data：

| 响应 data 字段 | 示例值 |
|---|---|
| dbName | "admission_db"（实际操作的库名，非演示库时直接报错，不执行清空） |
| tableCount | 13（涉及 13 张表） |
| totalDeleted | 20（删除行数合计） |
| deleted | {"transfer_detail":0,"transfer_log":0,…,"junior_school":2}（表名 → 删除行数，按清空顺序） |

口径与安全阀：

- **显式动作**：由用户在「数据管理」页点「重置演示数据」并二次确认后调用，不属于静默修改，与 R-J02「输入已被运行快照引用后禁止修改」不冲突——被清掉的是旧一版演示数据，重置后重新导入即新一版数据。
- **会一并删运行记录**：因此 `SnapshotGuard` 的「存在已完成运行则禁止写」不会挡住重置（重置本身要先删掉运行记录）。
- **同步清空运行时内存态**：重置后 `simulation_run` 自增归 1，下一次运行会**复用同一个 `run_id`**；若不同步清空 `StateWriter` 的 run 状态内存缓存，新运行会命中上一版「已完成」的状态并被 S6 只读封版拒绝（`运行不可写（契约 S6 只读封版）：runId=1, status=2`）。因此 `DemoDataResetService` 在清库后调用 `StateWriter.resetRuntimeState()`（清 run 状态缓存 / 日志序号 / skip 缓冲）。
- **清空顺序**：先子表后父表，满足全部外键（transfer_detail → transfer_log → admission_log → admission_result → run_plan_balance → simulation_run → application → admission_qualification → quota_allocation → admission_plan → student → high_school → junior_school），并把 11 张自增表的自增序列归 1，保证导入后 `plan_id`/`student_id` 与原始演示数据一致。
- **两次运行不能共存于同一库**：重置会删掉运行记录并把 `run_id` 归 1，所以「A 套跑完 → 重置 → 导 B 套 → 再跑」之后库里只剩后一次运行，`GET /api/runs/{idA}/compare/{idB}` 无法比较 A/B。**解决办法**：运行成功时会自动固化一份**运行结果快照**（§7.8），快照不随重置删除，对照页改用 `GET /api/demo/compare-snapshots` 比较 A 套与 B 套的快照。
- **只对演示小库生效**：控制器标注 `@Profile("!large")`，15 万规模库（`dev,local,large`）启动时该端点**不注册**（请求返回 404）；服务内部再校验一次库名必须为 `admission_db`。
- **执行前先备份**：`scripts\backup-demo-db.bat`（mysqldump，产物在 `backups/`，不入库）；后端不可用时的应急手段是 `scripts\reset-demo-db.sql`。

#### 7.7 一键导入演示数据 GET /api/demo/suite、POST /api/demo/suite/import

用途：「数据管理」页点「一键导入演示数据」按钮，一键把 `docs/demo-data/{A|B}/` 下的 13 个 xlsx 按**固定依赖顺序**导进演示库，避免现场手点 13 次、导错顺序导致整批回滚。

**GET /api/demo/suite** 响应 data：

| 响应 data 字段 | 示例值 |
|---|---|
| available | true（后端能定位到数据包目录时为 true，否则 false 并在 message 里说明原因） |
| dir | "D:\\IdeaProjects\\senior-high-admission-system\\docs\\demo-data"（可用配置项 `admission.demo.data-dir` 覆盖；留空时从进程工作目录逐级向上找 `docs/demo-data`） |
| sets | ["A","B"]（实际存在的套件目录） |
| files[{entity,fileName,label,order}] | {entity:"schools-junior",fileName:"junior-schools.xlsx",label:"初中学校",order:1} … 共 13 条 |

**POST /api/demo/suite/import** 请求体：`{set:"A", reset:true, run:true, g1:712, delta:40, l:492}`

| 响应 data 字段 | 示例值 |
|---|---|
| set / dir | "A" / "…\\docs\\demo-data\\A" |
| reset | 同 §7.6（`reset=false` 时为 null） |
| files[{order,entity,fileName,label,ok,successCount,errorCount,errors[],message}] | 逐个文件的导入结果；`ok=false` 时 `message` 说明原因（如「校验未通过，整批未写入（3 条错误）」） |
| totalSuccess / totalErrors | 129 / 0（A 套 13 个文件共 129 行） |
| completed | true（全部文件导入成功；若 `run=true`，还要求运行成功） |
| message | "A 套 13 个文件全部导入成功（累计 129 行），并已完成运行 RUN-000001：录取 14 人 / 未录取 6 人" |
| run | 同 §7.0（`run=false` 时为 null） |

口径与边界：

- **导入顺序固定不可调换**：初中学校 → 高中学校 → 考生 → 资格 → 招生计划 01~08 → 志愿。文件之间是外键式依赖（考生的 `junior_id` 要能查到初中、志愿的 `target_school_id` 要能查到高中），顺序错了后一个文件会整批被拒。
- **校验与页面单文件导入完全一致**：走同一个 `ExcelImportService`（同一套表头校验、格式校验、业务校验、整批回滚规则），只是数据来源从上传换成服务端本地文件流（`importStream`）。
- **每个文件独立事务**：任一文件失败即**停止后续导入**，该文件的错误明细原样回传；**失败不会自动清场**——前面已成功的文件仍留在库里，返回的 message 会明确提示「点重置演示数据重来」。
- **缺少文件时先报错不动库**：13 个文件先整体检查一遍，缺任何一个就直接返回错误，不做重置、不写库。
- **只对演示小库生效**：与 §7.6 同一个控制器，标注 `@Profile("!large")`，15 万规模库下不注册；重置动作内部仍校验库名必须是 `admission_db`。
- **与「运行快照锁定」的关系**：不重置直接导会撞上 R-J02（`SnapshotGuard` 返回 1008「输入已被运行快照引用」），此时第一个文件即失败并把该提示原样带回前端——这正是「先重置再导」这条演示口径的现场证据。

#### 7.8 运行结果快照与快照对照 GET /api/demo/run-snapshots、GET /api/demo/compare-snapshots

用途：让「对照实验」页能对照**两版不同数据**（A 套 vs B 套）的运行结果。

**背景问题**：`POST /api/demo/reset` 会删掉 `simulation_run` 及其结果表，`run_id` 归 1、
`run_no` 也从 RUN-000001 重新开始，所以「先跑 A 套 → 重置 → 再跑 B 套」之后，
库里只剩第二次运行，第一次运行的结果**无处可查**，无法比较。

**做法**：运行成功的那一刻把结果固化成快照（`run_snapshot` / `run_snapshot_student` /
`run_snapshot_plan` 三张表），快照**不参与重置**，于是两次运行的对照依据长期留在库里。

**GET /api/demo/run-snapshots** 响应 data（新的在前）：

| 响应 data 字段 | 示例值 |
|---|---|
| snapshotRunId | 2（快照自己的编号，独立自增；**不是** runId） |
| runId / runNo | 1 / RUN-000001（当时的运行；重置后会重复，故只作追溯） |
| dataVersion | 1 |
| dataLabel | "B 套"（一键导入时选的套件名；手动运行为 null） |
| admittedCount / unadmittedCount | 14 / 6 |
| capturedAt | "2026-12-22T11:15:51" |
| params{g1,delta,l} | {712, 40, 492} |

**GET /api/demo/compare-snapshots?snapshotA=1&snapshotB=2** 响应 data：
与 §7.3 的 `GET /api/runs/{idA}/compare/{idB}` **完全同构**（`runA` / `runB` /
`diffStudents` / `unchangedCount` / `planDiff`），差别只在 `runA`/`runB` 里多了
`snapshotRunId` 与 `dataLabel`。

口径与边界：

- **判定规则与 §7.3 完全一致**：录取与否 + 录取学校 + 批次 + 志愿序号全同才视为等价；两次都未录取视为等价（落选原因文案差异不算结果差异）。
- **落选原因在快照时就固定**：低于控制线 L 的考生在梯度筛选前被滤掉、不会产生任何投档日志，服务端按「score < L」优先判定（与 `CompareService` 同一口径），其余取最后一条跳过日志的 reason。
- **快照表故意不加外键**：外键指向的 `simulation_run` / `student` / `admission_plan` 都会被重置删除，加了外键快照就跟着没了。
- **快照用独立自增主键**：重置后 `run_id` 归 1、`run_no` 重复，只有快照编号能长期区分两次运行。
- **快照不随重置删除**：重置只清 13 张基础表与运行相关表（§7.6），`run_snapshot` 三张表不在其中；要做「彻底重来」可手动 `DELETE FROM run_snapshot_student; DELETE FROM run_snapshot_plan; DELETE FROM run_snapshot;`。
- **固化失败不影响运行**：快照固化异常只记日志，运行结果照常返回（避免快照把正常投档拖成失败）。
- **只对演示小库生效**：与 §7.6/§7.7 同一个控制器（`@Profile("!large")`），15 万规模库下不注册。

**实测（A 套 vs B 套，演示小库）**：`diffStudents` 恰好 **1** 名考生（8 号，655 分，同分序号 1：
A 套录「广州市越秀区第1中学」第 3 批，B 套录「广州市荔湾区第1中学」第 3 批），
`unchangedCount` 19 名，`planDiff` 2 条（两校名额互换：越秀区 4/393 → 3/394，荔湾区 3/393 → 4/392）。
