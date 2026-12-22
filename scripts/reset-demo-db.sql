-- =============================================================
-- 演示库重置（纯 SQL 版本，接口不可用时的应急手段）
-- 用法：mysql -uroot -p < scripts/reset-demo-db.sql
-- 优先使用页面上的「重置演示数据」按钮（POST /api/demo/reset），
--      本脚本仅用于后端没起来、或需要在命令行里清库的场合。
--
-- ⚠ 执行前务必先备份：scripts\backup-demo-db.bat
-- ⚠ 本脚本只对演示小库 admission_db 生效，请勿改成 15 万规模库 admission_db_large。
-- =============================================================

USE `admission_db`;

-- 一、清空运行相关表（先子表后父表，满足外键约束）
DELETE FROM `transfer_detail`;
DELETE FROM `transfer_log`;
DELETE FROM `admission_log`;
DELETE FROM `admission_result`;
DELETE FROM `run_plan_balance`;
DELETE FROM `simulation_run`;

-- 二、清空静态基础数据
DELETE FROM `application`;
DELETE FROM `admission_qualification`;
DELETE FROM `quota_allocation`;
DELETE FROM `admission_plan`;
DELETE FROM `student`;
DELETE FROM `high_school`;
DELETE FROM `junior_school`;

-- 三、自增序列归 1（保证重新导入后 plan_id / student_id 与原始演示数据一致）
ALTER TABLE `transfer_detail` AUTO_INCREMENT = 1;
ALTER TABLE `transfer_log` AUTO_INCREMENT = 1;
ALTER TABLE `admission_log` AUTO_INCREMENT = 1;
ALTER TABLE `admission_result` AUTO_INCREMENT = 1;
ALTER TABLE `run_plan_balance` AUTO_INCREMENT = 1;
ALTER TABLE `simulation_run` AUTO_INCREMENT = 1;
ALTER TABLE `application` AUTO_INCREMENT = 1;
ALTER TABLE `admission_qualification` AUTO_INCREMENT = 1;
ALTER TABLE `quota_allocation` AUTO_INCREMENT = 1;
ALTER TABLE `admission_plan` AUTO_INCREMENT = 1;
ALTER TABLE `student` AUTO_INCREMENT = 1;

-- 四、核对：13 张表应全部为空
SELECT 'junior_school' AS tbl, COUNT(*) AS rows_left FROM `junior_school`
UNION ALL SELECT 'high_school', COUNT(*) FROM `high_school`
UNION ALL SELECT 'student', COUNT(*) FROM `student`
UNION ALL SELECT 'admission_plan', COUNT(*) FROM `admission_plan`
UNION ALL SELECT 'quota_allocation', COUNT(*) FROM `quota_allocation`
UNION ALL SELECT 'admission_qualification', COUNT(*) FROM `admission_qualification`
UNION ALL SELECT 'application', COUNT(*) FROM `application`
UNION ALL SELECT 'simulation_run', COUNT(*) FROM `simulation_run`
UNION ALL SELECT 'run_plan_balance', COUNT(*) FROM `run_plan_balance`
UNION ALL SELECT 'admission_result', COUNT(*) FROM `admission_result`
UNION ALL SELECT 'admission_log', COUNT(*) FROM `admission_log`
UNION ALL SELECT 'transfer_log', COUNT(*) FROM `transfer_log`
UNION ALL SELECT 'transfer_detail', COUNT(*) FROM `transfer_detail`;
