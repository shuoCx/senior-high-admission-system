package com.gzhu.admission.service;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.EarlierBatchAdmittedDTO;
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
 * <p><b>落选原因口径（契约 §7.2，路 A 修订）</b>：契约承诺 unadmittedReason 取
 * 「低于控制线 / 名额已满 / 资格不符 / 前批已录取 / null」之一，但日志侧并不覆盖全部五类——
 * FAQ-04 已裁决低于 L 的考生不进候选池、不写 skip 日志；前批已录取的考生在后续批次
 * 被静默跳过、同样不写日志（与 E 封版预期一致，如 SC-08 的 S01）。
 * 因此本服务按下列优先级<b>推导</b>原因，日志 reason 只在日志确实存在时采用：</p>
 * <ol>
 *   <li>已录取 → null（契约：录取时 unadmittedReason 为 null）；</li>
 *   <li>总分 &lt; 本次 run 的 L → 「低于控制线」（实时判定，FAQ-04：不靠日志）；</li>
 *   <li>日志中存在更早批次的录取记录 → 「前批已录取」（R-H01，实时判定，不靠日志）；</li>
 *   <li>日志中最后一条跳过记录 → 该行 reason（名额已满 / 资格不符 / 未达计划控制线）；</li>
 *   <li>以上皆无 → null（无任何投档痕迹，汇总统计口径）。</li>
 * </ol>
 *
 * <p>日志 reason 原样透传，不做二次归并，以保证「当时余额 + 末位考生信息」等
 * 原始证据与 reason 同源可追溯（契约 §7.2 trace 的语义）。</p>
 */
@Service
@Transactional(readOnly = true)
public class ResultQueryService {

    /** 低于控制线（总分低于本次 run 的 L，未进入任何批次候选池）。 */
    static final String REASON_BELOW_LINE = "低于控制线";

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
        student.setUnadmittedReason(deriveUnadmittedReason(runId, student, trace));
        return student;
    }

    /**
     * 推导落选原因（契约 §7.2 五类之一；已录取返回 null）。
     *
     * <p>顺序不可调换：先判「低于控制线」——低于 L 的考生日志为空，若先看日志会退化成 null。</p>
     *
     * <p>关于「前批已录取」：该原因在本端点<b>不可达</b>——按 R-H01，考生一旦被前批录取即
     * 锁定并退出后续批次，而 {@code admission_result} 对 {@code (run_id, student_id)}
     * 有唯一约束，前批已录取的考生 {@code admitted=true}，契约规定此时 unadmittedReason 为 null。
     * 因此它不是「某考生的落选原因」，而是「某计划为何没录到某人」的解释，
     * 需在计划维度呈现（见契约 §7.4 计划录取名单的 earlierBatchAdmitted）。</p>
     */
    private String deriveUnadmittedReason(Long runId, StudentResultDTO student,
                                         List<TraceItemDTO> trace) {
        // 已录取：契约规定 unadmittedReason 为 null
        if (Boolean.TRUE.equals(student.getAdmitted())) {
            return null;
        }

        // 低于控制线：总分 < 本次 run 的 L（FAQ-04：不写日志，只能实时判定）
        Integer minLine = statsMapper.selectRunMinLine(runId);
        if (minLine != null && student.getScore() != null && student.getScore() < minLine) {
            return REASON_BELOW_LINE;
        }

        // 其余取日志：最后一条跳过记录的原始 reason
        return lastSkipReason(trace);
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
        result.setEarlierBatchAdmitted(statsMapper.selectEarlierBatchAdmitted(runId, planId));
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
