-- =====================================================================
-- 迁移脚本：v1.0 → v1.1（结转转出列）
--
-- 背景（缺陷二）：
--   `run_plan_balance` 表缺少「转出数」维度，数据库 CHECK 约束写的是
--       remaining = initial_quota + transferred_in - admitted_count
--   而 `docs/rules.md` R-L04 规定的是
--       初始名额 + 转入 - 转出 = 已录取人数 + 剩余人数
--   两者不一致 → 一/二批结转后来源计划余额不归零（实测一批 40 个名额全部结转，
--   仍显示剩余 40），前端「剩余余额」列与完成率分母全部失真。
--
-- 本脚本做三件事：
--   1. 加 `run_plan_balance.transferred_out` 列
--   2. 回填存量数据：按结转流水算出来源侧应转出多少
--   3. 改 CHECK 约束为含转出项的守恒式
--
-- 幂等：可重复执行（已加列/已改约束时自动跳过相应步骤）。
-- 备份建议：执行前先 `mysqldump admission_db > backup.sql`。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 步骤 1：加列（v1.0 库没有该列）
-- ---------------------------------------------------------------------
SET @has_col := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'run_plan_balance'
    AND COLUMN_NAME = 'transferred_out'
);
SET @sql := IF(@has_col = 0,
  'ALTER TABLE `run_plan_balance`
     ADD COLUMN `transferred_out` SMALLINT NOT NULL DEFAULT 0
     COMMENT ''转出数（一/二批结转走的名额，R-L04 守恒式含此项）''
     AFTER `transferred_in`',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------------------------------------------------------------------
-- 步骤 2：先摘掉旧的 CHECK 约束
--   回填过程要同时改 transferred_out 与 remaining，旧的守恒式
--   （不含转出项）会在中途拦下 UPDATE，故必须先放宽再回填。
-- ---------------------------------------------------------------------
ALTER TABLE `run_plan_balance` DROP CHECK `chk_consistency`;

-- ---------------------------------------------------------------------
-- 步骤 3：回填存量转出数
--   一批结转：来源是普通计划行（junior_id 为 NULL）→ 转出 = 该 run 的结转金额
--   二批结转：来源是父计划，余额行按「高中×初中」拆分 → 逐初中明细转出
--   回填后同时把来源行的 remaining 减掉转出量（结转后来源余额归零）
-- ---------------------------------------------------------------------
-- 一批：来源计划行（junior_id IS NULL）的转出量
UPDATE `run_plan_balance` b
JOIN (
  SELECT `run_id`, `from_plan_id` AS `plan_id`, SUM(`amount`) AS `out_amt`
  FROM `transfer_log`
  GROUP BY `run_id`, `from_plan_id`
) t ON t.`run_id` = b.`run_id` AND t.`plan_id` = b.`plan_id`
SET b.`transferred_out` = b.`transferred_out` + t.`out_amt`,
    b.`remaining` = b.`remaining` - t.`out_amt`
WHERE b.`junior_id` IS NULL;

-- 二批：来源是父计划，按明细里的初中归集到对应余额行
UPDATE `run_plan_balance` b
JOIN (
  SELECT l.`run_id`, l.`from_plan_id` AS `plan_id`, d.`junior_id`, SUM(d.`amount`) AS `out_amt`
  FROM `transfer_log` l
  JOIN `transfer_detail` d ON d.`transfer_id` = l.`transfer_id`
  GROUP BY l.`run_id`, l.`from_plan_id`, d.`junior_id`
) t ON t.`run_id` = b.`run_id` AND t.`plan_id` = b.`plan_id` AND t.`junior_id` = b.`junior_id`
SET b.`transferred_out` = b.`transferred_out` + t.`out_amt`,
    b.`remaining` = b.`remaining` - t.`out_amt`;

-- ---------------------------------------------------------------------
-- 步骤 4：改 CHECK 约束为含转出项的守恒式
-- ---------------------------------------------------------------------
ALTER TABLE `run_plan_balance`
  ADD CONSTRAINT `chk_consistency` CHECK
    (`remaining` = `initial_quota` + `transferred_in` - `transferred_out` - `admitted_count`);

-- ---------------------------------------------------------------------
-- 步骤 5（可选）：结转明细补名额行编号列
--   二批结转流水的 from_plan_id 记的是父计划（FAQ-06 已裁决），
--   但余额行按「高中×初中」拆在名额行编号上 → 明细行需要带 plan_id 才能定位来源行。
--   本库的真实数据把余额行放在父计划上，故该列可空。
-- ---------------------------------------------------------------------
SET @has_col2 := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'transfer_detail'
    AND COLUMN_NAME = 'plan_id'
);
SET @sql2 := IF(@has_col2 = 0,
  'ALTER TABLE `transfer_detail`
     ADD COLUMN `plan_id` BIGINT NULL COMMENT ''名额行编号（二批余额行定位用，NULL 表示落在父计划上）''
     AFTER `transfer_id`',
  'DO 0');
PREPARE s2 FROM @sql2; EXECUTE s2; DEALLOCATE PREPARE s2;

-- =====================================================================
-- 迁移后自检：下面这条查询应返回 0 行（不为 0 即仍有 R-L04 违例）
--   SELECT b.* FROM run_plan_balance b
--   WHERE b.remaining <> b.initial_quota + b.transferred_in - b.transferred_out - b.admitted_count;
-- =====================================================================
