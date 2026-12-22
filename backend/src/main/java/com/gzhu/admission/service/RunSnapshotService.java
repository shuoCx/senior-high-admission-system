package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.CompareAdmissionDTO;
import com.gzhu.admission.dto.ComparePlanDTO;
import com.gzhu.admission.dto.CompareResultDTO;
import com.gzhu.admission.dto.CompareRunDTO;
import com.gzhu.admission.dto.CompareStudentDTO;
import com.gzhu.admission.dto.RunParamsDTO;
import com.gzhu.admission.dto.RunSnapshotDTO;
import com.gzhu.admission.entity.RunSnapshot;
import com.gzhu.admission.entity.RunSnapshotPlan;
import com.gzhu.admission.entity.RunSnapshotStudent;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.ComparePlanRowDTO;
import com.gzhu.admission.mapper.RunSnapshotMapper;
import com.gzhu.admission.mapper.RunSnapshotPlanMapper;
import com.gzhu.admission.mapper.RunSnapshotStudentMapper;
import com.gzhu.admission.mapper.SnapshotStudentRowDTO;
import com.gzhu.admission.mapper.StatsMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 运行结果快照服务：跨数据版本对照的依据。
 *
 * <p><b>为什么需要它。</b>演示库的「重置演示数据」会把 {@code simulation_run}
 * 及其结果表（admission_result / admission_log / run_plan_balance …）一起清空，
 * 于是先跑的那次运行在库里立刻消失，A 套与 B 套两次运行没法放在同一个库里对照。
 * 快照把「每名考生的去向 + 每个计划的余额」在运行结束那一刻固化下来，
 * 快照表不参与重置，于是两次对照永远留在库里。</p>
 *
 * <p><b>口径。</b></p>
 * <ul>
 *   <li>快照用**独立自增主键** {@code snapshot_run_id}：重置后 run_id 归 1、
 *       run_no 也会重复（RUN-000001），快照必须独立编号；</li>
 *   <li>快照表**故意不加外键**指向 simulation_run / student / admission_plan——
 *       它们会被重置删除，加了外键快照就跟着一起没了；</li>
 *   <li>快照存的是**当时**的姓名、分数、学校名与落选原因，不依赖当前基础表；</li>
 *   <li>对照判定规则与 {@link CompareService} 完全一致：
 *       录取与否 + 录取学校 + 批次 + 志愿序号全同才视为等价，两次都未录取视为等价。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RunSnapshotService {

    /** simulation_run.status：2=完成（快照必然来自已完成的运行） */
    private static final int STATUS_FINISHED = 2;

    private final RunSnapshotMapper runSnapshotMapper;
    private final RunSnapshotStudentMapper runSnapshotStudentMapper;
    private final RunSnapshotPlanMapper runSnapshotPlanMapper;
    private final StatsMapper statsMapper;
    private final ObjectMapper objectMapper;

    // ------------------------------------------------------------------
    // 1. 固化快照
    // ------------------------------------------------------------------

    /**
     * 运行成功后固化本次运行的快照。
     *
     * @param run      刚完成的运行记录
     * @param params   规则参数（用于判定「低于最低控制线」这一落选原因）
     * @param dataLabel 数据版本标签（如「A 套」；手动运行为 null）
     * @return 快照标识
     */
    @Transactional(rollbackFor = Exception.class)
    public Long capture(SimulationRun run, RunParamsDTO params, String dataLabel) {
        List<SnapshotStudentRowDTO> studentRows = statsMapper.selectSnapshotStudents(run.getRunId());
        List<ComparePlanRowDTO> planRows = statsMapper.selectComparePlans(run.getRunId());

        int admitted = 0;
        for (SnapshotStudentRowDTO row : studentRows) {
            if (row.getAdmitted() != null && row.getAdmitted() == 1) {
                admitted++;
            }
        }

        RunSnapshot head = new RunSnapshot();
        head.setRunId(run.getRunId());
        head.setRunNo(run.getRunNo());
        head.setDataVersion(run.getDataVersion());
        head.setParamsJson(run.getParamsJson());
        head.setAdmittedCount(admitted);
        head.setUnadmittedCount(studentRows.size() - admitted);
        head.setDataLabel(dataLabel);
        head.setCapturedAt(LocalDateTime.now());
        runSnapshotMapper.insert(head);
        Long snapshotRunId = head.getSnapshotRunId();

        for (SnapshotStudentRowDTO row : studentRows) {
            RunSnapshotStudent item = new RunSnapshotStudent();
            item.setSnapshotRunId(snapshotRunId);
            item.setStudentId(row.getStudentId());
            item.setStudentName(row.getName());
            item.setScore(row.getScore());
            item.setTieRank(row.getTieRank());
            boolean isAdmitted = row.getAdmitted() != null && row.getAdmitted() == 1;
            item.setAdmitted(isAdmitted ? 1 : 0);
            if (isAdmitted) {
                item.setSchoolName(row.getSchoolName());
                item.setBatch(row.getBatch());
                item.setChoiceOrder(row.getChoiceOrder());
            } else {
                item.setUnadmittedReason(resolveReason(row, params));
            }
            runSnapshotStudentMapper.insert(item);
        }

        for (ComparePlanRowDTO row : planRows) {
            RunSnapshotPlan item = new RunSnapshotPlan();
            item.setSnapshotRunId(snapshotRunId);
            item.setPlanId(row.getPlanId());
            item.setSchoolName(row.getSchoolName());
            item.setBatch(row.getBatch());
            item.setAdmittedCount(row.getAdmittedCount() == null ? 0 : row.getAdmittedCount());
            item.setRemaining(row.getRemaining() == null ? 0 : row.getRemaining());
            runSnapshotPlanMapper.insert(item);
        }

        log.info("已固化运行快照：snapshotRunId={} runId={} runNo={} label={} 录取={} 未录取={}",
                snapshotRunId, run.getRunId(), run.getRunNo(), dataLabel, admitted, studentRows.size() - admitted);
        return snapshotRunId;
    }

    /**
     * 落选原因判定（与 CompareService.toAdmission 同一口径）。
     *
     * <p>顺序不可颠倒：总分低于控制线 L 的考生在梯度筛选前就被滤掉，
     * 不会产生任何投档日志——只看日志会把它误判成更早批次留下的
     * 「不在自招资格名单」，那不是他落选的真实原因。</p>
     */
    private String resolveReason(SnapshotStudentRowDTO row, RunParamsDTO params) {
        Integer minLine = params == null ? null : params.getL();
        Integer score = row.getScore();
        if (minLine != null && score != null && score < minLine) {
            return "低于最低控制线 " + minLine + "（总分 " + score + "）";
        }
        String reason = row.getUnadmittedReason();
        return reason != null ? reason : "未进入投档（低于控制线或无有效志愿）";
    }

    // ------------------------------------------------------------------
    // 2. 快照列表
    // ------------------------------------------------------------------

    /** 全部快照（新的在前），供对照实验页的快照下拉使用。 */
    public List<RunSnapshotDTO> list() {
        List<RunSnapshot> rows = runSnapshotMapper.selectList(
                new LambdaQueryWrapper<RunSnapshot>().orderByDesc(RunSnapshot::getSnapshotRunId));
        return rows.stream().map(this::toDto).toList();
    }

    private RunSnapshotDTO toDto(RunSnapshot head) {
        RunSnapshotDTO dto = new RunSnapshotDTO();
        dto.setSnapshotRunId(head.getSnapshotRunId());
        dto.setRunId(head.getRunId());
        dto.setRunNo(head.getRunNo());
        dto.setDataVersion(head.getDataVersion());
        dto.setDataLabel(head.getDataLabel());
        dto.setAdmittedCount(head.getAdmittedCount());
        dto.setUnadmittedCount(head.getUnadmittedCount());
        dto.setCapturedAt(head.getCapturedAt());
        dto.setParams(parseParams(head.getParamsJson()));
        return dto;
    }

    // ------------------------------------------------------------------
    // 3. 快照对照
    // ------------------------------------------------------------------

    /** 两次快照的对照（结构与契约 §7.3 的 run 对照一致）。 */
    public CompareResultDTO compare(Long snapshotIdA, Long snapshotIdB) {
        RunSnapshot headA = requireSnapshot(snapshotIdA);
        RunSnapshot headB = requireSnapshot(snapshotIdB);

        CompareResultDTO result = new CompareResultDTO();
        result.setRunA(toRunDto(headA));
        result.setRunB(toRunDto(headB));

        Map<Long, RunSnapshotStudent> rowsA = indexStudents(snapshotIdA);
        Map<Long, RunSnapshotStudent> rowsB = indexStudents(snapshotIdB);

        List<CompareStudentDTO> diffs = new ArrayList<>();
        long unchanged = 0;
        for (Map.Entry<Long, RunSnapshotStudent> entry : rowsA.entrySet()) {
            RunSnapshotStudent a = entry.getValue();
            RunSnapshotStudent b = rowsB.get(entry.getKey());
            if (b == null) {
                // 只在一侧出现的考生（数据版本本身不同）不参与结果对照
                continue;
            }
            CompareAdmissionDTO admissionA = toAdmission(a);
            CompareAdmissionDTO admissionB = toAdmission(b);
            if (isSame(admissionA, admissionB)) {
                unchanged++;
                continue;
            }
            CompareStudentDTO diff = new CompareStudentDTO();
            diff.setStudentId(a.getStudentId());
            diff.setName(a.getStudentName());
            diff.setScore(a.getScore());
            diff.setTieRank(a.getTieRank());
            diff.setRunA(admissionA);
            diff.setRunB(admissionB);
            diff.setChangeNote(buildNote(admissionA, admissionB));
            diffs.add(diff);
        }
        result.setDiffStudents(diffs);
        result.setUnchangedCount(unchanged);
        result.setPlanDiff(buildPlanDiff(snapshotIdA, snapshotIdB));
        return result;
    }

    private RunSnapshot requireSnapshot(Long snapshotRunId) {
        if (snapshotRunId == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请选择两个运行快照");
        }
        RunSnapshot head = runSnapshotMapper.selectById(snapshotRunId);
        if (head == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行快照不存在：" + snapshotRunId);
        }
        return head;
    }

    private Map<Long, RunSnapshotStudent> indexStudents(Long snapshotRunId) {
        Map<Long, RunSnapshotStudent> map = new LinkedHashMap<>();
        List<RunSnapshotStudent> rows = runSnapshotStudentMapper.selectList(
                new LambdaQueryWrapper<RunSnapshotStudent>()
                        .eq(RunSnapshotStudent::getSnapshotRunId, snapshotRunId)
                        .orderByAsc(RunSnapshotStudent::getStudentId));
        for (RunSnapshotStudent row : rows) {
            map.put(row.getStudentId(), row);
        }
        return map;
    }

    private CompareRunDTO toRunDto(RunSnapshot head) {
        CompareRunDTO dto = new CompareRunDTO();
        dto.setRunId(head.getRunId());
        dto.setRunNo(head.getRunNo());
        dto.setStatus(STATUS_FINISHED);
        dto.setDataVersion(head.getDataVersion());
        dto.setParams(parseParams(head.getParamsJson()));
        dto.setSnapshotRunId(head.getSnapshotRunId());
        dto.setDataLabel(head.getDataLabel());
        return dto;
    }

    private CompareAdmissionDTO toAdmission(RunSnapshotStudent row) {
        CompareAdmissionDTO dto = new CompareAdmissionDTO();
        boolean admitted = row.getAdmitted() != null && row.getAdmitted() == 1;
        dto.setAdmitted(admitted);
        if (admitted) {
            dto.setSchoolName(row.getSchoolName());
            dto.setBatch(row.getBatch());
            dto.setChoiceOrder(row.getChoiceOrder());
            return dto;
        }
        dto.setUnadmittedReason(row.getUnadmittedReason());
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
        return Objects.equals(a.getSchoolName(), b.getSchoolName())
                && Objects.equals(a.getBatch(), b.getBatch())
                && Objects.equals(a.getChoiceOrder(), b.getChoiceOrder());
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

    private List<ComparePlanDTO> buildPlanDiff(Long snapshotIdA, Long snapshotIdB) {
        Map<Long, RunSnapshotPlan> plansA = indexPlans(snapshotIdA);
        List<ComparePlanDTO> diffs = new ArrayList<>();
        for (RunSnapshotPlan planB : indexPlans(snapshotIdB).values()) {
            RunSnapshotPlan planA = plansA.get(planB.getPlanId());
            if (planA == null) {
                continue;
            }
            boolean same = Objects.equals(planA.getAdmittedCount(), planB.getAdmittedCount())
                    && Objects.equals(planA.getRemaining(), planB.getRemaining());
            if (same) {
                continue;
            }
            ComparePlanDTO dto = new ComparePlanDTO();
            dto.setPlanId(planB.getPlanId());
            dto.setSchoolName(planB.getSchoolName());
            dto.setBatch(planB.getBatch());
            dto.setRunAAdmittedCount(planA.getAdmittedCount());
            dto.setRunARemaining(planA.getRemaining());
            dto.setRunBAdmittedCount(planB.getAdmittedCount());
            dto.setRunBRemaining(planB.getRemaining());
            diffs.add(dto);
        }
        return diffs;
    }

    private Map<Long, RunSnapshotPlan> indexPlans(Long snapshotRunId) {
        Map<Long, RunSnapshotPlan> map = new LinkedHashMap<>();
        List<RunSnapshotPlan> rows = runSnapshotPlanMapper.selectList(
                new LambdaQueryWrapper<RunSnapshotPlan>()
                        .eq(RunSnapshotPlan::getSnapshotRunId, snapshotRunId)
                        .orderByAsc(RunSnapshotPlan::getPlanId));
        for (RunSnapshotPlan row : rows) {
            map.put(row.getPlanId(), row);
        }
        return map;
    }

    /** 解析存档的 params_json；解析失败不阻断对照，返回 null。 */
    private RunParamsDTO parseParams(String paramsJson) {
        if (paramsJson == null || paramsJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(paramsJson, RunParamsDTO.class);
        } catch (Exception e) {
            log.warn("解析快照参数失败：{}", e.getMessage());
            return null;
        }
    }
}
