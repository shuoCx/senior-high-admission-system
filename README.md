# 简化广州中考公办高中录取模拟系统

软件系统开发 · 课程设计 ｜ 项目组（8 人）· 组长：陈晓烁

模拟广州中考公办高中四个批次的录取流程，覆盖招生计划管理、志愿填报、分数排位、梯度投档与滑档对照分析。

## 项目概览

| 项目 | 内容 |
|---|---|
| 课题 | 简化广州中考公办高中录取模拟系统 |
| 技术栈 | Spring Boot 3 + MySQL 8 + MyBatis-Plus + Vue3 + Element Plus |
| 部署方式 | 本地可复现部署：init.sql + 一键启动脚本 + 部署说明文档，不上线 |
| 团队规模 | 8 人（1 设计 + 3 后端 + 1 前端 + 3 测试） |
| 课程时间 | 第 14/15/16 周周二 13:50-17:20；第 17 周周一周二 8:30-17:20 |

## 目录结构

```
senior-high-admission-system/
├── backend/          # 后端服务（Spring Boot 3 + MyBatis-Plus + MySQL 8）
├── frontend/         # 前端应用（Vue 3 + Vite + Element Plus）
├── sql/              # 数据库脚本（DDL / 种子数据 / 模拟数据）
├── docs/             # 项目文档
└── README.md
```

## 环境要求

| 工具 | 版本 |
|---|---|
| JDK | 17 |
| Maven | 3.8+ |
| Node.js | 18+ |
| MySQL | 8.0+ |

## 快速启动

### 1. 启动后端

```bash
cd backend
mvn spring-boot:run
```

启动成功后访问 <http://localhost:8080/api/health>，应返回：

```json
{ "status": "UP", "service": "admission-server", "time": "..." }
```

### 2. 启动前端

```bash
cd frontend
npm install
npm run dev
```

访问 <http://localhost:5173>，页面显示「后端连通 ✓」说明链路正常。

### 3. IDE 导入说明

- **后端**：用 IDEA 单独打开 `backend/` 目录（不要打开仓库根目录），等 Maven 依赖加载完成后运行 `AdmissionApplication`。
- **前端**：用 VS Code 打开 `frontend/` 目录。

## 关于数据库

后端默认已连接 MySQL（`admission_db`）。首次部署：

1. 执行 `sql/01-schema.sql` → `sql/02-init-data.sql` → `sql/03-sample-data.sql`；
2. 在本机新建 `backend/src/main/resources/application-local.yml` 填写 MySQL 口令（该文件已被 `.gitignore` 忽略）；
3. 或直接在仓库根目录执行一键脚本 `.\start.ps1`（默认加载小数据集；`.\start.ps1 -Profile large` 加载 15 万规模数据，Linux/Git Bash 用 `./start.sh --profile large`；详见 `docs/deploy.md`）。

### 数据生成器与规模选择

模拟数据由 `backend/src/main/java/com/gzhu/admission/generator/DataGenerator.java` 生成，配置文件在 `backend/src/main/resources/generator/`（`generator-small.yml` 小数据、`generator-large.yml` 15 万规模）。

在仓库根目录执行（先 `mvn -f backend/pom.xml compile` 或直接按下面命令自动编译）：

```powershell
# 生成小数据集 -> sql/03-sample-data.sql
mvn -f backend/pom.xml -q compile exec:java `
  "-Dexec.mainClass=com.gzhu.admission.generator.DataGenerator" `
  "-Dexec.args=--profile small"

# 生成 15 万规模数据集 -> sql/03-sample-data-large.sql（约 54 MB，本机约 33 秒）
mvn -f backend/pom.xml -q compile exec:java `
  "-Dexec.mainClass=com.gzhu.admission.generator.DataGenerator" `
  "-Dexec.args=--profile large"
```

- 参数覆盖：`--seed 20261119` 指定随机种子，`--out sql/03-sample-data-large.sql` 指定输出文件；同一 seed 重复生成输出逐字节一致（可用 `certutil -hashfile <文件> MD5` 验证）。
- 小数据脚本 `sql/03-sample-data.sql` 随仓库提供；15 万数据脚本 `sql/03-sample-data-large.sql` 体积较大，已在 `.gitignore` 中排除，需要时按上面命令重新生成。
- 生成后一键加载：`.\start.ps1`（small）/ `.\start.ps1 -Profile large`（large）；Linux/macOS/Git Bash 使用 `./start.sh --profile small|large`。完整参数与实测记录见 `docs/deploy.md` 第五、九节。

