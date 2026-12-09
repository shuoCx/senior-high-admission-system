-- =============================================================
-- Issue #31 倒挂验证 SQL（三条主查询 + 两条辅助查询）
-- 前置：已执行 load-inverted-cases.sql；一次运行后 run_id = :run
-- 口径：min_score / avg_score / last_admitted_score 均来自 admission_result ⋈ student
-- =============================================================

-- Q1 高中×批次的最低分 / 均分 / 末位考生分（倒挂分析的主数据源）
SELECT  p.high_school_id                                        AS school_id,
        p.batch                                                 AS batch,
        p.category                                              AS category,
        COUNT(*)                                                AS admitted_count,
        MIN(s.total_score)                                       AS min_score,
        ROUND(AVG(s.total_score), 2)                             AS avg_score,
        SUBSTRING_INDEX(GROUP_CONCAT(s.total_score ORDER BY r.admit_seq DESC), ',', 1) AS last_admitted_score
FROM    admission_result r
JOIN    admission_plan    p ON p.plan_id = r.plan_id
JOIN    student           s ON s.student_id = r.student_id
WHERE   r.run_id = :run
GROUP BY p.high_school_id, p.batch, p.category
ORDER BY p.high_school_id, p.batch;

-- Q2 倒挂判定：同一高中的任意「前批 → 后批」批次对，前批最低分低于后批即「后批反超前批」
WITH stat AS (
    SELECT p.high_school_id, p.batch,
           MIN(s.total_score) AS min_score,
           ROUND(AVG(s.total_score), 2) AS avg_score
    FROM   admission_result r
    JOIN   admission_plan    p ON p.plan_id = r.plan_id
    JOIN   student           s ON s.student_id = r.student_id
    WHERE  r.run_id = :run
    GROUP BY p.high_school_id, p.batch
)
SELECT  a.high_school_id                       AS school_id,
        a.batch                                AS front_batch,
        b.batch                                AS back_batch,
        a.min_score                            AS front_min,
        b.min_score                            AS back_min,
        b.min_score - a.min_score              AS back_over_front,
        a.avg_score                            AS front_avg,
        b.avg_score                            AS back_avg
FROM    stat a
JOIN    stat b ON a.high_school_id = b.high_school_id AND b.batch > a.batch
WHERE   a.min_score < b.min_score            -- 后批反超前批（Issue #31 表述）
ORDER BY back_over_front DESC;

-- Q3 反向：前批反超后批（名额分配倒挂，团队规划书里的「名额分配 vs 统招」）
--    与 Q2 只差一个比较符：a.min_score > b.min_score
--    统一公式：gap = front_min - back_min；gap > 0 = 前批倒挂，gap < 0 = 后批反超

-- Q4 二批按初中拆解（后批反超的归因，必须和 Q1 一起看）
-- 注意：admission_result 没有 junior_id 列，初中学籍要经 student 反查（database-design 3.3）
SELECT  b.plan_id, b.junior_id,
        b.initial_quota, b.admitted_count, b.remaining,
        a.min_score AS junior_min_score,
        a.avg_score AS junior_avg_score
FROM    run_plan_balance b
LEFT JOIN (
    SELECT  r.plan_id, s.junior_id,
            MIN(s.total_score) AS min_score,
            ROUND(AVG(s.total_score), 2) AS avg_score
    FROM    admission_result r
    JOIN    student s ON s.student_id = r.student_id
    WHERE   r.run_id = :run
    GROUP BY r.plan_id, s.junior_id
) a ON a.plan_id = b.plan_id AND a.junior_id = b.junior_id
WHERE   b.run_id = :run AND b.junior_id IS NOT NULL
ORDER BY b.plan_id, b.junior_id;

-- Q5 末位考生明细（口径核对：末位 ≠ 最低分，R-K02/K03）
SELECT  r.plan_id, r.admit_seq, r.student_id, s.name, s.total_score, r.choice_order
FROM    admission_result r
JOIN    student s ON s.student_id = r.student_id
WHERE   r.run_id = :run AND r.plan_id IN (2011, 2012, 2021, 2022, 2030, 2031)
ORDER BY r.plan_id, r.admit_seq DESC
LIMIT 24;
