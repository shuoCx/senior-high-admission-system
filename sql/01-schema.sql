-- =============================================================
-- 简化广州中考公办高中录取模拟系统 · 建库与建表脚本
-- 01-schema.sql · 组员C（落库与数据一致性）
-- 依据: docs/database/database-design.md v1.0（13 张表）
-- 要求: MySQL 8.0.16+（CHECK 约束强制执行，本机 8.0.34 满足）
-- 执行: mysql -uroot -p < sql/01-schema.sql
-- =============================================================

CREATE DATABASE IF NOT EXISTS `admission_db`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;

USE `admission_db`;

-- =============================================================
-- 一、静态基础数据（7 张，录入后基本不变）
-- =============================================================

-- 2.1 初中
CREATE TABLE IF NOT EXISTS `junior_school` (
  `school_id` VARCHAR(16) NOT NULL COMMENT '初中编号',
  `name`      VARCHAR(64) NOT NULL COMMENT '校名',
  `year`      SMALLINT     NULL COMMENT '年度',
  PRIMARY KEY (`school_id`)
) ENGINE=InnoDB COMMENT='初中';

-- 2.2 高中
CREATE TABLE IF NOT EXISTS `high_school` (
  `school_id`     VARCHAR(16) NOT NULL COMMENT '高中编号',
  `name`          VARCHAR(64) NOT NULL COMMENT '校名',
  `grade_type`    TINYINT     NULL COMMENT '1=示范性(第三批) 2=非示范(第四批)',
  `recruit_batch` TINYINT     NULL COMMENT '统招接收批次 3 或 4（R-C03）',
  `year`          SMALLINT     NULL COMMENT '年度',
  PRIMARY KEY (`school_id`)
) ENGINE=InnoDB COMMENT='高中';

-- 2.3 考生
-- 说明：录取状态不放本表（按 run 隔离，统一由 admission_result 维护，
--       分工文档旧描述"学生表三列冗余"已由 database-design.md v1.0 取代）
CREATE TABLE IF NOT EXISTS `student` (
  `student_id`  BIGINT            NOT NULL AUTO_INCREMENT COMMENT '考生编号',
  `name`        VARCHAR(32)       NOT NULL COMMENT '虚构姓名',
  `junior_id`   VARCHAR(16)       NULL COMMENT '所属初中',
  `total_score` SMALLINT UNSIGNED NOT NULL COMMENT '中考总分＝投档分（R-A03）',
  `tie_rank`    SMALLINT          NOT NULL COMMENT '同分序号，数值越小优先',
  PRIMARY KEY (`student_id`),
  UNIQUE KEY `uk_score_tie` (`total_score`, `tie_rank`),
  KEY `idx_student_junior` (`junior_id`),
  CONSTRAINT `fk_student_junior` FOREIGN KEY (`junior_id`)
    REFERENCES `junior_school` (`school_id`)
) ENGINE=InnoDB COMMENT='考生';

-- 2.4 招生计划（静态定义；余额不放本表，见 run_plan_balance）
CREATE TABLE IF NOT EXISTS `admission_plan` (
  `plan_id`        BIGINT    NOT NULL AUTO_INCREMENT COMMENT '计划编号',
  `year`           SMALLINT   NULL COMMENT '年度',
  `high_school_id` VARCHAR(16) NOT NULL COMMENT '高中',
  `batch`          TINYINT    NOT NULL COMMENT '批次 1-4',
  `category`       TINYINT    NOT NULL COMMENT '1=自主招生 2=名额分配 3=统招',
  `initial_quota`  SMALLINT   NOT NULL COMMENT '初始名额（切分比例 R-C01）',
  `control_line`   SMALLINT   NULL COMMENT '计划控制线，仅一/二批（>=L，R-B07）',
  PRIMARY KEY (`plan_id`),
  UNIQUE KEY `uk_school_batch_category` (`high_school_id`, `batch`, `category`),
  CONSTRAINT `fk_plan_school` FOREIGN KEY (`high_school_id`)
    REFERENCES `high_school` (`school_id`)
) ENGINE=InnoDB COMMENT='招生计划（静态定义）';

