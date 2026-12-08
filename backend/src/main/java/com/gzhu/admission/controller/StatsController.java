package com.gzhu.admission.controller;

import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.BatchStatDTO;
import com.gzhu.admission.dto.CategoryStatDTO;
import com.gzhu.admission.dto.InvertedCompareDTO;
import com.gzhu.admission.dto.PlanStatDTO;
import com.gzhu.admission.dto.SchoolStatDTO;
import com.gzhu.admission.dto.ScoreRangeDTO;
import com.gzhu.admission.dto.SummaryStatsDTO;
import com.gzhu.admission.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统计查询接口（只读）。
 */
@RestController
@RequestMapping("/api/runs/{runId}/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /** 计划级五字段统计（R-K06）。 */
    @GetMapping("/plans/{planId}")
    public Result<PlanStatDTO> planStats(@PathVariable Long runId,
                                         @PathVariable Long planId) {
        return Result.ok(statsService.getPlanStats(runId, planId));
    }

    /** 按批次汇总。 */
    @GetMapping("/batches")
    public Result<List<BatchStatDTO>> batchStats(@PathVariable Long runId) {
        return Result.ok(statsService.getBatchStats(runId));
    }

    /** 按计划类别汇总。 */
    @GetMapping("/categories")
    public Result<List<CategoryStatDTO>> categoryStats(@PathVariable Long runId) {
        return Result.ok(statsService.getCategoryStats(runId));
    }

    /** 学校 × 批次分层统计。 */
    @GetMapping("/schools")
    public Result<List<SchoolStatDTO>> schoolStats(@PathVariable Long runId) {
        return Result.ok(statsService.getSchoolStats(runId));
    }

    /** 分数分布（50 分一档）。 */
    @GetMapping("/score-distribution")
    public Result<List<ScoreRangeDTO>> scoreDistribution(@PathVariable Long runId) {
        return Result.ok(statsService.getScoreDistribution(runId));
    }

    /** 倒挂对比：同校二批 / 三批最低分并排。 */
    @GetMapping("/inverted-compare")
    public Result<List<InvertedCompareDTO>> invertedCompare(@PathVariable Long runId) {
        return Result.ok(statsService.getInvertedCompare(runId));
    }

    /** 总览统计。 */
    @GetMapping("/summary")
    public Result<SummaryStatsDTO> summary(@PathVariable Long runId) {
        return Result.ok(statsService.getSummary(runId));
    }
}
