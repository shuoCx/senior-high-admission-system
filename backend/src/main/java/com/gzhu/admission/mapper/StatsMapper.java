package com.gzhu.admission.mapper;

import com.gzhu.admission.dto.AdmissionEntryDTO;
import com.gzhu.admission.dto.AdmissionExportRowDTO;
import com.gzhu.admission.dto.AdmissionInfoDTO;
import com.gzhu.admission.dto.BatchStatDTO;
import com.gzhu.admission.dto.CategoryStatDTO;
import com.gzhu.admission.dto.EarlierBatchAdmittedDTO;
import com.gzhu.admission.dto.InvertedCompareDTO;
import com.gzhu.admission.dto.JuniorQuotaDTO;
import com.gzhu.admission.dto.JuniorStudentDTO;
import com.gzhu.admission.dto.PlanBalanceDTO;
import com.gzhu.admission.dto.PlanStatDTO;
import com.gzhu.admission.dto.ReasonExportRowDTO;
import com.gzhu.admission.dto.SchoolStatDTO;
import com.gzhu.admission.dto.ScoreRangeDTO;
import com.gzhu.admission.dto.StudentResultDTO;
import com.gzhu.admission.dto.SummaryStatsDTO;
import com.gzhu.admission.dto.TraceItemDTO;
import com.gzhu.admission.dto.TransferDTO;
import com.gzhu.admission.dto.TransferDetailDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 统计与结果查询专用 Mapper（G 的 P1-5，全部只读）。
 *
 * <p>口径约束：最低分 / 末位考生取 admission_result 与 student；
 * 落选原因一律取 admission_log.reason，不在 SQL 或 Java 中推算。</p>
 */
@Mapper
public interface StatsMapper {

    // ------------------------------------------------------------------
    // 存在性校验
    // ------------------------------------------------------------------

    /** 运行是否存在 */
    @Select("SELECT COUNT(*) FROM simulation_run WHERE run_id = #{runId}")
    int countRun(@Param("runId") Long runId);

    /** 考生总数（用于总体统计的未录取数） */
    @Select("SELECT COUNT(*) FROM student")
    int countStudents();

    // ------------------------------------------------------------------
    // 计划级统计（R-K01~K06）
    // ------------------------------------------------------------------

    /**
     * 计划基础信息 + 余额快照。
     *
     * <p>余额行取 run_plan_balance 中 junior_id IS NULL 的那行；不存在时
     * initialQuota 回退到 admission_plan.initial_quota，transferredIn / remaining 为 0。
     * 已录取数取 admission_result 实际条数，确保与录取名单一致。</p>
     */
    @Select("SELECT p.plan_id, h.name AS school_name, p.batch, p.category, "
            + "COALESCE(b.initial_quota, p.initial_quota) AS initial_quota, "
            + "COALESCE(b.transferred_in, 0) AS transferred_in, "
            + "COALESCE(b.transferred_out, 0) AS transferred_out, "
            + "COALESCE(b.remaining, 0) AS remaining, "
            + "(SELECT COUNT(*) FROM admission_result r "
            + " WHERE r.run_id = #{runId} AND r.plan_id = p.plan_id) AS admitted_count "
            + "FROM admission_plan p "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + " AND b.plan_id = p.plan_id AND b.junior_id IS NULL "
            + "WHERE p.plan_id = #{planId}")
    PlanStatDTO selectPlanStatBase(@Param("runId") Long runId, @Param("planId") Long planId);

    /**
     * 最低分及其同分序号（R-K01）。
     *
     * <p>同一最低分多人被录取时，取其中最后投档者（admit_seq 最大）的同分序号，
     * 即最低分处的实际截断序号。</p>
     */
    @Select("SELECT s.total_score AS min_score, s.tie_rank AS min_score_tie_rank "
            + "FROM admission_result r "
            + "JOIN student s ON s.student_id = r.student_id "
            + "WHERE r.run_id = #{runId} AND r.plan_id = #{planId} "
            + "ORDER BY s.total_score ASC, r.admit_seq DESC LIMIT 1")
    PlanStatDTO selectMinScore(@Param("runId") Long runId, @Param("planId") Long planId);

