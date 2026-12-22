# 使用与部署说明

> 主笔：G｜业务接口 ＋ 数据工程
> 适用版本：`main`（W15 阶段，引擎尚未接入）
> 读者：组内同学、验收老师、需要在本机复现的任何人

---

## 一、环境要求

| 工具 | 版本 | 检查命令 |
|---|---|---|
| JDK | 17 及以上 | `java -version` |
| Maven | 3.8 及以上 | `mvn -v` |
| Node.js | 18 及以上（含 npm） | `node -v`、`npm -v` |
| MySQL | 8.0 及以上 | `mysql --version` |

端口占用：后端 `8080`、前端 `5173`、MySQL `3306`。

---

## 二、首次部署（三步）

### 第 1 步：准备数据库口令

数据库口令**不写入仓库**。在本机新建：

```
backend/src/main/resources/application-local.yml
```

内容（把 `你的密码` 换成自己的 MySQL root 口令）：

```yaml
spring:
  datasource:
    password: "你的密码"
```

该文件已被 `.gitignore` 忽略。`application-dev.yml` 中账号为 `root`、库为 `admission_db`。

### 第 2 步：一条命令启动

在仓库根目录执行（PowerShell）：

```powershell
$env:MYSQL_PWD = "你的密码"
.\start.ps1
```

默认加载小数据集（`sql/03-sample-data.sql`）。如需加载 15 万规模数据，先生成 `sql/03-sample-data-large.sql`（见第五节），再执行：

```powershell
.\start.ps1 -Profile large
```

Linux / macOS / Git Bash 使用 `./start.sh`，默认 small，`./start.sh --profile large` 加载大数据集；`start.bat -Profile large` 会把参数透传给 `start.ps1`。

如果不设 `MYSQL_PWD`，脚本会用隐藏输入提示你输入口令（不会回显、不落盘）。

脚本依次完成：

1. 检查 `java / mvn / node / npm / mysql` 是否存在；
2. 按 `sql/01-schema.sql` → `sql/02-init-data.sql` → `sql/03-sample-data.sql`（`-Profile large` 时为 `sql/03-sample-data-large.sql`）建库、建表、导入数据；
3. 新窗口启动后端 `mvn -f backend/pom.xml spring-boot:run`；
4. 首次运行自动 `npm --prefix frontend install`，然后启动前端 `npm run dev`。

脚本可重复执行：`01` 使用 `IF NOT EXISTS`，`03` 会先清空静态数据再写入。

### 第 3 步：确认启动成功

| 检查点 | 地址 / 方法 | 期望结果 |
|---|---|---|
| 后端健康检查 | <http://localhost:8080/api/health> | `{"code":0,...,"data":{"status":"UP"...}}` |
| 数据源是否生效 | 后端启动日志 | 出现 `HikariPool-1 - Start completed` |
| 前端 | <http://localhost:5173> | 首页可打开 |

---

## 三、手动启动（不使用脚本）

```powershell
# 建库 + 字典 + 样例数据
mysql --default-character-set=utf8mb4 -u root -p -e "source sql/01-schema.sql"
mysql --default-character-set=utf8mb4 -u root -p -e "source sql/02-init-data.sql"
mysql --default-character-set=utf8mb4 -u root -p -e "source sql/03-sample-data.sql"

# 若是旧库（2026-12-22 之前建的，没有运行结果快照三表），补一次幂等迁移：
mysql --default-character-set=utf8mb4 -u root -p -e "source sql/15-migrate-run-snapshot.sql"

# 后端
mvn -f backend/pom.xml spring-boot:run

# 前端（另开一个终端）
npm --prefix frontend install
npm --prefix frontend run dev
```

---

## 四、样例数据口径

`sql/03-sample-data.sql` 由数据生成器按 `generator-small.yml` 生成：

| 项 | 值 |
|---|---|
| 随机种子 | `20261119`（固定，可复现） |
| 参数 | L=492、G1=712、Δ=40 |
| 规模 | 2 所初中、4 所高中（2 所第三批 + 2 所第四批）、20 名考生 |
| 计划 | 每校总计划 400 → 自招 40 / 名额分配 200 / 统招 160（R-C01） |
| 志愿 | 按批次上限 1/3/6/6 生成 |

---

## 五、数据生成器

代码：`backend/src/main/java/com/gzhu/admission/generator/DataGenerator.java`
配置：`backend/src/main/resources/generator/generator-small.yml`、`generator-large.yml`

### 5.1 生成小数据（覆盖 sql/03）