## 团队分工

人员配置依据：业务与录取正确性 35% ＋ 测试与验证 25% ＝ 60%，因此后端引擎线与测试线获得较多人力，前端按一人配置。

| 角色 | 职责 | 贡献占比 |
|---|---|---|
| A · 组长 | 总体设计、规则清单、ER 图、接口契约、引擎调度层、报告统稿 | 14% |
| B · 后端① | 投档引擎核心（批次→梯度→志愿轮次→排序录取） | 15% |
| C · 后端② | 落库与数据一致性（StateWriter 实现、结转流水、事务边界） | 14% |
| G · 后端③ | 业务接口＋数据工程（数据生成器、导入校验、CRUD、统计 API） | 12% |
| D · 前端 | 四大界面、投档执行页、滑档对照 diff、ECharts 图表 | 12% |
| E · 测试① | 小数据集与 12 场景人工推演（预测试基准） | 12% |
| F · 测试② | 自动化测试、五条系统不变量断言、预期实际对照 | 11% |
| H · 测试③ | 滑档案例构造、倒挂分析、演示脚本与彩排 | 10% |

完整分工、阶段计划与风险表详见 [`docs/team-division-and-plan.md`](docs/team-division-and-plan.md)。

## 接口边界契约

| 契约 | 分界 | 作用 |
|---|---|---|
| StateWriter 接口 | B 调用 / C 实现 | 引擎算错归 B、落库错归 C，看接口两侧定位 |
| 投档日志表 | C 写入 / G 只读 | 解释类查询一律走日志表，不得自行推算 |
| REST 契约 | A 冻结 / D 依赖 | D 基于 mock 并行开发；改动契约须全组知会 |

## 协作规范

### 分支策略

`main ← feature/模块名-开发者`，例如 `feature/engine-b`、`feature/statewriter-c`。

- `main` 分支已开启保护：必须走 PR、需他人 Approve、禁止强推、禁止删除
- 任何人不得直接向 `main` 推送

### Commit 规范

`feat|fix|test|docs|chore(模块): 描述`

```text
feat(engine): 实现梯度优先与同梯度志愿优先
fix(statewriter): 修复结转重复执行导致余额重复增加
test(engine): 补 12 场景自动对照断言
docs(plan): 补充阶段 0 交付清单
chore(deps): 升级 MyBatis-Plus 至 3.5.5
```

禁止一次性巨型提交。

### PR 评审规则

- 引擎（B）与数据层（C）的 PR 必须双人评审（A 必审）
- 其余模块单人评审即可
- 合并前确认 `main` 分支可正常启动

### 版本标记

每个课程日末打 tag：`w14`、`w15`、`w16`、`v1.0`。

## 接口约定

- 前端统一以 `/api` 为前缀，经 Vite 代理转发到后端 8080 端口；
- 统一响应体、错误码、分页格式在 CONTRACT 冻结后写入本节。

## 文档索引

| 文档 | 说明 |
|---|---|
| [docs/team-division-and-plan.md](docs/team-division-and-plan.md) | 团队分工与开发规划（责任人、进度、风险、契约） |
| [docs/rules.md](docs/rules.md) | 录取规则清单 v2.0（12 组 73 条规则＋裁决记录，全组规则的唯一权威文档） |
| [docs/database/database-design.md](docs/database/database-design.md) | 数据库设计说明（13 张表结构、字段定义、约束与规则映射，C 落库依据） |
| [docs/database/er-diagram.puml](docs/database/er-diagram.puml) | ER 图 PlantUML 源文件（可编辑，改完重新导出 PNG） |
| [docs/database/er-diagram.png](docs/database/er-diagram.png) | ER 图导出图（13 张实体表及其关系） |
| [docs/contracts/api-contract.md](docs/contracts/api-contract.md) | 接口契约（StateWriter 六方法语义条款 S1~S6 + REST 六板块 18 端点，冻结后 D/F 据此并行） |
| [docs/engine/engine-design.md](docs/engine/engine-design.md) | 录取引擎骨架伪代码与设计说明（结构决策、梯度引擎、排序键、StateWriter 契约，B 展开依据） |
| [docs/test/README.md](docs/test/README.md) | 自动化测试套件说明（InMemoryStateWriter 替身、五条系统不变量、B 的接入方式与对照报告模板） |
| [docs/test/scenario-design.md](docs/test/scenario-design.md) | 12 个必测场景 → 断言清单（F 与 E 对齐用，与人工推演一一对应） |
