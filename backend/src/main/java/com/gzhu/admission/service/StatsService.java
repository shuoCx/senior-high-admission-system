package com.gzhu.admission.service;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.BatchStatDTO;
import com.gzhu.admission.dto.CategoryStatDTO;
import com.gzhu.admission.dto.InvertedCompareDTO;
import com.gzhu.admission.dto.PlanStatDTO;
import com.gzhu.admission.dto.SchoolStatDTO;
import com.gzhu.admission.dto.ScoreRangeDTO;
import com.gzhu.admission.dto.SummaryStatsDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.StatsMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 统计查询服务（只读）。
 *
 * <p>R-K04：无人录取时计划级五字段一律返回「无」，不得用 0 代替。</p>
 */
@Service
@Transactional(readOnly = true)
public class StatsService {

    /** 无数据的占位文本（R-K04） */
    private static final String NONE = "无";

    private final StatsMapper statsMapper;

    public StatsService(StatsMapper statsMapper) {
        this.statsMapper = statsMapper;
    }

    /** 计划级五字段统计。 */
    public PlanStatDTO getPlanStats(Long runId, Long planId) {
        assertRunExists(runId);
        PlanStatDTO base = statsMapper.selectPlanStatBase(runId, planId);
        if (base == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "计划不存在");
        }
        PlanStatDTO min = statsMapper.selectMinScore(runId, planId);
        base.setMinScore(min == null ? NONE : min.getMinScore());
        base.setMinScoreTieRank(min == null ? NONE : min.getMinScoreTieRank());

        PlanStatDTO last = statsMapper.selectLastAdmitted(runId, planId);
        base.setLastAdmittedChoiceOrder(last == null ? NONE : last.getLastAdmittedChoiceOrder());
        base.setLastAdmittedScore(last == null ? NONE : last.getLastAdmittedScore());
        base.setLastAdmittedTieRank(last == null ? NONE : last.getLastAdmittedTieRank());
        return base;
    }

    /** 按批次汇总。 */
    public List<BatchStatDTO> getBatchStats(Long runId) {
        assertRunExists(runId);
        return statsMapper.selectBatchStats(runId);
    }

    /** 按计划类别汇总。 */
    public List<CategoryStatDTO> getCategoryStats(Long runId) {
        assertRunExists(runId);
        return statsMapper.selectCategoryStats(runId);
    }

    /** 学校 × 批次分层统计（学校总体与分批不混算，R-K05）。 */
    public List<SchoolStatDTO> getSchoolStats(Long runId) {
        assertRunExists(runId);
        List<SchoolStatDTO> rows = statsMapper.selectSchoolStats(runId);
        for (SchoolStatDTO row : rows) {
            if (row.getMinScore() == null) {
                row.setMinScore(NONE);
            }
        }
        return rows;
    }

    /** 已录取考生分数分布（50 分一档，升序）。 */
    public List<ScoreRangeDTO> getScoreDistribution(Long runId) {
        assertRunExists(runId);
        return statsMapper.selectScoreDistribution(runId);
    }

    /** 倒挂对比：同校二批 / 三批最低分并排。 */
    public List<InvertedCompareDTO> getInvertedCompare(Long runId) {
        assertRunExists(runId);
        List<InvertedCompareDTO> rows = statsMapper.selectInvertedCompare(runId);
        for (InvertedCompareDTO row : rows) {
            Object batch2 = row.getBatch2MinScore();
            Object batch3 = row.getBatch3MinScore();
            if (batch2 == null) {
                row.setBatch2MinScore(NONE);
            }
            if (batch3 == null) {
                row.setBatch3MinScore(NONE);
            }
            if (batch2 instanceof Number && batch3 instanceof Number) {
                row.setDiff(((Number) batch2).intValue() - ((Number) batch3).intValue());
            } else {
                row.setDiff(NONE);
            }
        }
        return rows;
    }

    /** 总览统计。 */
    public SummaryStatsDTO getSummary(Long runId) {
        assertRunExists(runId);
        SummaryStatsDTO summary = statsMapper.selectSummaryBase(runId);
        long admitted = summary.getAdmittedCount() == null ? 0L : summary.getAdmittedCount();
        long quotaTotal = summary.getPlanQuotaTotal() == null ? 0L : summary.getPlanQuotaTotal();
        summary.setAdmittedCount(admitted);
        summary.setPlanQuotaTotal(quotaTotal);
        summary.setCompletionRate(rate(admitted, quotaTotal));
        summary.setUnadmittedCount((long) statsMapper.countStudents() - admitted);
        return summary;
    }

    private void assertRunExists(Long runId) {
        if (statsMapper.countRun(runId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行不存在");
        }
    }

    /** 完成率：0~1，保留 4 位小数；分母为 0 时返回 0.0000。 */
    private BigDecimal rate(long numerator, long denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP);
    }
}
