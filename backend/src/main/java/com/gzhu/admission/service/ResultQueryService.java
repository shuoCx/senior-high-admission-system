package com.gzhu.admission.service;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.JuniorDetailDTO;
import com.gzhu.admission.dto.PlanAdmissionsDTO;
import com.gzhu.admission.dto.PlanBalanceDTO;
import com.gzhu.admission.dto.PlanStatDTO;
import com.gzhu.admission.dto.StudentResultDTO;
import com.gzhu.admission.dto.TraceItemDTO;
import com.gzhu.admission.dto.TransferDTO;
import com.gzhu.admission.dto.TransferDetailDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.StatsMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结果查询服务（只读）：考生去向 / 计划名单 / 计划余额 / 初中 / 结转流水。
 *
 * <p>落选原因只取 admission_log.reason，不按分数与计划自行推算。</p>
 */
@Service
@Transactional(readOnly = true)
public class ResultQueryService {

    private final StatsMapper statsMapper;

    public ResultQueryService(StatsMapper statsMapper) {
        this.statsMapper = statsMapper;
    }

    /** 考生录取去向 + 逐轮处理记录。 */
    public StudentResultDTO getStudentResult(Long runId, Long studentId) {
        assertRunExists(runId);
        StudentResultDTO student = statsMapper.selectStudentInfo(studentId);
        if (student == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "考生不存在");
        }
        var admission = statsMapper.selectStudentAdmission(runId, studentId);
        student.setAdmitted(admission != null);
        student.setAdmission(admission);

        List<TraceItemDTO> trace = statsMapper.selectStudentTrace(runId, studentId);
        student.setTrace(trace);
        student.setUnadmittedReason(lastSkipReason(trace));
        return student;
    }

    /** 计划录取名单 + 计划余额信息。 */
    public PlanAdmissionsDTO getPlanAdmissions(Long runId, Long planId) {
        assertRunExists(runId);
        PlanStatDTO plan = statsMapper.selectPlanStatBase(runId, planId);
        if (plan == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "计划不存在");
        }
        PlanAdmissionsDTO result = new PlanAdmissionsDTO();
        result.setPlanId(plan.getPlanId());
        result.setSchoolName(plan.getSchoolName());
        result.setBatch(plan.getBatch());
        result.setCategory(plan.getCategory());
        result.setInitialQuota(plan.getInitialQuota());
        result.setTransferredIn(plan.getTransferredIn());
        result.setAdmittedCount(plan.getAdmittedCount());
        result.setRemaining(plan.getRemaining());
        result.setAdmissions(statsMapper.selectPlanAdmissions(runId, planId));
        return result;
    }

    /** 各计划余额与完成率。 */
    public List<PlanBalanceDTO> listPlans(Long runId) {
        assertRunExists(runId);
        List<PlanBalanceDTO> rows = statsMapper.selectPlanBalances(runId);
        for (PlanBalanceDTO row : rows) {
            int quota = intValue(row.getInitialQuota()) + intValue(row.getTransferredIn());
            row.setCompletionRate(rate(intValue(row.getAdmittedCount()), quota));
        }
        return rows;
    }

    /** 初中考生录取情况 + 该初中名额使用。 */
    public JuniorDetailDTO getJuniorResult(Long runId, String juniorId) {
        assertRunExists(runId);
        String juniorName = statsMapper.selectJuniorName(juniorId);
        if (juniorName == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "初中不存在");
        }
        JuniorDetailDTO result = new JuniorDetailDTO();
        result.setJuniorId(juniorId);
        result.setJuniorName(juniorName);
        result.setStudents(statsMapper.selectJuniorStudents(runId, juniorId));
        result.setQuotas(statsMapper.selectJuniorQuotas(runId, juniorId));
        return result;
    }

    /** 结转流水 + 按 transfer_id 分组的明细。 */
    public List<TransferDTO> listTransfers(Long runId) {
        assertRunExists(runId);
        List<TransferDTO> transfers = statsMapper.selectTransfers(runId);
        Map<Long, List<TransferDetailDTO>> grouped = new LinkedHashMap<>();
        for (TransferDetailDTO detail : statsMapper.selectTransferDetails(runId)) {
            grouped.computeIfAbsent(detail.getTransferId(), k -> new ArrayList<>()).add(detail);
        }
        for (TransferDTO transfer : transfers) {
            transfer.setDetails(grouped.getOrDefault(transfer.getTransferId(), new ArrayList<>()));
        }
        return transfers;
    }

    private void assertRunExists(Long runId) {
        if (statsMapper.countRun(runId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行不存在");
        }
    }

    /** 最后一条「跳过」日志的原因（action=2），没有则为 null。 */
    private String lastSkipReason(List<TraceItemDTO> trace) {
        for (int i = trace.size() - 1; i >= 0; i--) {
            if ("跳过".equals(trace.get(i).getActionText())) {
                return trace.get(i).getReason();
            }
        }
        return null;
    }

    private int intValue(Integer value) {
        return value == null ? 0 : value;
    }

    private BigDecimal rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP);
    }
}
