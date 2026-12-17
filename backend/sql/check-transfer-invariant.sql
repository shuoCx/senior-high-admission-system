-- =============================================================
-- check-transfer-invariant.sql · 结转流水与幂等复核脚本（可复用）
-- 对应 issue #27 [W15][C] 结转流水与幂等实测 —— 产物 2/3
-- 作者：C（freewcx）
--
-- 【表名说明】issue 文字写的是 transfer_batch，但本库真实表名为 transfer_log
--   （见 01-schema.sql 4.2；StateWriterImpl.doTransfer 写入的就是 transfer_log），
--   本脚本一律使用真实表名 transfer_log，直接执行不会报 "table not found"。
--
-- 【用途】一次真实 run 跑完后，核对：
--   1) 同一 (run_id, from_plan_id) 的结转流水只有 1 行（R-H08 幂等：重复执行不加额、不重复插行）
--   2) transfer_detail 明细行数与二批流水对应，金额汇总 = 流水金额（R-H03 证据链）
--   3) 去向计划 transferred_in = 该 run 结转流水按 to_plan_id 的合计（R-H06）
--   4) 逐行守恒 initial + transferred - admitted = remaining（R-L04）
--   5) 结转后余额非负（R-L02）
--
-- 【用法】（先设置 @run_id 再 source，留空则取 simulation_run 中最大的 run_id）
--   mysql --default-character-set=utf8mb4 -uroot -p admission_db \
--     -e "SET @run_id=1; source backend/sql/check-transfer-invariant.sql"
--   或进入 mysql 后：
--     SET @run_id = 1;
--     SOURCE backend/sql/check-transfer-invariant.sql;
--
-- 【判定】每个 SELECT 返回单行 PASS/FAIL 与 evidence：
--   violations = 0 即通过；> 0 时 evidence 列出违规明细。
-- =============================================================

SET NAMES utf8mb4;
USE admission_db;

-- 未指定 run_id 时，自动取当前最大 run（便于答辩现场直接跑）
SET @run_id := IFNULL(@run_id, (SELECT MAX(run_id) FROM simulation_run));
SELECT CONCAT('复核目标 run_id = ', IFNULL(@run_id, '(无 run 数据)')) AS scope;

-- -------------------------------------------------------------
-- 检查 1：R-H08 幂等 —— 每个来源计划最多 1 条结转流水
-- -------------------------------------------------------------
SELECT 'R-H08 结转幂等：每个 (run,from_plan) 仅 1 条流水' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('from_plan=', from_plan_id, ' 行数=', cnt) SEPARATOR '; '), '-') AS evidence
FROM (
    SELECT from_plan_id, COUNT(*) AS cnt
    FROM transfer_log
    WHERE run_id = @run_id
    GROUP BY from_plan_id
    HAVING COUNT(*) > 1
) AS dup;

-- -------------------------------------------------------------
-- 检查 2：R-H03 二批结转明细汇总 = 流水金额（仅对有明细的二批流水）
-- -------------------------------------------------------------
SELECT 'R-H03 结转明细金额 = 流水金额（按 transfer_id）' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('transfer_id=', tid, ' 流水=', amt, ' 明细合计=', dsum) SEPARATOR '; '), '-') AS evidence
FROM (
    SELECT tl.transfer_id AS tid, tl.amount AS amt, SUM(td.amount) AS dsum
    FROM transfer_log tl
    JOIN transfer_detail td ON td.transfer_id = tl.transfer_id
    WHERE tl.run_id = @run_id
    GROUP BY tl.transfer_id, tl.amount
    HAVING SUM(td.amount) <> tl.amount
) AS dsum_bad;

-- -------------------------------------------------------------
-- 检查 3：R-H06 去向计划转入数 = 结转流水按 to_plan_id 的合计
-- -------------------------------------------------------------
SELECT 'R-H06 去向计划 transferred_in = 流水金额合计' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('to_plan=', plan_id, ' 余额表=', tin, ' 流水合计=', amt) SEPARATOR '; '), '-') AS evidence
FROM (
    SELECT b.plan_id, b.transferred_in AS tin, IFNULL(SUM(tl.amount), 0) AS amt
    FROM run_plan_balance b
    LEFT JOIN transfer_log tl ON tl.to_plan_id = b.plan_id AND tl.run_id = @run_id
    WHERE b.run_id = @run_id AND b.junior_id IS NULL
    GROUP BY b.plan_id, b.transferred_in
    HAVING b.transferred_in <> IFNULL(SUM(tl.amount), 0)
) AS tin_bad;

-- -------------------------------------------------------------
-- 检查 4：R-L04 逐行守恒 initial + transferred - admitted = remaining
-- -------------------------------------------------------------
SELECT 'R-L04 逐行守恒 initial+transferred-admitted=remaining' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('plan=', plan_id,
              ' junior=', IFNULL(junior_id, '-'),
              ' 期望=', (initial_quota + transferred_in - admitted_count),
              ' 实际=', remaining) SEPARATOR '; '), '-') AS evidence
FROM run_plan_balance
WHERE run_id = @run_id
  AND COALESCE(remaining, -1) <> (initial_quota + transferred_in - admitted_count);

-- -------------------------------------------------------------
-- 检查 5：R-L02 结转后余额非负、不超额
-- -------------------------------------------------------------
SELECT 'R-L02 余额非负且已录不超有效名额' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('plan=', plan_id, ' junior=', IFNULL(junior_id, '-'),
              ' remaining=', remaining, ' admitted=', admitted_count) SEPARATOR '; '), '-') AS evidence
FROM run_plan_balance
WHERE run_id = @run_id
  AND (remaining < 0 OR admitted_count > initial_quota + transferred_in);

-- -------------------------------------------------------------
-- 流水体量统计（贴 issue 的"行数"证据）
-- -------------------------------------------------------------
SELECT '本 run 结转流水统计' AS check_item,
       (SELECT COUNT(*) FROM transfer_log WHERE run_id = @run_id) AS transfer_log_rows,
       (SELECT COUNT(*) FROM transfer_detail td
          JOIN transfer_log tl ON tl.transfer_id = td.transfer_id
         WHERE tl.run_id = @run_id) AS transfer_detail_rows;
