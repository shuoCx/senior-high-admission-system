-- =============================================================
-- 迁移脚本：新增「运行结果快照」3 张表（对照实验跨数据版本对照用）
-- =============================================================
-- 用途：
--   已建过库的机器（演示小库 admission_db / 15 万人大库 admission_db_large）
--   执行本脚本后即可使用「对照实验」页的快照对照功能。
--
-- 执行方式（演示小库）：
--   mysql -u root -p admission_db < sql/15-migrate-run-snapshot.sql
--   （大库如需启用，请自行评估磁盘占用；大库快照规模 = 15 万考生 + 计划数）
--
-- 幂等：全部 CREATE TABLE IF NOT EXISTS，重复执行安全。
-- 注意：快照表**故意不加外键**，因为快照要在基础表被重置/重导后仍然保留。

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
