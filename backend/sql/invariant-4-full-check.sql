-- =============================================================
-- invariant-4-full-check.sql · 不变量④（名额守恒）全量复核脚本
-- 对应 issue #54 [W16][C] 一致性复核（不变量④全量跑）—— 产物 1/3
-- 作者：C（freewcx）
--
-- 【守恒口径】按项目真实实现（StateWriterImpl / SystemInvariants / docs/test/README.md）：
--   结转只更新「去向计划」的 transferred_in 与 remaining，来源计划余额保持历史值不动，
--   转出量记在 transfer_log 流水里（R-H07 证据链）。因此逐行守恒式是：
--       initial_quota + transferred_in - admitted_count = remaining
--   注意：issue 文字里"初始+转入−转出=已录+剩余"是总量视角的表述，
--   落库逐行核对时"转出"体现在来源计划不减、去向计划转入，请勿在来源行再减一次，
--   否则会把正常数据误报为异常。
--
-- 【三层交叉对账】不只对余额表，还要和逐轮日志、结转明细对账：
--   层 1  run_plan_balance：逐行守恒、非负、不超额
--   层 2  run_plan_balance ↔ admission_log：admitted_count = 该计划录取日志条数（action=1）
--   层 3  run_plan_balance ↔ transfer_detail ↔ transfer_log：
--         transferred_in = 去向流水合计；二批流水明细金额汇总 = 流水金额
--
-- 【用法】
--   SET @run_id = <run_id>;   -- 留空 = 全量所有 run（全量复核用）
--   SOURCE backend/sql/invariant-4-full-check.sql;
--   或命令行：
--   mysql --default-character-set=utf8mb4 -uroot -p admission_db \
--     -e "SET @run_id=0; source backend/sql/invariant-4-full-check.sql"
--   @run_id = 0 表示全量（不加 WHERE 过滤）。
--
-- 【首轮 / 末轮】首次跑会输出异常明细（如有）；修复后重跑应全部 0 行。
--   两段输出分别截图贴 issue，形成"异常→清零"对比证据。
-- =============================================================

SET NAMES utf8mb4;
USE admission_db;
SET @run_id := IFNULL(@run_id, 0);
SELECT CONCAT('复核范围：', IF(@run_id = 0, '全量所有 run', CONCAT('run_id = ', @run_id))) AS scope;

-- =============================================================
-- 层 1：run_plan_balance 逐行守恒（R-L04 / R-L02）
-- 期望输出 violations = 0
-- =============================================================
SELECT 'L1 逐行守恒(initial+transferred-admitted=remaining)' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('run=', run_id, ' plan=', plan_id,
              ' junior=', IFNULL(junior_id, '-'),
              ' 期望=', (initial_quota + transferred_in - admitted_count),
              ' 实际=', remaining) SEPARATOR ' | '), '-') AS evidence
FROM run_plan_balance
WHERE (@run_id = 0 OR run_id = @run_id)
  AND (COALESCE(remaining, -1) <> (initial_quota + transferred_in - admitted_count)
       OR remaining < 0
       OR admitted_count > initial_quota + transferred_in);

-- =============================================================
-- 层 2：余额表 admitted_count ↔ 录取日志条数（R-L05 / 决策4 证据链）
-- 每个 (run, plan, junior) 的 admitted_count = admission_log 中 action=1 的条数
-- =============================================================
SELECT 'L2 admitted_count = 该计划录取日志条数(action=1)' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('run=', b.run_id, ' plan=', b.plan_id,
              ' junior=', IFNULL(b.junior_id, '-'),
              ' 余额表已录=', b.admitted_count, ' 日志录取=', IFNULL(a.admits, 0)) SEPARATOR ' | '), '-') AS evidence
FROM run_plan_balance b
LEFT JOIN (
    SELECT run_id, plan_id, junior_id, COUNT(*) AS admits
    FROM admission_log
    WHERE action = 1
    GROUP BY run_id, plan_id, junior_id
) a
  ON a.run_id = b.run_id
 AND a.plan_id = b.plan_id
 AND IFNULL(a.junior_id, '') = IFNULL(b.junior_id, '')
WHERE (@run_id = 0 OR b.run_id = @run_id)
  AND b.admitted_count <> IFNULL(a.admits, 0);

-- =============================================================
-- 层 3a：去向计划 transferred_in = 结转流水按 to_plan_id 的合计（R-H06）
-- =============================================================
SELECT 'L3a transferred_in = 去向结转流水合计' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('run=', b.run_id, ' to_plan=', b.plan_id,
              ' 余额表转入=', b.transferred_in, ' 流水合计=', IFNULL(t.amt, 0)) SEPARATOR ' | '), '-') AS evidence