-- 2.5 名额分配子计划（第二批"高中×初中"二维本体，R-G03）
CREATE TABLE IF NOT EXISTS `quota_allocation` (
  `id`              BIGINT      NOT NULL AUTO_INCREMENT,
  `plan_id`         BIGINT      NOT NULL COMMENT '所属二批计划',
  `junior_id`       VARCHAR(16) NOT NULL COMMENT '名额到校',
  `allocated_quota` SMALLINT    NOT NULL COMMENT '分给该初中的名额数',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_plan_junior` (`plan_id`, `junior_id`),
  CONSTRAINT `fk_quota_plan` FOREIGN KEY (`plan_id`)
    REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_quota_junior` FOREIGN KEY (`junior_id`)
    REFERENCES `junior_school` (`school_id`)
) ENGINE=InnoDB COMMENT='名额分配子计划（第二批）';

-- 2.6 自主招生资格
CREATE TABLE IF NOT EXISTS `admission_qualification` (
  `id`             BIGINT      NOT NULL AUTO_INCREMENT,
  `student_id`     BIGINT      NOT NULL COMMENT '考生',
  `high_school_id` VARCHAR(16) NOT NULL COMMENT '高中',
  `qualified`      TINYINT     NOT NULL DEFAULT 1 COMMENT '资格状态',
  `exam_rank`      SMALLINT    NOT NULL COMMENT '考核排名（校内唯一 R-F03）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_school_rank` (`high_school_id`, `exam_rank`),
  UNIQUE KEY `uk_student_school` (`student_id`, `high_school_id`),
  CONSTRAINT `fk_qual_student` FOREIGN KEY (`student_id`)
    REFERENCES `student` (`student_id`),
  CONSTRAINT `fk_qual_school` FOREIGN KEY (`high_school_id`)
    REFERENCES `high_school` (`school_id`)
) ENGINE=InnoDB COMMENT='自主招生资格';

-- 2.7 志愿（决策 3：指向"批次+高中"，不存 plan_id）
CREATE TABLE IF NOT EXISTS `application` (
  `id`               BIGINT      NOT NULL AUTO_INCREMENT,
  `year`             SMALLINT     NULL COMMENT '年度',
  `student_id`       BIGINT      NOT NULL COMMENT '考生',
  `batch`            TINYINT     NOT NULL COMMENT '批次',
  `choice_order`     TINYINT     NOT NULL COMMENT '志愿序号（上限 1/3/6/6，R-D01）',
  `target_school_id` VARCHAR(16) NOT NULL COMMENT '志愿目标（决策 3）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_batch_order` (`student_id`, `batch`, `choice_order`),
  UNIQUE KEY `uk_student_batch_school` (`student_id`, `batch`, `target_school_id`),
  KEY `idx_choice_target` (`target_school_id`, `batch`),
  CONSTRAINT `fk_app_student` FOREIGN KEY (`student_id`)
    REFERENCES `student` (`student_id`),
  CONSTRAINT `fk_app_school` FOREIGN KEY (`target_school_id`)
    REFERENCES `high_school` (`school_id`)
) ENGINE=InnoDB COMMENT='志愿';

-- =============================================================
-- 二、运行与状态（3 张，按 run 隔离）
-- =============================================================

-- 3.1 模拟运行
CREATE TABLE IF NOT EXISTS `simulation_run` (
  `run_id`       BIGINT      NOT NULL AUTO_INCREMENT COMMENT '运行标识',
  `run_no`       VARCHAR(32) NULL COMMENT '运行编号（业务可读）',
  `params_json`  JSON        NULL COMMENT '规则参数 G1 / Delta / L（随 run 存档，R-J01）',
  `data_version` INT         NULL COMMENT '输入数据版本快照（R-J02：输入不得静默修改）',
  `status`       TINYINT     NOT NULL DEFAULT 1 COMMENT '1=进行中 2=完成 3=失败',
  `created_at`   DATETIME    NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`run_id`)
) ENGINE=InnoDB COMMENT='模拟运行';