```powershell
mvn -f backend/pom.xml -q compile exec:java `
  "-Dexec.mainClass=com.gzhu.admission.generator.DataGenerator" `
  "-Dexec.args=--profile small"
```

### 5.2 生成 15 万规模数据（P3-1）

```powershell
mvn -f backend/pom.xml -q compile exec:java `
  "-Dexec.mainClass=com.gzhu.admission.generator.DataGenerator" `
  "-Dexec.args=--profile large"
```

实测（本机）：耗时约 33 秒，输出 `sql/03-sample-data-large.sql` 约 54 MB，
含 150000 名考生、1305301 行志愿、500 所初中、150 所高中。
该文件体积较大，已在 `.gitignore` 中排除，不进仓库；需要时按上面命令重新生成。

落库（本机实测约 30 秒，会清空并重建静态数据，执行前请确认没有需要保留的运行记录）：

```powershell
mysql --default-character-set=utf8mb4 -uroot -p < sql/03-sample-data-large.sql
```

也可以生成大脚本后直接用一键脚本加载（无需手工导入）：

```powershell
.\start.ps1 -Profile large      # Windows PowerShell
./start.sh --profile large      # Linux / macOS / Git Bash
start.bat -Profile large        # Windows 批处理（透传参数给 start.ps1）
```

落库后校验结果见「九、部署实测记录」（行数、外键孤儿数、边界考生数均为实测值）。

### 5.3 可复现性验证

同一 seed 连续生成两次，比较 MD5：

```powershell
certutil -hashfile sql/03-sample-data-large.sql MD5
```

实测两次 MD5 均为 `15f37a3162e3ab3c608596efb5aea066`，逐字节一致（R-I07）。

参数可用 `--seed`、`--out` 覆盖配置文件，例如：

```powershell
"-Dexec.args=--profile large --seed 20261119 --out sql/03-sample-data-large.sql"
```

---

## 六、接口自检（可选）

以下命令假设后端已在 8080 运行、库中已有样例数据。

```powershell
# 健康检查
curl.exe http://localhost:8080/api/health

# 六类数据分页
curl.exe "http://localhost:8080/api/data/students?page=1&size=10"
curl.exe "http://localhost:8080/api/data/schools-high?page=1&size=10"

# Excel 导入（multipart）
curl.exe -F "file=@docs/templates/考生.xlsx" http://localhost:8080/api/data/students/import

# 运行列表 / 详情（引擎接入后才有数据）
curl.exe "http://localhost:8080/api/runs?page=1&size=10"

# 统计与结果查询（需要有已完成 run）
curl.exe "http://localhost:8080/api/runs/1/stats/summary"
curl.exe "http://localhost:8080/api/runs/1/stats/plans/1"
curl.exe "http://localhost:8080/api/runs/1/plans"
curl.exe "http://localhost:8080/api/runs/1/students/1"

# 导出（results 默认 / stats / reasons）
curl.exe -OJ "http://localhost:8080/api/runs/1/export?type=results"
curl.exe -OJ "http://localhost:8080/api/runs/1/export?type=stats"
curl.exe -OJ "http://localhost:8080/api/runs/1/export?type=reasons"
```

导入接口返回统一结构 `{code,message,data}`，`data` 内含 `successCount / errorCount / errors[]`，
每条错误带 `code / row / field / message`。五类业务异常码：1001 重复考生、1002 非法分数、
1003 重复志愿、1004 无效计划、1005 重复同分序号。

导入行为：先完成表头、行级格式、业务规则校验，**存在任何错误时整文件拒绝、不写入任何数据**
（`successCount=0`，`errors[]` 一次性返回全部错误）；全部通过后在同一事务内写入对应静态表，
`successCount` 为实际落库行数。导入顺序需满足外键依赖：高中 → 初中 → 考生 → 招生计划 → 资格/志愿。
`招生计划.xlsx` 的 `quota` 子表用于单条第二批计划的名额分配，随主表一并落库；已有完成运行时
（快照只读）导入返回 1008。

---

## 七、已知限制

| # | 限制 | 影响 | 计划 |
|---|---|---|---|
| 1 | 投档引擎（B）尚未接入，`engine/` 目前只有骨架类 | 「模拟运行」无真实结果，`/api/runs` 为空，统计与原因查询只能用构造数据自测 | 引擎合并后做一次完整投档 |
| 2 | 统计、导出依赖已完成的 run | 没有 run 时接口返回 404 或空表 | 由第 1 项解锁 |
| 3 | 15 万数据已生成并落库，但尚未在此规模完成一次完整投档 | W17 大规模演示尚不能闭环 | 引擎与投档执行入口接入后执行 |
| 4 | 前端四个页面仍用 mock 数据 | 与真实接口的联调未完成（D 负责） | W15 联通节点 |
| 5 | 一键脚本只在本机验证过 | 「他人电脑复现」尚缺证据 | P3-3 |

