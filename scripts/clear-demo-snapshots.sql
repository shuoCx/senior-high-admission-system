-- =============================================================
-- 清空演示库的「运行结果快照」三张表（对照实验页的唯一数据源）
-- 用法：mysql -uroot -p --default-character-set=utf8mb4 < scripts/clear-demo-snapshots.sql
--       或直接双击 scripts\clear-demo-snapshots.bat（会先打印现有快照再确认）
--
-- 为什么需要它：页面上的「重置演示数据」按钮（POST /api/demo/reset）只清 13 张
--      运行/基础数据表，**故意不清快照三表**——快照要跨重置保留，A 套与 B 套两次
--      运行才能放在同一个库里对照（docs/rules.md 口径 D；sql/15-migrate-run-snapshot.sql:13）。
--      代价是：测试残留的快照会一直留在「对照实验」页的下拉里，而页面默认自动选中
--      最近两条，两条内容相同就会显示「两次运行的录取结果完全一致，没有差异考生」，
--      演示前必须先清干净。
--
-- ⚠ 执行前务必先备份：scripts\backup-demo-db.bat
-- ⚠ 本脚本只对演示小库 admission_db 生效，切勿改成 15 万规模库 admission_db_large。
-- =============================================================

USE `admission_db`;

-- 快照三表故意不加外键，仍按「先子表后父表」的顺序清，语义与 reset-demo-db.sql 一致
DELETE FROM `run_snapshot_student`;
DELETE FROM `run_snapshot_plan`;
DELETE FROM `run_snapshot`;

-- 关于自增：run_snapshot.snapshot_run_id 的既定口径是「独立自增，跨重置不复用」
-- （sql/15-migrate-run-snapshot.sql:16），所以默认**不**把自增归 1，
-- 清完后新产生的快照会从 #5、#6 继续编号。
-- 演示想让编号回到「快照 #1 / #2」，用 scripts\clear-demo-snapshots.ps1 -ResetIds
-- （或手动取消下面三行注释）；这会破坏上面那条口径，仅建议在正式演示前使用。
-- ALTER TABLE `run_snapshot_student` AUTO_INCREMENT = 1;
-- ALTER TABLE `run_snapshot_plan`    AUTO_INCREMENT = 1;
-- ALTER TABLE `run_snapshot`         AUTO_INCREMENT = 1;

-- 核对：三张快照表应全部为空（rows_left 全为 0）
SELECT 'run_snapshot' AS tbl, COUNT(*) AS rows_left FROM `run_snapshot`
UNION ALL SELECT 'run_snapshot_student', COUNT(*) FROM `run_snapshot_student`
UNION ALL SELECT 'run_snapshot_plan', COUNT(*) FROM `run_snapshot_plan`;