-- 3.2 计划余额（按运行隔离；提示文件五张分批余额表统一为本表）
-- uk_junior 生成列：MySQL 唯一索引对 NULL 不生效，用 COALESCE 合并空值，
--                   使 (run_id, plan_id, uk_junior) 覆盖一/三/四批 junior_id=NULL 的行
CREATE TABLE IF NOT EXISTS `run_plan_balance` (
  `id`             BIGINT      NOT NULL AUTO_INCREMENT,
  `run_id`         BIGINT      NOT NULL COMMENT '所属运行',
  `plan_id`        BIGINT      NOT NULL COMMENT '计划',
  `junior_id`      VARCHAR(16) NULL COMMENT '仅二批子计划使用',
  `uk_junior`      VARCHAR(16) GENERATED ALWAYS AS (COALESCE(`junior_id`, '')) VIRTUAL
                              COMMENT 'NULL 合并列，支撑唯一索引覆盖全批次',
  `initial_quota`  SMALLINT    NOT NULL COMMENT '初始名额（运行开始时快照）',
  `transferred_in` SMALLINT    NOT NULL DEFAULT 0 COMMENT '转入数（仅三批，R-H06）',
  `transferred_out` SMALLINT   NOT NULL DEFAULT 0 COMMENT '转出数（一/二批结转走的名额，R-L04 守恒式含此项）',
  `admitted_count` SMALLINT    NOT NULL DEFAULT 0 COMMENT '已录取数',
  `remaining`      SMALLINT    NOT NULL COMMENT '计划余额',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_balance_row` (`run_id`, `plan_id`, `uk_junior`),
  KEY `idx_balance_run` (`run_id`),
  CONSTRAINT `chk_consistency` CHECK
    (`remaining` = `initial_quota` + `transferred_in` - `transferred_out` - `admitted_count`),
  CONSTRAINT `chk_no_over` CHECK
    (`admitted_count` <= `initial_quota` + `transferred_in`),
  CONSTRAINT `chk_remaining_nonneg` CHECK (`remaining` >= 0),
  CONSTRAINT `fk_balance_run` FOREIGN KEY (`run_id`)
    REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_balance_plan` FOREIGN KEY (`plan_id`)
    REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_balance_junior` FOREIGN KEY (`junior_id`)
    REFERENCES `junior_school` (`school_id`)
) ENGINE=InnoDB COMMENT='计划余额（按运行隔离）';

-- 3.3 录取结果（UNIQUE(run_id, student_id) 数据库层兜底 R-L01 一票否决红线）
CREATE TABLE IF NOT EXISTS `admission_result` (
  `id`           BIGINT  NOT NULL AUTO_INCREMENT,
  `run_id`       BIGINT  NOT NULL COMMENT '所属运行',
  `student_id`   BIGINT  NOT NULL COMMENT '考生',
  `plan_id`      BIGINT  NOT NULL COMMENT '录取计划',
  `batch`        TINYINT NOT NULL COMMENT '录取批次',
  `choice_order` TINYINT NOT NULL COMMENT '录取所用志愿序号',
  `admit_seq`    BIGINT  NOT NULL COMMENT '投档顺序（全局递增）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_run_student` (`run_id`, `student_id`),
  KEY `idx_result_run_plan` (`run_id`, `plan_id`),
  CONSTRAINT `fk_result_run` FOREIGN KEY (`run_id`)
    REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_result_student` FOREIGN KEY (`student_id`)
    REFERENCES `student` (`student_id`),
  CONSTRAINT `fk_result_plan` FOREIGN KEY (`plan_id`)
    REFERENCES `admission_plan` (`plan_id`)
) ENGINE=InnoDB COMMENT='录取结果';

-- =============================================================
-- 三、日志与结转（3 张，审计与解释依据）
-- =============================================================

-- 4.1 投档日志（逐轮；落选四类解释的唯一数据源，决策 4）
-- last_admitted_info 为落地新增列：承接契约 SkipCmd.lastAdmittedInfo
-- （末位考生信息），database-design.md v1.0 未含此列，已在文档中注明变更
CREATE TABLE IF NOT EXISTS `admission_log` (
  `id`                 BIGINT      NOT NULL AUTO_INCREMENT,
  `run_id`             BIGINT      NOT NULL COMMENT '所属运行',
  `seq`                BIGINT      NOT NULL COMMENT 'run 内全局处理顺序',
  `batch`              TINYINT     NOT NULL COMMENT '批次',
  `grad_level`         TINYINT     NOT NULL COMMENT '梯度层级（第一批固定 0）',
  `choice_round`       TINYINT     NOT NULL COMMENT '志愿轮次',
  `plan_id`            BIGINT      NOT NULL COMMENT '计划',
  `junior_id`          VARCHAR(16) NULL COMMENT '仅二批',
  `student_id`         BIGINT      NOT NULL COMMENT '考生',
  `action`             TINYINT     NOT NULL COMMENT '1=录取 2=跳过',
  `reason`             VARCHAR(64) NULL COMMENT '跳过原因：名额已满/不在自招资格名单/未达计划控制线（不含低于控制线/前批已录取，见契约 §7.2.1）',
  `balance_after`      SMALLINT    NOT NULL COMMENT '当时余额（决策 4）',
  `last_admitted_info` VARCHAR(128) NULL COMMENT '末位考生信息（落选解释证据）',
  PRIMARY KEY (`id`),
  KEY `idx_log_run_plan_round` (`run_id`, `plan_id`, `choice_round`),
  KEY `idx_log_run_student` (`run_id`, `student_id`),
  CONSTRAINT `fk_log_run` FOREIGN KEY (`run_id`)
    REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_log_plan` FOREIGN KEY (`plan_id`)
    REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_log_student` FOREIGN KEY (`student_id`)
    REFERENCES `student` (`student_id`)
) ENGINE=InnoDB COMMENT='投档日志（逐轮）';

-- 4.2 结转流水（主表；UNIQUE(run_id, from_plan_id) 数据库层兜底 R-H08 幂等）
CREATE TABLE IF NOT EXISTS `transfer_log` (
  `transfer_id`  BIGINT NOT NULL AUTO_INCREMENT COMMENT '结转流水',
  `run_id`       BIGINT NOT NULL COMMENT '所属运行',
  `from_plan_id` BIGINT NOT NULL COMMENT '来源：一/二批计划',
  `to_plan_id`   BIGINT NOT NULL COMMENT '去向：本校三批统招（R-H02/H03）',
  `amount`       SMALLINT NOT NULL COMMENT '结转名额数',
  PRIMARY KEY (`transfer_id`),
  UNIQUE KEY `uk_transfer_once` (`run_id`, `from_plan_id`),
  CONSTRAINT `fk_transfer_run` FOREIGN KEY (`run_id`)
    REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_transfer_from` FOREIGN KEY (`from_plan_id`)
    REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_transfer_to` FOREIGN KEY (`to_plan_id`)
    REFERENCES `admission_plan` (`plan_id`)
) ENGINE=InnoDB COMMENT='结转流水';

-- 4.3 结转明细（仅二批，按初中；汇总证据链 R-H03）
CREATE TABLE IF NOT EXISTS `transfer_detail` (
  `id`          BIGINT      NOT NULL AUTO_INCREMENT,
  `transfer_id` BIGINT      NOT NULL COMMENT '结转流水',
  `plan_id`     BIGINT      NULL COMMENT '名额行编号（二批余额行定位用；NULL 表示余额行落在父计划上）',
  `junior_id`   VARCHAR(16) NOT NULL COMMENT '初中',
  `amount`      SMALLINT    NOT NULL COMMENT '该初中剩余名额（汇总证据链）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_transfer_junior` (`transfer_id`, `junior_id`),
  CONSTRAINT `fk_detail_transfer` FOREIGN KEY (`transfer_id`)
    REFERENCES `transfer_log` (`transfer_id`),
  CONSTRAINT `fk_detail_junior` FOREIGN KEY (`junior_id`)
    REFERENCES `junior_school` (`school_id`)
) ENGINE=InnoDB COMMENT='结转明细（仅二批，按初中）';