---

## 八、常见问题

| 现象 | 原因 | 处理 |
|---|---|---|
| 启动报 `Failed to configure a DataSource` | 口令为空或库不存在 | 检查 `application-local.yml`，先执行 `sql/01-schema.sql` |
| 启动日志没有 `HikariPool` | 未激活 `local` 配置 | 确认 `application.yml` 的 `profiles.active` 为 `dev,local` |
| `mysql` 不是内部或外部命令 | MySQL 客户端未加入 PATH | 把 `C:\Program Files\MySQL\MySQL Server 8.0\bin` 加入 PATH |
| 端口被占用 | 8080 / 5173 已有进程 | 关闭旧进程，或改 `application.yml` / `vite.config.js` 端口 |
| 中文乱码 | 客户端字符集不是 utf8mb4 | 执行脚本时加 `--default-character-set=utf8mb4` |
| 前端依赖安装慢 | 首次 `npm install` | 可配置国内镜像后重试 |
| `start.ps1` 无法运行 | PowerShell 执行策略 | `powershell -ExecutionPolicy Bypass -File .\start.ps1` |

---

## 九、部署实测记录（P3-3）

| 项 | 结果 |
|---|---|
| 本机（Windows 11 / JDK 21 运行 JDK 17 字节码 / Maven 3.9.6 / MySQL 8.0.34 / Node 24） | `mvn compile` 通过；后端启动、Hikari 连接成功、`/api/health` 返回 UP；`sql/01→02→03` 导入成功 |
| 生成器 large 档 | 33 秒生成 54 MB / 150000 考生 / 1305301 志愿；两次 MD5 一致 |
| 15 万数据落库 | `sql/03-sample-data-large.sql` 导入耗时 30 秒；落库 500 初中 / 150 高中 / 150000 考生 / 350 招生计划 / 50000 名额分配 / 6000 资格 / 1305301 志愿；8 项外键孤儿检查均为 0；边界考生含 492 分 498 人、712 分 149 人、低于 492 分 33524 人 |
| Excel 导入落库 | 六个模板按 高中→初中→考生→招生计划→资格→志愿 依次通过 `POST /api/data/{entity}/import` 落库，各表新增 1 行；再次导入考生模板返回 1001/1005 且不写入；单元测试 12 项覆盖五类异常、整文件拒绝、quota 子表、快照 1008 |
| 导出单元测试 | 新增 `ExportServiceTest`（6 项：results/stats/reasons 工作簿结构与数值、type 归一化、400/404）与 `ExportControllerTest`（2 项：参数透传），共 8 项通过 |
| 空库重建（#65，2026-12-22） | `DROP DATABASE admission_db` 后执行 `.\start.ps1`（默认 small）：47 秒完成（含首次 `npm install` 45 秒），依次执行 `sql/01-schema.sql` → `02-init-data.sql` → `03-sample-data.sql`；`/api/health` 返回 UP，前端 `http://localhost:5173` 返回 200；重建后行数：初中 2 / 高中 4 / 考生 20 / 计划 8 / 名额分配 4 / 资格 20 / 志愿 85 |
| 空库重建后完整投档 | `main` 上 `POST /api/runs` 尚未合入（返回不支持 POST）；用远程 `feature/run-execute-api`（`67a0859`）临时验证：调用 `POST /api/runs {"g1":712,"delta":40,"l":492}` 耗时 927 ms，返回 `runId=1, status=2, admittedCount=14, unadmittedCount=6`；落库 `admission_result=14 / admission_log=23 / run_plan_balance=10 / transfer_log=4`，`/api/runs/1` 与 `/api/runs/1/stats/summary` 查询正常；该分支合入 main 后需在 main 上重跑确认 |
| 全量后端测试 | `mvn -B test`：81 项全部通过（含导入 12 项、导出 8 项、落选原因 7 项等） |
| 导入 / CRUD / 统计 / 导出接口 | 本机冒烟通过（详见 W16 验收记录） |
| 他人电脑从零复现 | **待完成**——需另一位同学在干净环境执行 `start.ps1` 并留存截图 / 录屏 |

