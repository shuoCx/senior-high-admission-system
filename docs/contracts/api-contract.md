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

### 6. 端点总表（六板块 18 端点）

| 板块 | 方法与路径 | 用途 | 主要消费方 |
|---|---|---|---|
| 数据管理 | GET/POST/PUT/DELETE /api/data/{entity} | 6 类实体 CRUD+分页（schools-high/schools-junior/students/plans/qualifications/choices） | D 界面 / G 实现 |
| 数据导入 | POST /api/data/{entity}/import | Excel 导入+校验（校验失败返回错误码 1001~1005 明细） | G |
| 数据导入 | POST /api/data/generate | 生成器：seed、规模、可复现（R-I07） | G |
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
| 对照实验 | GET /api/runs/{idA}/compare/{idB} | 两次运行 diff：结果并排+差异列表+差异原因 | H 演示核心 |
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
> **遗留**：三类导出的**单元测试**仍未补（#59 产物第 1 项），归 G 收口。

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
| runA / runB | {runId, params{g1,delta,l}, dataVersion} |
| diffStudents[{studentId, name, runA结果, runB结果, 变化说明}] | 仅列出两次结果不同的考生（滑档案例主角） |
| unchangedCount | 两次结果一致的考生数 |
| planDiff[{planId, runA{admittedCount,remaining}, runB{...}}] | 计划层面差异 |

#### 7.4 计划录取名单 GET /api/runs/1/plans/101/admissions

| 响应 data 字段 | 示例值 |
|---|---|
| planId / schoolName / batch / category | 101 / 真光中学 / 3 / 3 |
| initialQuota / transferredIn / transferredOut / admittedCount / remaining | 60 / 5 / 0 / 62 / 3 |
| admissions[{studentId, name, score, tieRank, choiceOrder, admitSeq}] | 录取名单（按 admitSeq 升序） |
| earlierBatchAdmitted[{studentId, name, score, tieRank, earlierBatch, earlierSchoolName}] | **报考本计划但因「前批已录取」而退出**的考生（R-H01；按分数降序）。这类考生投档时被静默跳过、不写 skip 日志，故只能由服务端实时推导——用于回答「为何本计划没录到某高分考生」 |

#### 7.5 CRUD 模板（其余实体类推）

`GET /api/data/students?page=1&size=20&keyword=` → data{list[{id,name,juniorId,totalScore,tieRank}],total}；`POST /api/data/students` 请求体即实体字段 JSON，校验失败返回 `{code:1002, message:'非法分数：790 超出上限'}`（字段级错误明细放 data.errors[]）。其余五类实体同构，字段见数据库设计说明。
