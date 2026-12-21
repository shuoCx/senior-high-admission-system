package com.gzhu.admission.service;

import com.gzhu.admission.dto.AdmissionInfoDTO;
import com.gzhu.admission.dto.EarlierBatchAdmittedDTO;
import com.gzhu.admission.dto.StudentResultDTO;
import com.gzhu.admission.dto.TraceItemDTO;
import com.gzhu.admission.mapper.StatsMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * 落选原因推导的单测（契约 §7.2.1 / FAQ-07）。
 *
 * <p>覆盖五类取值中「服务端实时判定」的两类与「日志直取」的一类，
 * 以及已录取返回 null、无任何痕迹返回 null 两个边界。</p>
 */
@ExtendWith(MockitoExtension.class)
class ResultQueryServiceUnadmittedReasonTest {

    @Mock StatsMapper statsMapper;

    @InjectMocks ResultQueryService service;

    private static final Long RUN_ID = 1L;
    private static final Long STUDENT_ID = 1001L;
    private static final int MIN_LINE = 492;

    @Test
    @DisplayName("低于控制线：总分 < 本次 run 的 L，无日志也能判定（FAQ-04 不写日志）")
    void belowControlLine() {
        StudentResultDTO student = student(491);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(null);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID)).thenReturn(List.of());
        when(statsMapper.selectRunMinLine(RUN_ID)).thenReturn(MIN_LINE);

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertEquals(Boolean.FALSE, result.getAdmitted());
        assertEquals("低于控制线", result.getUnadmittedReason());
    }

    @Test
    @DisplayName("恰好等于 L：不判低于控制线（R-B06 等号可参与），回落到日志原因")
    void exactlyMinLineFallsThroughToLog() {
        StudentResultDTO student = student(492);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(null);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID))
                .thenReturn(List.of(skip(3, 2, 1, "名额已满")));
        when(statsMapper.selectRunMinLine(RUN_ID)).thenReturn(MIN_LINE);

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertEquals("名额已满", result.getUnadmittedReason());
    }

    @Test
    @DisplayName("日志直取类：取最后一条跳过记录的 reason 原值，不二次归并")
    void reasonTakenFromLastSkipLog() {
        StudentResultDTO student = student(600);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(null);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID)).thenReturn(List.of(
                skip(1, 1, 1, "不在自招资格名单"),
                skip(3, 4, 2, "未达计划控制线（须严格大于 700）")));
        when(statsMapper.selectRunMinLine(RUN_ID)).thenReturn(MIN_LINE);

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertEquals("未达计划控制线（须严格大于 700）", result.getUnadmittedReason());
    }

    @Test
    @DisplayName("已录取：unadmittedReason 恒为 null，不做任何推导")
    void admittedReturnsNullReason() {
        StudentResultDTO student = student(700);
        AdmissionInfoDTO admission = new AdmissionInfoDTO();
        admission.setSchoolName("广州市第一中学");
        admission.setBatch(3);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(admission);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID)).thenReturn(List.of());

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertEquals(Boolean.TRUE, result.getAdmitted());
        assertNull(result.getUnadmittedReason());
    }

    @Test
    @DisplayName("无任何投档痕迹且分数达线：回落到 null（汇总统计口径）")
    void noTraceReturnsNullReason() {
        StudentResultDTO student = student(600);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(null);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID)).thenReturn(List.of());
        when(statsMapper.selectRunMinLine(RUN_ID)).thenReturn(MIN_LINE);

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertNull(result.getUnadmittedReason());
    }

    @Test
    @DisplayName("历史 run 未存档 params_json（L 取不到）：不误判低于控制线")
    void missingMinLineDoesNotMisjudge() {
        StudentResultDTO student = student(491);
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectStudentInfo(STUDENT_ID)).thenReturn(student);
        when(statsMapper.selectStudentAdmission(RUN_ID, STUDENT_ID)).thenReturn(null);
        when(statsMapper.selectStudentTrace(RUN_ID, STUDENT_ID)).thenReturn(List.of());
        when(statsMapper.selectRunMinLine(RUN_ID)).thenReturn(null);

        StudentResultDTO result = service.getStudentResult(RUN_ID, STUDENT_ID);

        assertNull(result.getUnadmittedReason());
    }

    @Test
    @DisplayName("计划维度：装配因前批已录取而退出的考生（R-H01）")
    void planAdmissionsCarriesEarlierBatchAdmitted() {
        EarlierBatchAdmittedDTO earlier = new EarlierBatchAdmittedDTO();
        earlier.setStudentId(STUDENT_ID);
        earlier.setName("李思远");
        earlier.setScore(700);
        earlier.setEarlierBatch(1);
        earlier.setEarlierSchoolName("广州市第一中学");
        when(statsMapper.countRun(RUN_ID)).thenReturn(1);
        when(statsMapper.selectPlanStatBase(RUN_ID, 1301L)).thenReturn(planStat());
        when(statsMapper.selectPlanAdmissions(RUN_ID, 1301L)).thenReturn(List.of());
        when(statsMapper.selectEarlierBatchAdmitted(RUN_ID, 1301L)).thenReturn(List.of(earlier));

        var result = service.getPlanAdmissions(RUN_ID, 1301L);

        assertEquals(1, result.getEarlierBatchAdmitted().size());
        assertEquals("李思远", result.getEarlierBatchAdmitted().get(0).getName());
        assertEquals(1, result.getEarlierBatchAdmitted().get(0).getEarlierBatch());
    }

    // ------------------------------------------------------------------

    private StudentResultDTO student(int score) {
        StudentResultDTO student = new StudentResultDTO();
        student.setStudentId(STUDENT_ID);
        student.setName("测试考生");
        student.setScore(score);
        student.setTieRank(1);
        return student;
    }

    private TraceItemDTO skip(int batch, int gradLevel, int choiceRound, String reason) {
        TraceItemDTO item = new TraceItemDTO();
        item.setBatch(batch);
        item.setGradLevel(gradLevel);
        item.setChoiceRound(choiceRound);
        item.setActionText("跳过");
        item.setReason(reason);
        return item;
    }

    private com.gzhu.admission.dto.PlanStatDTO planStat() {
        com.gzhu.admission.dto.PlanStatDTO stat = new com.gzhu.admission.dto.PlanStatDTO();
        stat.setPlanId(1301L);
        stat.setSchoolName("广州市第一中学");
        stat.setBatch(3);
        stat.setCategory(3);
        stat.setInitialQuota(1);
        stat.setTransferredIn(0);
        stat.setAdmittedCount(0);
        stat.setRemaining(1);
        return stat;
    }
}