    /** 末位考生：admit_seq 最大者的分数、志愿序号、同分序号（R-K02）。 */
    @Select("SELECT r.choice_order AS last_admitted_choice_order, "
            + "s.total_score AS last_admitted_score, s.tie_rank AS last_admitted_tie_rank "
            + "FROM admission_result r "
            + "JOIN student s ON s.student_id = r.student_id "
            + "WHERE r.run_id = #{runId} AND r.plan_id = #{planId} "
            + "ORDER BY r.admit_seq DESC LIMIT 1")
    PlanStatDTO selectLastAdmitted(@Param("runId") Long runId, @Param("planId") Long planId);

    /**
     * 各计划余额与完成率。
     *
     * <p>二批名额分配按「高中×初中」拆行（R-G03）：junior_id 非空的行是该初中的专用名额，
     * 其余批次 junior_id 为空，表示整张计划一行。</p>
     */
    @Select("SELECT p.plan_id, h.name AS school_name, p.batch, p.category, "
            + "b.junior_id AS junior_id, j.name AS junior_name, "
            + "COALESCE(b.initial_quota, p.initial_quota) AS initial_quota, "
            + "COALESCE(b.transferred_in, 0) AS transferred_in, "
            + "COALESCE(b.transferred_out, 0) AS transferred_out, "
            + "COALESCE(b.remaining, 0) AS remaining, "
            + "(SELECT COUNT(*) FROM admission_result r "
            + " JOIN student s ON s.student_id = r.student_id "
            + " WHERE r.run_id = #{runId} AND r.plan_id = p.plan_id "
            + " AND (b.junior_id IS NULL OR s.junior_id = b.junior_id)) AS admitted_count "
            + "FROM admission_plan p "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + " AND b.plan_id = p.plan_id "
            + "LEFT JOIN junior_school j ON j.school_id = b.junior_id "
            + "ORDER BY p.plan_id, b.junior_id")
    List<PlanBalanceDTO> selectPlanBalances(@Param("runId") Long runId);

    // ------------------------------------------------------------------
    // 批次 / 类别 / 学校统计
    // ------------------------------------------------------------------