FROM run_plan_balance b
LEFT JOIN (
    SELECT run_id, to_plan_id, SUM(amount) AS amt
    FROM transfer_log
    WHERE (@run_id = 0 OR run_id = @run_id)
    GROUP BY run_id, to_plan_id
) t
  ON t.run_id = b.run_id AND t.to_plan_id = b.plan_id
WHERE (@run_id = 0 OR b.run_id = @run_id)
  AND b.junior_id IS NULL
  AND b.transferred_in <> IFNULL(t.amt, 0);

-- =============================================================
-- 层 3b：结转明细（二批按初中）金额汇总 = 流水金额（R-H03 证据链）
-- =============================================================
SELECT 'L3b 结转明细金额合计 = 流水金额' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('transfer=', tl.transfer_id,
              ' 流水=', tl.amount, ' 明细合计=', d.dsum) SEPARATOR ' | '), '-') AS evidence
FROM transfer_log tl
JOIN (
    SELECT transfer_id, SUM(amount) AS dsum, COUNT(*) AS rows_n
    FROM transfer_detail
    GROUP BY transfer_id
) d ON d.transfer_id = tl.transfer_id
WHERE (@run_id = 0 OR tl.run_id = @run_id)
  AND d.dsum <> tl.amount;

-- =============================================================
-- 层 3c：R-H08 幂等 —— 每个 (run, from_plan) 流水唯一
-- =============================================================
SELECT 'L3c 每个(run,from_plan)仅 1 条结转流水(R-H08)' AS check_item,
       COUNT(*) AS violations,
       IFNULL(GROUP_CONCAT(CONCAT('run=', run_id, ' from_plan=', from_plan_id,
              ' 行数=', cnt) SEPARATOR ' | '), '-') AS evidence
FROM (
    SELECT run_id, from_plan_id, COUNT(*) AS cnt
    FROM transfer_log
    WHERE (@run_id = 0 OR run_id = @run_id)
    GROUP BY run_id, from_plan_id
    HAVING COUNT(*) > 1
) dup;

-- =============================================================
-- 汇总：总异常数（0 = 全量复核通过，可贴末轮 0 异常截图）
-- =============================================================
SELECT 'SUM 不变量④全量复核总异常数' AS check_item,
       (SELECT COUNT(*) FROM run_plan_balance
         WHERE (@run_id = 0 OR run_id = @run_id)
           AND (COALESCE(remaining, -1) <> (initial_quota + transferred_in - admitted_count)
                OR remaining < 0 OR admitted_count > initial_quota + transferred_in))
     + (SELECT COUNT(*) FROM run_plan_balance b
         LEFT JOIN (SELECT run_id, plan_id, junior_id, COUNT(*) admits FROM admission_log
                    WHERE action = 1 GROUP BY run_id, plan_id, junior_id) a
           ON a.run_id = b.run_id AND a.plan_id = b.plan_id
          AND IFNULL(a.junior_id, '') = IFNULL(b.junior_id, '')
         WHERE (@run_id = 0 OR b.run_id = @run_id)
           AND b.admitted_count <> IFNULL(a.admits, 0))
     + (SELECT COUNT(*) FROM run_plan_balance b
         LEFT JOIN (SELECT run_id, to_plan_id, SUM(amount) amt FROM transfer_log
                    WHERE (@run_id = 0 OR run_id = @run_id) GROUP BY run_id, to_plan_id) t
           ON t.run_id = b.run_id AND t.to_plan_id = b.plan_id
         WHERE (@run_id = 0 OR b.run_id = @run_id) AND b.junior_id IS NULL
           AND b.transferred_in <> IFNULL(t.amt, 0))
     + (SELECT COUNT(*) FROM transfer_log tl
         JOIN (SELECT transfer_id, SUM(amount) dsum FROM transfer_detail GROUP BY transfer_id) d
           ON d.transfer_id = tl.transfer_id
         WHERE (@run_id = 0 OR tl.run_id = @run_id) AND d.dsum <> tl.amount)
     + (SELECT COUNT(*) FROM (SELECT run_id, from_plan_id FROM transfer_log
         WHERE (@run_id = 0 OR run_id = @run_id) GROUP BY run_id, from_plan_id
         HAVING COUNT(*) > 1) dup) AS violations;
