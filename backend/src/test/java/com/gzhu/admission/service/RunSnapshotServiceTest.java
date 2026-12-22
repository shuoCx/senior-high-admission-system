package com.gzhu.admission.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.dto.CompareResultDTO;
import com.gzhu.admission.dto.CompareStudentDTO;
import com.gzhu.admission.dto.RunParamsDTO;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 运行结果快照的单测（契约 §7.8 / 规则补充口径 D）。
 *
 * <p>覆盖三件事：① 固化快照时把每名考生的去向与落选原因写下来（落选原因口径与
 * CompareService 一致：总分低于 L 优先判「低于控制线」）；② 两次快照对照时，
 * 录取学校变化的考生进 diffStudents、其余计入 unchangedCount；③ 两次都未录取视为等价。</p>
 */
@ExtendWith(MockitoExtension.class)
class RunSnapshotServiceTest {

    @Mock RunSnapshotMapper runSnapshotMapper;
    @Mock RunSnapshotStudentMapper runSnapshotStudentMapper;
    @Mock RunSnapshotPlanMapper runSnapshotPlanMapper;
    @Mock StatsMapper statsMapper;

    RunSnapshotService service() {
        return new RunSnapshotService(runSnapshotMapper, runSnapshotStudentMapper,
                runSnapshotPlanMapper, statsMapper, new ObjectMapper());
    }

    // ------------------------------------------------------------------
    // 固化快照
    // ------------------------------------------------------------------

    @Test
    @DisplayName("固化快照：录取去向写入、低于控制线的考生落选原因按 L 判定")
    void captureStoresRowsAndResolvesLowScoreReason() {
        SnapshotStudentRowDTO admitted = new SnapshotStudentRowDTO();
        admitted.setStudentId(8L);
        admitted.setName("姚轩静");
        admitted.setScore(655);
        admitted.setTieRank(1);
        admitted.setAdmitted(1);
        admitted.setSchoolName("广州市越秀区第1中学");
        admitted.setBatch(3);
        admitted.setChoiceOrder(1);

        SnapshotStudentRowDTO lowScore = new SnapshotStudentRowDTO();
        lowScore.setStudentId(9L);
        lowScore.setName("石秀志");
        lowScore.setScore(470);
        lowScore.setTieRank(1);
        lowScore.setAdmitted(0);
        // 日志里残留的旧原因：低于控制线的考生没有投档日志，这里模拟脏数据
        lowScore.setUnadmittedReason("不在自招资格名单");

        ComparePlanRowDTO plan = new ComparePlanRowDTO();
        plan.setPlanId(3L);
        plan.setSchoolName("广州市越秀区第1中学");
        plan.setBatch(3);
        plan.setAdmittedCount(4);
        plan.setRemaining(393);

        when(statsMapper.selectSnapshotStudents(1L)).thenReturn(List.of(admitted, lowScore));
        when(statsMapper.selectComparePlans(1L)).thenReturn(List.of(plan));
        doAnswer(inv -> {
            RunSnapshot head = inv.getArgument(0);
            head.setSnapshotRunId(11L);
            return 1;
        }).when(runSnapshotMapper).insert(any(RunSnapshot.class));

        SimulationRun run = new SimulationRun();
        run.setRunId(1L);
        run.setRunNo("RUN-000001");
        run.setDataVersion(1);
        run.setParamsJson("{\"g1\":712,\"delta\":40,\"l\":492}");

        RunParamsDTO params = new RunParamsDTO();
        params.setG1(712);
        params.setDelta(40);
        params.setL(492);

        Long snapshotRunId = service().capture(run, params, "A 套");
        assertEquals(11L, snapshotRunId);

        ArgumentCaptor<RunSnapshot> headCaptor = ArgumentCaptor.forClass(RunSnapshot.class);
        verify(runSnapshotMapper).insert(headCaptor.capture());
        assertEquals(1, headCaptor.getValue().getAdmittedCount());
        assertEquals(1, headCaptor.getValue().getUnadmittedCount());
        assertEquals("A 套", headCaptor.getValue().getDataLabel());

        ArgumentCaptor<RunSnapshotStudent> studentCaptor = ArgumentCaptor.forClass(RunSnapshotStudent.class);
        verify(runSnapshotStudentMapper, org.mockito.Mockito.times(2)).insert(studentCaptor.capture());
        List<RunSnapshotStudent> rows = studentCaptor.getAllValues();
        assertEquals("广州市越秀区第1中学", rows.get(0).getSchoolName());
        assertEquals(1, rows.get(0).getAdmitted());
        // 低于控制线：按 L 判定，不取日志里的旧原因
        assertEquals("低于最低控制线 492（总分 470）", rows.get(1).getUnadmittedReason());
        assertEquals(0, rows.get(1).getAdmitted());

        ArgumentCaptor<RunSnapshotPlan> planCaptor = ArgumentCaptor.forClass(RunSnapshotPlan.class);
        verify(runSnapshotPlanMapper).insert(planCaptor.capture());
        assertEquals(3L, planCaptor.getValue().getPlanId());
        assertEquals(4, planCaptor.getValue().getAdmittedCount());
        assertEquals(393, planCaptor.getValue().getRemaining());
    }

    // ------------------------------------------------------------------
    // 快照对照
    // ------------------------------------------------------------------