    /** 按批次汇总（完成率分母为有效计划数：初始名额＋转入数）。 */
    @Select("SELECT t.batch AS batch, COUNT(*) AS plan_count, "
            + "COALESCE(SUM(t.admitted), 0) AS admitted_count, "
            + "CAST(COALESCE(ROUND(COALESCE(SUM(t.admitted), 0) / NULLIF(SUM(t.quota), 0), 4), 0) "
            + " AS DECIMAL(10, 4)) AS completion_rate, "
            + "0 AS unadmitted_count "
            + "FROM (SELECT p.batch, "
            + " COALESCE(b.initial_quota, p.initial_quota) + COALESCE(b.transferred_in, 0) AS quota, "
            + " (SELECT COUNT(*) FROM admission_result r "
            + "  WHERE r.run_id = #{runId} AND r.plan_id = p.plan_id) AS admitted "
            + " FROM admission_plan p "
            + " LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + "  AND b.plan_id = p.plan_id AND b.junior_id IS NULL) t "
            + "GROUP BY t.batch ORDER BY t.batch")
    List<BatchStatDTO> selectBatchStats(@Param("runId") Long runId);

    /** 按计划类别汇总。 */
    @Select("SELECT t.category AS category, COUNT(*) AS plan_count, "
            + "COALESCE(SUM(t.admitted), 0) AS admitted_count, "
            + "CAST(COALESCE(ROUND(COALESCE(SUM(t.admitted), 0) / NULLIF(SUM(t.quota), 0), 4), 0) "
            + " AS DECIMAL(10, 4)) AS completion_rate "
            + "FROM (SELECT p.category, "
            + " COALESCE(b.initial_quota, p.initial_quota) + COALESCE(b.transferred_in, 0) AS quota, "
            + " (SELECT COUNT(*) FROM admission_result r "
            + "  WHERE r.run_id = #{runId} AND r.plan_id = p.plan_id) AS admitted "
            + " FROM admission_plan p "
            + " LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + "  AND b.plan_id = p.plan_id AND b.junior_id IS NULL) t "
            + "GROUP BY t.category ORDER BY t.category")
    List<CategoryStatDTO> selectCategoryStats(@Param("runId") Long runId);

    /** 学校 × 批次分层统计（R-K05：不提供学校跨批次合并行）。 */
    @Select("SELECT h.school_id, h.name AS school_name, t.batch, COUNT(*) AS plan_count, "
            + "COALESCE(SUM(t.quota), 0) AS initial_quota, "
            + "COALESCE(SUM(t.admitted), 0) AS admitted_count, "
            + "CAST(COALESCE(ROUND(COALESCE(SUM(t.admitted), 0) / NULLIF(SUM(t.quota), 0), 4), 0) "
            + " AS DECIMAL(10, 4)) AS completion_rate, "
            + "MIN(t.min_score) AS min_score "
            + "FROM (SELECT p.high_school_id, p.batch, "
            + " COALESCE(b.initial_quota, p.initial_quota) + COALESCE(b.transferred_in, 0) AS quota, "
            + " (SELECT COUNT(*) FROM admission_result r "
            + "  WHERE r.run_id = #{runId} AND r.plan_id = p.plan_id) AS admitted, "
            + " (SELECT MIN(s2.total_score) FROM admission_result r2 "
            + "  JOIN student s2 ON s2.student_id = r2.student_id "
            + "  WHERE r2.run_id = #{runId} AND r2.plan_id = p.plan_id) AS min_score "
            + " FROM admission_plan p "
            + " LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + "  AND b.plan_id = p.plan_id AND b.junior_id IS NULL) t "
            + "JOIN high_school h ON h.school_id = t.high_school_id "
            + "GROUP BY h.school_id, h.name, t.batch "
            + "ORDER BY h.school_id, t.batch")
    List<SchoolStatDTO> selectSchoolStats(@Param("runId") Long runId);

    // ------------------------------------------------------------------
    // 分数分布与倒挂对比
    // ------------------------------------------------------------------

    /** 已录取考生按 50 分一档聚合，按分数升序。 */
    @Select("SELECT CONCAT(CAST(FLOOR(s.total_score / 50) * 50 AS SIGNED), '-', "
            + "CAST(FLOOR(s.total_score / 50) * 50 + 49 AS SIGNED)) AS `range`, "
            + "COUNT(*) AS `count` "
            + "FROM admission_result r "
            + "JOIN student s ON s.student_id = r.student_id "
            + "WHERE r.run_id = #{runId} "
            + "GROUP BY CONCAT(CAST(FLOOR(s.total_score / 50) * 50 AS SIGNED), '-', "
            + "CAST(FLOOR(s.total_score / 50) * 50 + 49 AS SIGNED)) "
            + "ORDER BY MIN(s.total_score) ASC")
    List<ScoreRangeDTO> selectScoreDistribution(@Param("runId") Long runId);

    /** 同一高中三批统招与二批名额分配最低分并排（无录取时为 NULL，服务层转「无」）。 */
    @Select("SELECT h.school_id, h.name AS school_name, "
            + "(SELECT MIN(s2.total_score) FROM admission_result r2 "
            + " JOIN student s2 ON s2.student_id = r2.student_id "
            + " JOIN admission_plan p2 ON p2.plan_id = r2.plan_id "
            + " WHERE r2.run_id = #{runId} AND p2.high_school_id = h.school_id AND p2.batch = 2) "
            + " AS batch2_min_score, "
            + "(SELECT MIN(s3.total_score) FROM admission_result r3 "
            + " JOIN student s3 ON s3.student_id = r3.student_id "
            + " JOIN admission_plan p3 ON p3.plan_id = r3.plan_id "
            + " WHERE r3.run_id = #{runId} AND p3.high_school_id = h.school_id AND p3.batch = 3) "
            + " AS batch3_min_score "
            + "FROM high_school h "
            + "WHERE EXISTS (SELECT 1 FROM admission_plan p "
            + " WHERE p.high_school_id = h.school_id AND p.batch IN (2, 3)) "
            + "ORDER BY h.school_id")
    List<InvertedCompareDTO> selectInvertedCompare(@Param("runId") Long runId);

    /** 总览基础数据（未录取数与完成率由服务层补算）。 */
    @Select("SELECT (SELECT COUNT(*) FROM admission_plan) AS plan_count, "
            + "(SELECT COUNT(*) FROM admission_result WHERE run_id = #{runId}) AS admitted_count, "
            + "COALESCE((SELECT SUM(COALESCE(b.initial_quota, p.initial_quota) "
            + " + COALESCE(b.transferred_in, 0)) FROM admission_plan p "
            + " LEFT JOIN run_plan_balance b ON b.run_id = #{runId} "
            + "  AND b.plan_id = p.plan_id AND b.junior_id IS NULL), 0) AS plan_quota_total")
    SummaryStatsDTO selectSummaryBase(@Param("runId") Long runId);

    // ------------------------------------------------------------------
    // 结果查询：考生 / 计划 / 初中 / 结转
    // ------------------------------------------------------------------

    /** 考生基础信息。 */
    @Select("SELECT s.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "j.name AS junior_name "
            + "FROM student s LEFT JOIN junior_school j ON j.school_id = s.junior_id "
            + "WHERE s.student_id = #{studentId}")
    StudentResultDTO selectStudentInfo(@Param("studentId") Long studentId);

    /** 考生录取去向（未录取返回 null）。 */
    @Select("SELECT h.name AS school_name, r.batch, r.choice_order, r.admit_seq "
            + "FROM admission_result r "
            + "JOIN admission_plan p ON p.plan_id = r.plan_id "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "WHERE r.run_id = #{runId} AND r.student_id = #{studentId} LIMIT 1")
    AdmissionInfoDTO selectStudentAdmission(@Param("runId") Long runId,
                                            @Param("studentId") Long studentId);

    /** 考生逐轮投档记录（按 seq 升序，原样返回日志字段）。 */
    @Select("SELECT l.batch, l.grad_level, l.choice_round, h.name AS target_school, "
            + "CASE l.action WHEN 1 THEN '录取' WHEN 2 THEN '跳过' ELSE '未知' END AS action_text, "
            + "l.reason, l.balance_after, l.last_admitted_info "
            + "FROM admission_log l "
            + "LEFT JOIN admission_plan p ON p.plan_id = l.plan_id "
            + "LEFT JOIN high_school h ON h.school_id = p.high_school_id "
            + "WHERE l.run_id = #{runId} AND l.student_id = #{studentId} "
            + "ORDER BY l.seq ASC")
    List<TraceItemDTO> selectStudentTrace(@Param("runId") Long runId,
                                          @Param("studentId") Long studentId);

    /**
     * 本次运行的最低控制线 L（从 params_json 存档读取，R-J01）。
     *
     * <p>落选解释「低于控制线」不能依赖 skip 日志：FAQ-04 已裁决低于 L 的考生
     * 不进候选池、不写 skip 日志，因此该原因只能由查询侧按本次 run 的 L 实时判定。</p>
     *
     * <p>params_json 由投档执行层写入，形如 {@code {"g1":712,"delta":40,"l":492}}；
     * 历史 run 若该字段为空返回 null，调用方须容忍。</p>
     */
    @Select("SELECT CAST(JSON_UNQUOTE(JSON_EXTRACT(params_json, '$.l')) AS SIGNED) "
            + "FROM simulation_run WHERE run_id = #{runId}")
    Integer selectRunMinLine(@Param("runId") Long runId);

    /**
     * 某计划下因「前批已录取」而退出的考生（R-H01，契约 §7.4 earlierBatchAdmitted）。
     *
     * <p>按 R-H01，考生一旦被前批录取即锁定并退出后续批次；这类考生在后续批次的
     * 投档中被静默跳过、<b>不写 skip 日志</b>（与 E 封版预期一致，如 SC-08 的 S01
     * 在一批 1101 录取后，其二批 1201 / 三批 1301 志愿均无跳过行）。
     * 因此「前批已录取」无法从日志得出，只能由本查询实时推导：
     * 「报考了该计划所在学校同一批次的志愿」且「已被更早批次录取」。</p>
     */
    @Select("SELECT s.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "r.batch AS earlier_batch, h.name AS earlier_school_name "
            + "FROM application a "
            + "JOIN admission_plan p ON p.plan_id = #{planId} "
            + "                    AND a.target_school_id = p.high_school_id "
            + "                    AND a.batch = p.batch "
            + "JOIN student s ON s.student_id = a.student_id "
            + "JOIN admission_result r ON r.run_id = #{runId} "
            + "                       AND r.student_id = a.student_id "
            + "                       AND r.batch < p.batch "
            + "JOIN admission_plan ep ON ep.plan_id = r.plan_id "
            + "JOIN high_school h ON h.school_id = ep.high_school_id "
            + "ORDER BY s.total_score DESC, s.tie_rank ASC")
    List<EarlierBatchAdmittedDTO> selectEarlierBatchAdmitted(@Param("runId") Long runId,
                                                            @Param("planId") Long planId);

    /** 计划录取名单（按 admitSeq 升序）。 */
    @Select("SELECT r.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "r.choice_order, r.admit_seq "
            + "FROM admission_result r "
            + "JOIN student s ON s.student_id = r.student_id "
            + "WHERE r.run_id = #{runId} AND r.plan_id = #{planId} "
            + "ORDER BY r.admit_seq ASC")
    List<AdmissionEntryDTO> selectPlanAdmissions(@Param("runId") Long runId,
                                                 @Param("planId") Long planId);

    /** 初中校名（不存在返回 null）。 */
    @Select("SELECT name FROM junior_school WHERE school_id = #{juniorId}")
    String selectJuniorName(@Param("juniorId") String juniorId);

    /** 该初中全部考生的录取情况（未录取者 admitted=0）。 */
    @Select("SELECT s.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "CASE WHEN r.student_id IS NULL THEN 0 ELSE 1 END AS admitted, "
            + "h.name AS school_name, r.batch, r.choice_order, r.admit_seq "
            + "FROM student s "
            + "LEFT JOIN admission_result r ON r.run_id = #{runId} AND r.student_id = s.student_id "
            + "LEFT JOIN admission_plan p ON p.plan_id = r.plan_id "
            + "LEFT JOIN high_school h ON h.school_id = p.high_school_id "
            + "WHERE s.junior_id = #{juniorId} "
            + "ORDER BY s.student_id")
    List<JuniorStudentDTO> selectJuniorStudents(@Param("runId") Long runId,
                                                @Param("juniorId") String juniorId);

    /** 该初中名额使用（仅二批名额行）。 */
    @Select("SELECT b.plan_id, h.name AS school_name, p.batch, b.initial_quota, "
            + "b.transferred_in, b.admitted_count, b.remaining "
            + "FROM run_plan_balance b "
            + "JOIN admission_plan p ON p.plan_id = b.plan_id "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "WHERE b.run_id = #{runId} AND b.junior_id = #{juniorId} "
            + "ORDER BY b.plan_id")
    List<JuniorQuotaDTO> selectJuniorQuotas(@Param("runId") Long runId,
                                            @Param("juniorId") String juniorId);

    /** 结转流水（含来源 / 去向高中与批次）。 */
    @Select("SELECT t.transfer_id, t.from_plan_id, t.to_plan_id, t.amount, "
            + "hf.name AS from_school_name, ht.name AS to_school_name, "
            + "pf.batch AS from_batch, pt.batch AS to_batch "
            + "FROM transfer_log t "
            + "JOIN admission_plan pf ON pf.plan_id = t.from_plan_id "
            + "JOIN high_school hf ON hf.school_id = pf.high_school_id "
            + "JOIN admission_plan pt ON pt.plan_id = t.to_plan_id "
            + "JOIN high_school ht ON ht.school_id = pt.high_school_id "
            + "WHERE t.run_id = #{runId} "
            + "ORDER BY t.transfer_id")
    List<TransferDTO> selectTransfers(@Param("runId") Long runId);

    /** 结转明细（服务层按 transferId 分组）。 */
    @Select("SELECT d.transfer_id, d.junior_id, j.name AS junior_name, d.amount "
            + "FROM transfer_detail d "
            + "JOIN transfer_log t ON t.transfer_id = d.transfer_id "
            + "LEFT JOIN junior_school j ON j.school_id = d.junior_id "
            + "WHERE t.run_id = #{runId} "
            + "ORDER BY d.transfer_id, d.id")
    List<TransferDetailDTO> selectTransferDetails(@Param("runId") Long runId);

    // ------------------------------------------------------------------
    // 导出（P1-6）：全量录取名单 / 未录取原因 / 计划清单
    // ------------------------------------------------------------------

    /** 本次运行的全部录取记录（按批次、计划、录取顺序）。 */
    @Select("SELECT r.student_id, s.name AS student_name, j.name AS junior_name, "
            + "s.total_score AS score, s.tie_rank, p.batch, p.category, "
            + "h.name AS school_name, r.plan_id, r.choice_order, r.admit_seq "
            + "FROM admission_result r "
            + "JOIN student s ON s.student_id = r.student_id "
            + "LEFT JOIN junior_school j ON j.school_id = s.junior_id "
            + "JOIN admission_plan p ON p.plan_id = r.plan_id "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "WHERE r.run_id = #{runId} "
            + "ORDER BY p.batch, p.plan_id, r.admit_seq")
    List<AdmissionExportRowDTO> selectAllAdmissions(@Param("runId") Long runId);

    /** 未录取考生及其最后一次跳过的原因（只读日志，不推算）。 */
    @Select("SELECT s.student_id, s.name AS student_name, j.name AS junior_name, "
            + "s.total_score AS score, l.reason "
            + "FROM admission_log l "
            + "JOIN student s ON s.student_id = l.student_id "
            + "LEFT JOIN junior_school j ON j.school_id = s.junior_id "
            + "WHERE l.run_id = #{runId} AND l.action = 2 "
            + " AND l.seq = (SELECT MAX(l2.seq) FROM admission_log l2 "
            + "              WHERE l2.run_id = l.run_id AND l2.student_id = l.student_id AND l2.action = 2) "
            + " AND NOT EXISTS (SELECT 1 FROM admission_result r "
            + "                 WHERE r.run_id = #{runId} AND r.student_id = l.student_id) "
            + "ORDER BY s.student_id")
    List<ReasonExportRowDTO> selectUnadmittedReasons(@Param("runId") Long runId);

    /** 全部计划的基础信息（导出计划级五字段时遍历）。 */
    @Select("SELECT p.plan_id, h.name AS school_name, p.batch, p.category "
            + "FROM admission_plan p "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "ORDER BY p.batch, p.plan_id")
    List<PlanStatDTO> selectAllPlans();

    // ------------------------------------------------------------------
    // 对照实验（契约 §7.3）：两次运行 diff
    // ------------------------------------------------------------------

    /** 某次运行下全部考生的录取去向（未录取者不出现，即 LEFT JOIN 后 admitted=0）。 */
    @Select("SELECT s.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "CASE WHEN r.student_id IS NULL THEN 0 ELSE 1 END AS admitted, "
            + "h.name AS school_name, r.batch, r.choice_order "
            + "FROM student s "
            + "LEFT JOIN admission_result r ON r.run_id = #{runId} AND r.student_id = s.student_id "
            + "LEFT JOIN admission_plan p ON p.plan_id = r.plan_id "
            + "LEFT JOIN high_school h ON h.school_id = p.high_school_id "
            + "ORDER BY s.student_id")
    List<CompareStudentRowDTO> selectCompareStudents(@Param("runId") Long runId);

    /** 某次运行下某考生最后一次跳过的原因（未录取解释的唯一数据源）。 */
    @Select("SELECT l.reason FROM admission_log l "
            + "WHERE l.run_id = #{runId} AND l.student_id = #{studentId} AND l.action = 2 "
            + "ORDER BY l.seq DESC LIMIT 1")
    String selectLastSkipReason(@Param("runId") Long runId, @Param("studentId") Long studentId);

    /**
     * 某次运行下各计划的已录取数与剩余余额（对照实验的计划层面差异）。
     *
     * <p>按 plan_id 聚合全部余额行：二批父计划没有 junior_id 为空的行，
     * 它的名额分散在各「高中×初中」名额行里，必须汇总后才是计划层面的占用。</p>
     */
    @Select("SELECT p.plan_id, h.name AS school_name, p.batch, "
            + "COALESCE(agg.admitted_count, 0) AS admitted_count, "
            + "COALESCE(agg.remaining, p.initial_quota) AS remaining "
            + "FROM admission_plan p "
            + "JOIN high_school h ON h.school_id = p.high_school_id "
            + "LEFT JOIN (SELECT b.plan_id, SUM(b.admitted_count) AS admitted_count, "
            + "           SUM(b.remaining) AS remaining "
            + "           FROM run_plan_balance b WHERE b.run_id = #{runId} "
            + "           GROUP BY b.plan_id) agg ON agg.plan_id = p.plan_id "
            + "ORDER BY p.plan_id")
    List<ComparePlanRowDTO> selectComparePlans(@Param("runId") Long runId);

    /**
     * 某次运行下全部考生的录取去向 + 最后一条跳过原因（运行结果快照固化用）。
     *
     * <p>与 {@link #selectCompareStudents(Long)} 的区别：把「最后一条跳过原因」
     * 一并取回。快照要在运行结束那一刻把落选原因固定下来，
     * 因为重置演示数据会连 admission_log 一起清空。</p>
     */
    @Select("SELECT s.student_id, s.name, s.total_score AS score, s.tie_rank, "
            + "CASE WHEN r.student_id IS NULL THEN 0 ELSE 1 END AS admitted, "
            + "h.name AS school_name, r.batch, r.choice_order, "
            + "(SELECT l.reason FROM admission_log l "
            + "  WHERE l.run_id = #{runId} AND l.student_id = s.student_id AND l.action = 2 "
            + "  ORDER BY l.seq DESC LIMIT 1) AS unadmitted_reason "
            + "FROM student s "
            + "LEFT JOIN admission_result r ON r.run_id = #{runId} AND r.student_id = s.student_id "
            + "LEFT JOIN admission_plan p ON p.plan_id = r.plan_id "
            + "LEFT JOIN high_school h ON h.school_id = p.high_school_id "
            + "ORDER BY s.student_id")
    List<SnapshotStudentRowDTO> selectSnapshotStudents(@Param("runId") Long runId);
}
