-- =============================================================
-- 13 张表结构实测导出（Issue #14 验收证据）
-- 来源：MySQL 8.0.34 执行 01-schema.sql 后 mysqldump --no-data
-- 内容：13 CREATE TABLE + 25 条约束（UNIQUE / CHECK / FK）
-- 生成时间：2026-12-01 · 组员C
-- =============================================================
/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `admission_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admission_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL COMMENT '所属运行',
  `seq` bigint NOT NULL COMMENT 'run 内全局处理顺序',
  `batch` tinyint NOT NULL COMMENT '批次',
  `grad_level` tinyint NOT NULL COMMENT '梯度层级（第一批固定 0）',
  `choice_round` tinyint NOT NULL COMMENT '志愿轮次',
  `plan_id` bigint NOT NULL COMMENT '计划',
  `junior_id` varchar(16) DEFAULT NULL COMMENT '仅二批',
  `student_id` bigint NOT NULL COMMENT '考生',
  `action` tinyint NOT NULL COMMENT '1=录取 2=跳过',
  `reason` varchar(64) DEFAULT NULL COMMENT '跳过原因：名额已满/不在自招资格名单/未达计划控制线（不含低于控制线/前批已录取，见契约 §7.2.1）',
  `balance_after` smallint NOT NULL COMMENT '当时余额（决策 4）',
  `last_admitted_info` varchar(128) DEFAULT NULL COMMENT '末位考生信息（落选解释证据）',
  PRIMARY KEY (`id`),
  KEY `idx_log_run_plan_round` (`run_id`,`plan_id`,`choice_round`),
  KEY `idx_log_run_student` (`run_id`,`student_id`),
  KEY `fk_log_plan` (`plan_id`),
  KEY `fk_log_student` (`student_id`),
  CONSTRAINT `fk_log_plan` FOREIGN KEY (`plan_id`) REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_log_run` FOREIGN KEY (`run_id`) REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_log_student` FOREIGN KEY (`student_id`) REFERENCES `student` (`student_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='投档日志（逐轮）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `admission_plan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admission_plan` (
  `plan_id` bigint NOT NULL AUTO_INCREMENT COMMENT '计划编号',
  `year` smallint DEFAULT NULL COMMENT '年度',
  `high_school_id` varchar(16) NOT NULL COMMENT '高中',
  `batch` tinyint NOT NULL COMMENT '批次 1-4',
  `category` tinyint NOT NULL COMMENT '1=自主招生 2=名额分配 3=统招',
  `initial_quota` smallint NOT NULL COMMENT '初始名额（切分比例 R-C01）',
  `control_line` smallint DEFAULT NULL COMMENT '计划控制线，仅一/二批（>=L，R-B07）',
  PRIMARY KEY (`plan_id`),
  UNIQUE KEY `uk_school_batch_category` (`high_school_id`,`batch`,`category`),
  CONSTRAINT `fk_plan_school` FOREIGN KEY (`high_school_id`) REFERENCES `high_school` (`school_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='招生计划（静态定义）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `admission_qualification`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admission_qualification` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `student_id` bigint NOT NULL COMMENT '考生',
  `high_school_id` varchar(16) NOT NULL COMMENT '高中',
  `qualified` tinyint NOT NULL DEFAULT '1' COMMENT '资格状态',
  `exam_rank` smallint NOT NULL COMMENT '考核排名（校内唯一 R-F03）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_school_rank` (`high_school_id`,`exam_rank`),
  UNIQUE KEY `uk_student_school` (`student_id`,`high_school_id`),
  CONSTRAINT `fk_qual_school` FOREIGN KEY (`high_school_id`) REFERENCES `high_school` (`school_id`),
  CONSTRAINT `fk_qual_student` FOREIGN KEY (`student_id`) REFERENCES `student` (`student_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='自主招生资格';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `admission_result`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `admission_result` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL COMMENT '所属运行',
  `student_id` bigint NOT NULL COMMENT '考生',
  `plan_id` bigint NOT NULL COMMENT '录取计划',
  `batch` tinyint NOT NULL COMMENT '录取批次',
  `choice_order` tinyint NOT NULL COMMENT '录取所用志愿序号',
  `admit_seq` bigint NOT NULL COMMENT '投档顺序（全局递增）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_run_student` (`run_id`,`student_id`),
  KEY `idx_result_run_plan` (`run_id`,`plan_id`),
  KEY `fk_result_student` (`student_id`),
  KEY `fk_result_plan` (`plan_id`),
  CONSTRAINT `fk_result_plan` FOREIGN KEY (`plan_id`) REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_result_run` FOREIGN KEY (`run_id`) REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_result_student` FOREIGN KEY (`student_id`) REFERENCES `student` (`student_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='录取结果';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `application`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `application` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `year` smallint DEFAULT NULL COMMENT '年度',
  `student_id` bigint NOT NULL COMMENT '考生',
  `batch` tinyint NOT NULL COMMENT '批次',
  `choice_order` tinyint NOT NULL COMMENT '志愿序号（上限 1/3/6/6，R-D01）',
  `target_school_id` varchar(16) NOT NULL COMMENT '志愿目标（决策 3）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_student_batch_order` (`student_id`,`batch`,`choice_order`),
  UNIQUE KEY `uk_student_batch_school` (`student_id`,`batch`,`target_school_id`),
  KEY `idx_choice_target` (`target_school_id`,`batch`),
  CONSTRAINT `fk_app_school` FOREIGN KEY (`target_school_id`) REFERENCES `high_school` (`school_id`),
  CONSTRAINT `fk_app_student` FOREIGN KEY (`student_id`) REFERENCES `student` (`student_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='志愿';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `high_school`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `high_school` (
  `school_id` varchar(16) NOT NULL COMMENT '高中编号',
  `name` varchar(64) NOT NULL COMMENT '校名',
  `grade_type` tinyint DEFAULT NULL COMMENT '1=示范性(第三批) 2=非示范(第四批)',
  `recruit_batch` tinyint DEFAULT NULL COMMENT '统招接收批次 3 或 4（R-C03）',
  `year` smallint DEFAULT NULL COMMENT '年度',
  PRIMARY KEY (`school_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='高中';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `junior_school`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `junior_school` (
  `school_id` varchar(16) NOT NULL COMMENT '初中编号',
  `name` varchar(64) NOT NULL COMMENT '校名',
  `year` smallint DEFAULT NULL COMMENT '年度',
  PRIMARY KEY (`school_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='初中';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `quota_allocation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `quota_allocation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `plan_id` bigint NOT NULL COMMENT '所属二批计划',
  `junior_id` varchar(16) NOT NULL COMMENT '名额到校',
  `allocated_quota` smallint NOT NULL COMMENT '分给该初中的名额数',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_plan_junior` (`plan_id`,`junior_id`),
  KEY `fk_quota_junior` (`junior_id`),
  CONSTRAINT `fk_quota_junior` FOREIGN KEY (`junior_id`) REFERENCES `junior_school` (`school_id`),
  CONSTRAINT `fk_quota_plan` FOREIGN KEY (`plan_id`) REFERENCES `admission_plan` (`plan_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='名额分配子计划（第二批）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `run_plan_balance`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `run_plan_balance` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL COMMENT '所属运行',
  `plan_id` bigint NOT NULL COMMENT '计划',
  `junior_id` varchar(16) DEFAULT NULL COMMENT '仅二批子计划使用',
  `uk_junior` varchar(16) GENERATED ALWAYS AS (coalesce(`junior_id`,_utf8mb4'')) VIRTUAL COMMENT 'NULL 合并列，支撑唯一索引覆盖全批次',
  `initial_quota` smallint NOT NULL COMMENT '初始名额（运行开始时快照）',
  `transferred_in` smallint NOT NULL DEFAULT '0' COMMENT '转入数（仅三批，R-H06）',
  `transferred_out` smallint NOT NULL DEFAULT '0' COMMENT '转出数（一/二批结转走的名额，R-L04 守恒式含此项）',
  `admitted_count` smallint NOT NULL DEFAULT '0' COMMENT '已录取数',
  `remaining` smallint NOT NULL COMMENT '计划余额',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_balance_row` (`run_id`,`plan_id`,`uk_junior`),
  KEY `idx_balance_run` (`run_id`),
  KEY `fk_balance_plan` (`plan_id`),
  KEY `fk_balance_junior` (`junior_id`),
  CONSTRAINT `fk_balance_junior` FOREIGN KEY (`junior_id`) REFERENCES `junior_school` (`school_id`),
  CONSTRAINT `fk_balance_plan` FOREIGN KEY (`plan_id`) REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_balance_run` FOREIGN KEY (`run_id`) REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `chk_consistency` CHECK ((`remaining` = (((`initial_quota` + `transferred_in`) - `transferred_out`) - `admitted_count`))),
  CONSTRAINT `chk_no_over` CHECK ((`admitted_count` <= (`initial_quota` + `transferred_in`))),
  CONSTRAINT `chk_remaining_nonneg` CHECK ((`remaining` >= 0))
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='计划余额（按运行隔离）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `simulation_run`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `simulation_run` (
  `run_id` bigint NOT NULL AUTO_INCREMENT COMMENT '运行标识',
  `run_no` varchar(32) DEFAULT NULL COMMENT '运行编号（业务可读）',
  `params_json` json DEFAULT NULL COMMENT '规则参数 G1 / Delta / L（随 run 存档，R-J01）',
  `data_version` int DEFAULT NULL COMMENT '输入数据版本快照（R-J02：输入不得静默修改）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '1=进行中 2=完成 3=失败',
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`run_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模拟运行';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `student`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `student` (
  `student_id` bigint NOT NULL AUTO_INCREMENT COMMENT '考生编号',
  `name` varchar(32) NOT NULL COMMENT '虚构姓名',
  `junior_id` varchar(16) DEFAULT NULL COMMENT '所属初中',
  `total_score` smallint unsigned NOT NULL COMMENT '中考总分＝投档分（R-A03）',
  `tie_rank` smallint NOT NULL COMMENT '同分序号，数值越小优先',
  PRIMARY KEY (`student_id`),
  UNIQUE KEY `uk_score_tie` (`total_score`,`tie_rank`),
  KEY `idx_student_junior` (`junior_id`),
  CONSTRAINT `fk_student_junior` FOREIGN KEY (`junior_id`) REFERENCES `junior_school` (`school_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考生';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `transfer_detail`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `transfer_detail` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `transfer_id` bigint NOT NULL COMMENT '结转流水',
  `plan_id` bigint DEFAULT NULL COMMENT '名额行编号（二批余额行定位用；NULL 表示余额行落在父计划上）',
  `junior_id` varchar(16) NOT NULL COMMENT '初中',
  `amount` smallint NOT NULL COMMENT '该初中剩余名额（汇总证据链）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_transfer_junior` (`transfer_id`,`junior_id`),
  KEY `fk_detail_junior` (`junior_id`),
  CONSTRAINT `fk_detail_junior` FOREIGN KEY (`junior_id`) REFERENCES `junior_school` (`school_id`),
  CONSTRAINT `fk_detail_transfer` FOREIGN KEY (`transfer_id`) REFERENCES `transfer_log` (`transfer_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结转明细（仅二批，按初中）';
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `transfer_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `transfer_log` (
  `transfer_id` bigint NOT NULL AUTO_INCREMENT COMMENT '结转流水',
  `run_id` bigint NOT NULL COMMENT '所属运行',
  `from_plan_id` bigint NOT NULL COMMENT '来源：一/二批计划',
  `to_plan_id` bigint NOT NULL COMMENT '去向：本校三批统招（R-H02/H03）',
  `amount` smallint NOT NULL COMMENT '结转名额数',
  PRIMARY KEY (`transfer_id`),
  UNIQUE KEY `uk_transfer_once` (`run_id`,`from_plan_id`),
  KEY `fk_transfer_from` (`from_plan_id`),
  KEY `fk_transfer_to` (`to_plan_id`),
  CONSTRAINT `fk_transfer_from` FOREIGN KEY (`from_plan_id`) REFERENCES `admission_plan` (`plan_id`),
  CONSTRAINT `fk_transfer_run` FOREIGN KEY (`run_id`) REFERENCES `simulation_run` (`run_id`),
  CONSTRAINT `fk_transfer_to` FOREIGN KEY (`to_plan_id`) REFERENCES `admission_plan` (`plan_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结转流水';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