    @Test
    @DisplayName("快照对照：换了录取学校的考生进 diffStudents，其余计入 unchangedCount")
    void compareDetectsChangedStudent() {
        when(runSnapshotMapper.selectById(1L)).thenReturn(head(1L, "A 套"));
        when(runSnapshotMapper.selectById(2L)).thenReturn(head(2L, "B 套"));

        when(runSnapshotStudentMapper.selectList(any())).thenReturn(
                List.of(student(8L, "姚轩静", 655, 1, 1, "广州市越秀区第1中学", 3, 1),
                        student(1L, "罗梓萱", 750, 1, 1, "广州市越秀区第1中学", 3, 1)),
                List.of(student(8L, "姚轩静", 655, 1, 1, "广州市荔湾区第1中学", 3, 1),
                        student(1L, "罗梓萱", 750, 1, 1, "广州市越秀区第1中学", 3, 1)));

        when(runSnapshotPlanMapper.selectList(any())).thenReturn(
                List.of(plan(3L, "广州市越秀区第1中学", 3, 4, 393)),
                List.of(plan(3L, "广州市越秀区第1中学", 3, 3, 394)));

        CompareResultDTO result = service().compare(1L, 2L);

        assertEquals(1, result.getDiffStudents().size());
        assertEquals(1L, result.getUnchangedCount());
        CompareStudentDTO diff = result.getDiffStudents().get(0);
        assertEquals(8L, diff.getStudentId());
        assertEquals("姚轩静", diff.getName());
        assertEquals("广州市越秀区第1中学", diff.getRunA().getSchoolName());
        assertEquals("广州市荔湾区第1中学", diff.getRunB().getSchoolName());
        assertTrue(diff.getChangeNote().contains("越秀区第1中学"));
        assertTrue(diff.getChangeNote().contains("荔湾区第1中学"));

        assertEquals(1, result.getPlanDiff().size());
        assertEquals(3L, result.getPlanDiff().get(0).getPlanId());
        assertEquals(4, result.getPlanDiff().get(0).getRunAAdmittedCount());
        assertEquals(3, result.getPlanDiff().get(0).getRunBAdmittedCount());
        assertEquals(393, result.getPlanDiff().get(0).getRunARemaining());
        assertEquals(394, result.getPlanDiff().get(0).getRunBRemaining());

        assertNotNull(result.getRunA());
        assertEquals("A 套", result.getRunA().getDataLabel());
        assertEquals(1L, result.getRunA().getSnapshotRunId());
        assertEquals("B 套", result.getRunB().getDataLabel());
    }

    @Test
    @DisplayName("快照对照：两次都未录取视为等价（落选原因文案差异不算结果差异）")
    void compareTreatsBothUnadmittedAsEquivalent() {
        when(runSnapshotMapper.selectById(1L)).thenReturn(head(1L, "A 套"));
        when(runSnapshotMapper.selectById(2L)).thenReturn(head(2L, "B 套"));

        RunSnapshotStudent unadmittedA = student(9L, "石秀志", 470, 1, 0, null, null, null);
        unadmittedA.setUnadmittedReason("低于最低控制线 492（总分 470）");
        RunSnapshotStudent unadmittedB = student(9L, "石秀志", 470, 1, 0, null, null, null);
        unadmittedB.setUnadmittedReason("低于控制线");

        when(runSnapshotStudentMapper.selectList(any())).thenReturn(List.of(unadmittedA), List.of(unadmittedB));
        when(runSnapshotPlanMapper.selectList(any())).thenReturn(List.of(), List.of());

        CompareResultDTO result = service().compare(1L, 2L);

        assertTrue(result.getDiffStudents().isEmpty());
        assertEquals(1L, result.getUnchangedCount());
    }

    @Test
    @DisplayName("快照对照：快照不存在时抛 404 业务异常，不返回空结果")
    void compareThrowsWhenSnapshotMissing() {
        when(runSnapshotMapper.selectById(9L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service().compare(9L, 2L));
        assertTrue(ex.getMessage().contains("运行快照不存在"));
    }

    // ------------------------------------------------------------------
    // 造数
    // ------------------------------------------------------------------

    private RunSnapshot head(Long snapshotRunId, String label) {
        RunSnapshot head = new RunSnapshot();
        head.setSnapshotRunId(snapshotRunId);
        head.setRunId(1L);
        head.setRunNo("RUN-000001");
        head.setDataVersion(1);
        head.setParamsJson("{\"g1\":712,\"delta\":40,\"l\":492}");
        head.setAdmittedCount(14);
        head.setUnadmittedCount(6);
        head.setDataLabel(label);
        return head;
    }

    private RunSnapshotStudent student(Long studentId, String name, int score, int tieRank, int admitted,
                                      String schoolName, Integer batch, Integer choiceOrder) {
        RunSnapshotStudent row = new RunSnapshotStudent();
        row.setSnapshotRunId(1L);
        row.setStudentId(studentId);
        row.setStudentName(name);
        row.setScore(score);
        row.setTieRank(tieRank);
        row.setAdmitted(admitted);
        row.setSchoolName(schoolName);
        row.setBatch(batch);
        row.setChoiceOrder(choiceOrder);
        return row;
    }

    private RunSnapshotPlan plan(Long planId, String schoolName, int batch, int admittedCount, int remaining) {
        RunSnapshotPlan row = new RunSnapshotPlan();
        row.setSnapshotRunId(1L);
        row.setPlanId(planId);
        row.setSchoolName(schoolName);
        row.setBatch(batch);
        row.setAdmittedCount(admittedCount);
        row.setRemaining(remaining);
        return row;
    }
}