> 若执行过程出现问题，请记录：操作系统与版本、JDK/Maven/Node/MySQL 版本、执行到哪一步、
> 完整报错文本；这些信息会直接用来修复脚本与本文档。


## 十、前端操作流程与真实联调说明（D 补充，W17）

> 说明：G 主笔的第一至九节保留为部署基础；本节补充前端真实模式切换、操作流程与截图，并更新第七节中“前端四页仍用 mock”的旧状态。

### 10.1 前端启动

```powershell
cd frontend
npm install
npm run dev
```

前端默认端口 `5173`，`/api` 请求由 Vite 代理转发到后端 `8080`（避免开发期跨域）。
代理目标可用环境变量切换，见 10.2 节。

### 10.2 切换到 15 万大库运行（A 补充，2026-12-21）

> 前端代理目标已改为可由环境变量控制，**切换小库 / 大库不需要改任何前端业务代码**，只需复制一个 env 文件并重启 Vite。

#### 10.2.1 准备大库（只需做一次）

```powershell
$env:MYSQL_PWD = "你的密码"

# 1) 建独立大库（与演示小库 admission_db 完全隔离）
mysql -uroot -e "CREATE DATABASE IF NOT EXISTS admission_db_large CHARACTER SET utf8mb4;"

# 2) 导入表结构（16 张表：13 张业务表 + 运行结果快照 3 张）
Get-Content sql/01-schema.sql -Raw -Encoding UTF8 |
  ForEach-Object { $_ -replace 'admission_db','admission_db_large' } |
  mysql -uroot

# 2b) 若你的库是旧版本建的（没有快照三表），补一次幂等迁移：
#     mysql -uroot admission_db_large < sql/15-migrate-run-snapshot.sql

# 3) 导入初始数据
Get-Content sql/02-init-data.sql -Raw -Encoding UTF8 |
  ForEach-Object { $_ -replace 'USE admission_db;','USE admission_db_large;' } |
  mysql -uroot

# 4) 导入 15 万数据（约 40 秒；文件由 5.2 节生成器产出）
Get-Content sql/03-sample-data-large.sql -Raw -Encoding UTF8 |
  ForEach-Object { $_ -replace 'USE admission_db;','USE admission_db_large;' } |
  mysql -uroot --default-character-set=utf8mb4
```

**A 实测（2026-12-21 本机）**：第 4 步导入耗时 **40 秒**；落库后行数
student 150000 / application 1305301 / junior_school 500 / high_school 150 /
admission_plan 350 / quota_allocation 50000 / admission_qualification 6000，
与 `docs/performance/15w-benchmark.md` §二 记录**逐项一致**。

#### 10.2.2 用大库启动后端（端口 8081，与小库 8080 并存）

```powershell
cd backend
$env:DB_PASSWORD = "你的密码"          # application-large.yml 从环境变量取密码
mvn -o spring-boot:run `
  -Dspring-boot.run.profiles=dev,local,large `
  -Dspring-boot.run.arguments=--server.port=8081
```

`application-large.yml` 的 URL 指向 `admission_db_large`，密码走 `DB_PASSWORD`
环境变量（不落库、不进仓库）。

#### 10.2.3 切前端代理指向大库

```powershell
cd frontend
copy .env.large .env.local    # 把代理目标改为 http://localhost:8081
npm run dev                  # 必须重启 Vite，env 与 vite.config.js 才会重新加载
```

验证代理是否已切换：

```powershell
curl http://localhost:5173/api/runs?page=1&size=5
```

- 返回 `total: 0` → 代理已指向**大库**（大库刚建好时没有运行记录）
- 返回 `total: 7` → 仍指向**小库**，说明 `.env.local` 没生效或 Vite 没重启

#### 10.2.4 切回小库

```powershell
cd frontend
copy .env.local.default .env.local
npm run dev
```

#### 10.2.5 两库对照

| 项 | 演示小库 | 15 万大库 |
|---|---|---|
| 库名 | `admission_db` | `admission_db_large` |
| 后端端口 | 8080 | 8081 |
| 高中数 | 4 | **150** |
| 招生计划 | 8 | **350** |
| 考生数 | 20 | **150000** |
| 志愿数 | 85 | **1305301** |
| 一次投档耗时 | 秒级 | **约 595 秒（9.9 分钟）** |
| 用途 | 答辩演示、截图、快速验证 | 规模实测、性能基准 |

> **答辩建议**：现场演示用**小库**（秒级出结果，零超时风险）；15 万大库用于**说明规模与性能**，提前跑好、需要时直接展示结果，不要现场触发投档。