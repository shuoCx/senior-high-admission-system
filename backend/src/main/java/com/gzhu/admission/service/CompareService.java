package com.gzhu.admission.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.CompareAdmissionDTO;
import com.gzhu.admission.dto.ComparePlanDTO;
import com.gzhu.admission.dto.CompareResultDTO;
import com.gzhu.admission.dto.CompareRunDTO;
import com.gzhu.admission.dto.CompareStudentDTO;
import com.gzhu.admission.dto.RunParamsDTO;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.ComparePlanRowDTO;
import com.gzhu.admission.mapper.CompareStudentRowDTO;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.StatsMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对照实验服务（契约 §6 / §7.3：GET /api/runs/{idA}/compare/{idB}）。
 *
 * <p>H 的滑档对照演示依赖本服务：调整志愿前后各跑一次投档，本服务给出
 * 「哪些考生的结果变了、变成了什么」的并排对照。</p>
 *
 * <p>口径说明：</p>
 * <ul>
 *   <li>未录取原因取 {@code admission_log} 最后一条跳过日志的 reason，<b>不推算</b>；</li>
 *   <li>计划层面差异按 plan_id 汇总全部余额行（二批名额分散在各「高中×初中」行里）；</li>
 *   <li>两次运行的 dataVersion 不一致时，仍如实对照，但给出提示——
 *       数据本身变了，差异未必由规则参数引起。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompareService {

    private final StatsMapper statsMapper;
    private final SimulationRunMapper simulationRunMapper;
    private final ObjectMapper objectMapper;

    /** 两次运行的结果对照。 */
    public CompareResultDTO compare(Long runIdA, Long runIdB) {
        SimulationRun runA = requireRun(runIdA);
        SimulationRun runB = requireRun(runIdB);

        CompareResultDTO result = new CompareResultDTO();
        result.setRunA(toRunDto(runA));
        result.setRunB(toRunDto(runB));

        Map<Long, CompareStudentRowDTO> rowsA = indexByStudent(statsMapper.selectCompareStudents(runIdA));
        Map<Long, CompareStudentRowDTO> rowsB = indexByStudent(statsMapper.selectCompareStudents(runIdB));

        List<CompareStudentDTO> diffs = new ArrayList<>();
        long unchanged = 0;
        for (Map.Entry<Long, CompareStudentRowDTO> entry : rowsA.entrySet()) {
            CompareStudentRowDTO a = entry.getValue();
            CompareStudentRowDTO b = rowsB.get(entry.getKey());
            if (b == null) {
                continue;
            }
            CompareAdmissionDTO admissionA = toAdmission(a, runIdA, result.getRunA().getParams());
            CompareAdmissionDTO admissionB = toAdmission(b, runIdB, result.getRunB().getParams());
            if (isSame(admissionA, admissionB)) {
                unchanged++;
                continue;
            }
            CompareStudentDTO diff = new CompareStudentDTO();
            diff.setStudentId(a.getStudentId());
            diff.setName(a.getName());
            diff.setScore(a.getScore());
            diff.setTieRank(a.getTieRank());
            diff.setRunA(admissionA);
            diff.setRunB(admissionB);
            diff.setChangeNote(buildNote(admissionA, admissionB));
            diffs.add(diff);
        }
        result.setDiffStudents(diffs);
        result.setUnchangedCount(unchanged);
        result.setPlanDiff(buildPlanDiff(runIdA, runIdB));
        return result;
    }

    // ------------------------------------------------------------------
    // 内部
    // ------------------------------------------------------------------

    private SimulationRun requireRun(Long runId) {
        SimulationRun run = simulationRunMapper.selectById(runId);
        if (run == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行不存在：" + runId);
        }
        return run;
    }

    private CompareRunDTO toRunDto(SimulationRun run) {
        CompareRunDTO dto = new CompareRunDTO();
        dto.setRunId(run.getRunId());
        dto.setRunNo(run.getRunNo());
        dto.setStatus(run.getStatus());
        dto.setDataVersion(run.getDataVersion());
        dto.setParams(parseParams(run.getParamsJson()));
        return dto;
    }

    /** 解析存档的 params_json；解析失败不阻断对照，返回 null。 */
    private RunParamsDTO parseParams(String paramsJson) {
        if (paramsJson == null || paramsJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(paramsJson, RunParamsDTO.class);
        } catch (Exception e) {
            log.warn("解析 run 参数失败：{}", e.getMessage());
            return null;
        }
    }

    private Map<Long, CompareStudentRowDTO> indexByStudent(List<CompareStudentRowDTO> rows) {
        Map<Long, CompareStudentRowDTO> map = new LinkedHashMap<>();
        for (CompareStudentRowDTO row : rows) {
            map.put(row.getStudentId(), row);
        }
        return map;
    }

    /**
     * 构造单次运行的录取结果与未录取原因。
     *
     * <p>未录取原因的判定顺序（不推算录取结果，只解释落选）：</p>
     * <ol>
     *   <li>考生总分 &lt; 本次 run 的最低控制线 L —— 引擎在梯度筛选前就滤掉，
     *       不会产生任何投档日志，这是「低于控制线」的确定证据，优先级最高；</li>
     *   <li>否则取 {@code admission_log} 最后一条跳过日志的 reason
     *       （名额已满 / 资格不符 / 前批已录取 / 未达计划控制线）。</li>
     * </ol>
     *
     * <p>第 1 条不可省略：只看日志会把「低于控制线」误判成更早批次留下的
     * 「不在自招资格名单」——那不是他落选的真实原因。</p>
     */
    private CompareAdmissionDTO toAdmission(CompareStudentRowDTO row, Long runId, RunParamsDTO params) {
        CompareAdmissionDTO dto = new CompareAdmissionDTO();
        boolean admitted = row.getAdmitted() != null && row.getAdmitted() == 1;
        dto.setAdmitted(admitted);
        if (admitted) {
            dto.setSchoolName(row.getSchoolName());
            dto.setBatch(row.getBatch());
            dto.setChoiceOrder(row.getChoiceOrder());
            return dto;
        }

        Integer minLine = params == null ? null : params.getL();
        Integer score = row.getScore();
        if (minLine != null && score != null && score < minLine) {
            dto.setUnadmittedReason("低于最低控制线 " + minLine + "（总分 " + score + "）");
            return dto;
        }
        String reason = statsMapper.selectLastSkipReason(runId, row.getStudentId());
        dto.setUnadmittedReason(reason != null ? reason : "未进入投档（低于控制线或无有效志愿）");
        return dto;
    }

    /** 两次结果是否等价：录取与否、录取学校、批次、志愿序号全同。 */
    private boolean isSame(CompareAdmissionDTO a, CompareAdmissionDTO b) {
        if (a.getAdmitted() == null || b.getAdmitted() == null) {
            return false;
        }
        if (!a.getAdmitted().equals(b.getAdmitted())) {
            return false;
        }
        if (!Boolean.TRUE.equals(a.getAdmitted())) {
            // 两次都未录取：结果等价（原因文案差异不算结果差异）
            return true;
        }
        return java.util.Objects.equals(a.getSchoolName(), b.getSchoolName())
                && java.util.Objects.equals(a.getBatch(), b.getBatch())
                && java.util.Objects.equals(a.getChoiceOrder(), b.getChoiceOrder());
    }

    /** 变化说明：谁掉了、谁上了、还是换了学校。 */
    private String buildNote(CompareAdmissionDTO a, CompareAdmissionDTO b) {
        boolean aAdmitted = Boolean.TRUE.equals(a.getAdmitted());
        boolean bAdmitted = Boolean.TRUE.equals(b.getAdmitted());
        if (!aAdmitted && bAdmitted) {
            return "runA 未录取 → runB 被「" + b.getSchoolName() + "」第 " + b.getBatch()
                    + " 批（志愿 " + b.getChoiceOrder() + "）录取";
        }
        if (aAdmitted && !bAdmitted) {
            return "runA 被「" + a.getSchoolName() + "」第 " + a.getBatch()
                    + " 批录取 → runB 未录取（" + b.getUnadmittedReason() + "）";
        }
        return "runA 「" + a.getSchoolName() + "」第 " + a.getBatch() + " 批（志愿 " + a.getChoiceOrder()
                + "）→ runB 「" + b.getSchoolName() + "」第 " + b.getBatch() + " 批（志愿 " + b.getChoiceOrder() + "）";
    }

    private List<ComparePlanDTO> buildPlanDiff(Long runIdA, Long runIdB) {
        Map<Long, ComparePlanRowDTO> plansA = new LinkedHashMap<>();
        for (ComparePlanRowDTO row : statsMapper.selectComparePlans(runIdA)) {
            plansA.put(row.getPlanId(), row);
        }
        List<ComparePlanDTO> diffs = new ArrayList<>();
        for (ComparePlanRowDTO rowB : statsMapper.selectComparePlans(runIdB)) {
            ComparePlanRowDTO rowA = plansA.get(rowB.getPlanId());
            if (rowA == null) {
                continue;
            }
            boolean same = java.util.Objects.equals(rowA.getAdmittedCount(), rowB.getAdmittedCount())
                    && java.util.Objects.equals(rowA.getRemaining(), rowB.getRemaining());
            if (same) {
                continue;
            }
            ComparePlanDTO dto = new ComparePlanDTO();
            dto.setPlanId(rowB.getPlanId());
            dto.setSchoolName(rowB.getSchoolName());
            dto.setBatch(rowB.getBatch());
            dto.setRunAAdmittedCount(rowA.getAdmittedCount());
            dto.setRunARemaining(rowA.getRemaining());
            dto.setRunBAdmittedCount(rowB.getAdmittedCount());
            dto.setRunBRemaining(rowB.getRemaining());
            diffs.add(dto);
        }
        return diffs;
    }
}
