package com.gzhu.admission.controller;

import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.JuniorDetailDTO;
import com.gzhu.admission.dto.PlanAdmissionsDTO;
import com.gzhu.admission.dto.PlanBalanceDTO;
import com.gzhu.admission.dto.StudentResultDTO;
import com.gzhu.admission.dto.TransferDTO;
import com.gzhu.admission.service.ResultQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 结果查询接口（只读）。
 *
 * <p>与 StatsController 前缀区分：本类以 /api/runs/{runId} 为根，
 * 统计接口统一在 /api/runs/{runId}/stats 下。</p>
 */
@RestController
@RequestMapping("/api/runs/{runId}")
public class ResultController {

    private final ResultQueryService resultQueryService;

    public ResultController(ResultQueryService resultQueryService) {
        this.resultQueryService = resultQueryService;
    }

    /** 考生录取去向 + 逐轮处理记录。 */
    @GetMapping("/students/{studentId}")
    public Result<StudentResultDTO> studentResult(@PathVariable Long runId,
                                                  @PathVariable Long studentId) {
        return Result.ok(resultQueryService.getStudentResult(runId, studentId));
    }

    /** 计划录取名单 + 计划余额信息。 */
    @GetMapping("/plans/{planId}/admissions")
    public Result<PlanAdmissionsDTO> planAdmissions(@PathVariable Long runId,
                                                    @PathVariable Long planId) {
        return Result.ok(resultQueryService.getPlanAdmissions(runId, planId));
    }

    /** 各计划余额与完成率。 */
    @GetMapping("/plans")
    public Result<List<PlanBalanceDTO>> plans(@PathVariable Long runId) {
        return Result.ok(resultQueryService.listPlans(runId));
    }

    /** 初中考生录取情况 + 名额使用。 */
    @GetMapping("/juniors/{juniorId}")
    public Result<JuniorDetailDTO> juniorResult(@PathVariable Long runId,
                                                @PathVariable String juniorId) {
        return Result.ok(resultQueryService.getJuniorResult(runId, juniorId));
    }

    /** 结转流水 + 明细。 */
    @GetMapping("/transfers")
    public Result<List<TransferDTO>> transfers(@PathVariable Long runId) {
        return Result.ok(resultQueryService.listTransfers(runId));
    }
}