-- =============================================================
-- 四、运行结果快照（3 张，跨数据版本的对照依据）
-- =============================================================
--
-- 为什么需要这三张表：
--   「对照实验」要能比较**两次不同数据版本**的运行（A 套 vs B 套），
--   而演示库的重置（DemoDataResetService）会删掉 simulation_run 及其结果表，
--   于是先跑的那次运行在库里立刻消失，GET /api/runs/{idA}/compare/{idB} 无从比较。
--   运行结束那一刻把「每名考生的去向 + 每个计划的余额」固化成快照，
--   快照不随重置删除，就成了跨数据版本对照的唯一依据。
--
-- 口径要点：
--   1. 快照有自己的自增主键 snapshot_run_id，**不与 simulation_run.run_id 复用**
--      （重置会把 run_id 归 1，run_no 也会重复，快照必须独立编号才能长期区分）；
--   2. 快照表**故意不加外键**指向 simulation_run / student / admission_plan：
--      它们会被重置删除，加了外键快照就跟着一起没了；
--   3. 快照里存的是**当时的**姓名、分数、学校名与未录取原因（不依赖当前基础表），
--      所以重置重导之后，旧快照展示的仍然是旧一版数据。

-- 5.1 运行快照（头：一次运行 = 一条快照）
CREATE TABLE IF NOT EXISTS `run_snapshot` (
  `snapshot_run_id`   BIGINT      NOT NULL AUTO_INCREMENT COMMENT '快照运行标识（独立自增，跨重置不复用）',
  `run_id`            BIGINT      NOT NULL COMMENT '当时的 simulation_run.run_id（仅作追溯，重置后会复用）',
  `run_no`            VARCHAR(32) NULL COMMENT '当时的运行编号（同样可能因重置而重复）',
  `data_version`      INT         NOT NULL DEFAULT 1 COMMENT '输入数据版本（R-J02）',
  `params_json`       JSON        NULL COMMENT '规则参数 G1 / Delta / L',
  `admitted_count`    SMALLINT    NOT NULL DEFAULT 0 COMMENT '录取人数',
  `unadmitted_count`  SMALLINT    NOT NULL DEFAULT 0 COMMENT '未录取人数',
  `data_label`        VARCHAR(64) NULL COMMENT '数据版本标签（如 A 套 / B 套；手动运行为空）',
  `captured_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '快照时间',
  PRIMARY KEY (`snapshot_run_id`),
  KEY `idx_snapshot_run` (`run_id`),
  KEY `idx_snapshot_captured` (`captured_at`)
) ENGINE=InnoDB COMMENT='运行结果快照（头）';

-- 5.2 运行快照（考生级：每名考生一行）
CREATE TABLE IF NOT EXISTS `run_snapshot_student` (
  `id`                BIGINT      NOT NULL AUTO_INCREMENT,
  `snapshot_run_id`   BIGINT      NOT NULL COMMENT '所属快照',
  `student_id`        BIGINT      NOT NULL COMMENT '考生编号（当时）',
  `student_name`      VARCHAR(64) NOT NULL COMMENT '考生姓名（当时）',
  `score`             INT         NULL COMMENT '中考总分（当时）',
  `tie_rank`          INT         NULL COMMENT '同分序号（当时）',
  `admitted`          TINYINT     NOT NULL DEFAULT 0 COMMENT '是否被录取',
  `school_name`       VARCHAR(64) NULL COMMENT '录取高中校名（当时）',
  `batch`             TINYINT     NULL COMMENT '录取批次',
  `choice_order`      TINYINT     NULL COMMENT '录取所用志愿序号',
  `unadmitted_reason` VARCHAR(255) NULL COMMENT '未录取原因（快照时即固定，不依赖后续日志）',
  PRIMARY KEY (`id`),
  KEY `idx_snap_student_run` (`snapshot_run_id`, `student_id`)
) ENGINE=InnoDB COMMENT='运行结果快照（考生级）';

-- 5.3 运行快照（计划级：每个计划一行）
CREATE TABLE IF NOT EXISTS `run_snapshot_plan` (
  `id`              BIGINT   NOT NULL AUTO_INCREMENT,
  `snapshot_run_id` BIGINT   NOT NULL COMMENT '所属快照',
  `plan_id`         BIGINT   NOT NULL COMMENT '计划编号（当时）',
  `school_name`     VARCHAR(64) NULL COMMENT '高中校名（当时）',
  `batch`           TINYINT  NULL COMMENT '批次',
  `admitted_count`  SMALLINT NOT NULL DEFAULT 0 COMMENT '已录取数',
  `remaining`       SMALLINT NOT NULL DEFAULT 0 COMMENT '剩余名额',
  PRIMARY KEY (`id`),
  KEY `idx_snap_plan_run` (`snapshot_run_id`, `plan_id`)
) ENGINE=InnoDB COMMENT='运行结果快照（计划级）';
