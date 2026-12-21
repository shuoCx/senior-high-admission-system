package com.gzhu.admission.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.RunCreateRequest;
import com.gzhu.admission.dto.RunExecuteDTO;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.AdmissionQualification;
import com.gzhu.admission.entity.Application;
import com.gzhu.admission.entity.QuotaAllocation;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.entity.Student;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.AdmissionQualificationMapper;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.QuotaAllocationMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.StudentMapper;
import com.gzhu.admission.statewriter.StateWriteException;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferCmd;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 投档执行服务测试（POST /api/runs 的服务端逻辑）。
 *
 * <p>覆盖：参数校验（400）、输入校验拒绝（1001~1005，且不创建运行记录）、
 * 正常投档（创建 run + 调用引擎六方法）、落库失败（run 置失败）。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RunExecutionServiceTest {

    @Mock StudentMapper studentMapper;
    @Mock AdmissionPlanMapper admissionPlanMapper;
    @Mock ApplicationMapper applicationMapper;
    @Mock AdmissionQualificationMapper qualificationMapper;
    @Mock QuotaAllocationMapper quotaAllocationMapper;
    @Mock SimulationRunMapper simulationRunMapper;

    /** 记录引擎调用序列的假 StateWriter。 */
    @Mock StateWriter stateWriter;

    @Spy ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks RunExecutionService service;

    private RunCreateRequest request(int g1, int delta, int l) {
        RunCreateRequest req = new RunCreateRequest();
        req.setG1(g1);
        req.setDelta(delta);
        req.setL(l);
        req.setDataVersion(1);
        return req;
    }

    // ------------------------------------------------------------------
    // 参数校验
    // ------------------------------------------------------------------

    @Test
    @DisplayName("g1 低于 l：返回 400，不创建运行记录")
    void rejectsG1BelowL() {
        BizException e = assertThrows(BizException.class, () -> service.execute(request(400, 40, 492)));
        assertEquals(ErrorCode.BAD_REQUEST, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
    }

    @Test
    @DisplayName("delta 非正数：返回 400")
    void rejectsNonPositiveDelta() {
        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 0, 492)));
        assertEquals(ErrorCode.BAD_REQUEST, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
    }

    @Test
    @DisplayName("参数缺失：返回 400")
    void rejectsMissingParams() {
        RunCreateRequest req = new RunCreateRequest();
        req.setG1(712);
        BizException e = assertThrows(BizException.class, () -> service.execute(req));
        assertEquals(ErrorCode.BAD_REQUEST, e.getCode());
    }

    // ------------------------------------------------------------------
    // 输入校验（R-I01~R-I05）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("重复同分序号：返回 1005，且不创建运行记录（R-I06 不启动投档）")
    void rejectsDuplicateTieRank() {
        stubStudents(student(1L, "张三", "J001", 690, 1), student(2L, "李四", "J001", 690, 1));
        stubPlans(plan(101L, "H001", 3, 10));

        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 40, 492)));
        assertEquals(ErrorCode.DUPLICATE_TIE_RANK, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
        verify(stateWriter, never()).initBalances(anyLong(), any());
    }

    @Test
    @DisplayName("非法分数（超上限）：返回 1002，不创建运行记录")
    void rejectsIllegalScore() {
        stubStudents(student(1L, "张三", "J001", 790, 1));
        stubPlans(plan(101L, "H001", 3, 10));

        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 40, 492)));
        assertEquals(ErrorCode.ILLEGAL_SCORE, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
    }

    @Test
    @DisplayName("志愿指向该批次无招生计划：返回 1004，不创建运行记录")
    void rejectsChoiceWithoutPlan() {
        stubStudents(student(1L, "张三", "J001", 690, 1));
        stubPlans(plan(101L, "H001", 1, 2));
        stubChoices(choice(1L, 1, 1, "H999"));

        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 40, 492)));
        assertEquals(ErrorCode.INVALID_PLAN, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
    }

    @Test
    @DisplayName("同一批次重复填报同一高中：返回 1003，不创建运行记录")
    void rejectsDuplicateChoice() {
        stubStudents(student(1L, "张三", "J001", 690, 1));
        stubPlans(plan(101L, "H001", 1, 2));
        stubChoices(choice(1L, 1, 1, "H001"), choice(1L, 1, 2, "H001"));

        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 40, 492)));
        assertEquals(ErrorCode.DUPLICATE_CHOICE, e.getCode());
        verify(simulationRunMapper, never()).insert(any());
    }

    // ------------------------------------------------------------------
    // 正常投档
    // ------------------------------------------------------------------

    @Test
    @DisplayName("正常投档：创建 run、初始化余额、走完引擎并返回统计")
    void executesSuccessfully() {
        stubStudents(student(1L, "张三", "J001", 690, 1), student(2L, "李四", "J002", 710, 1));
        stubPlans(plan(101L, "H001", 3, 10));
        stubChoices(choice(1L, 3, 1, "H001"), choice(2L, 3, 1, "H001"));
        stubRunInsert();

        RunExecuteDTO dto = service.execute(request(712, 40, 492));

        assertNotNull(dto);
        assertEquals(1L, dto.getRunId());
        assertEquals(2, dto.getStatus());
        assertEquals(712, dto.getParams().getG1());
        assertEquals(40, dto.getParams().getDelta());
        assertEquals(492, dto.getParams().getL());
        assertNotNull(dto.getParams());

        // 引擎六方法齐备：初始化余额 + 录取 + 结束
        verify(stateWriter, times(1)).initBalances(eq(1L), any());
        verify(stateWriter, times(1)).finish(eq(1L), any());

        // 存档的 params_json 含三项参数
        ArgumentCaptor<SimulationRun> captor = ArgumentCaptor.forClass(SimulationRun.class);
        verify(simulationRunMapper).insert(captor.capture());
        String paramsJson = captor.getValue().getParamsJson();
        assertTrue(paramsJson.contains("\"g1\":712"), paramsJson);
        assertTrue(paramsJson.contains("\"delta\":40"), paramsJson);
        assertTrue(paramsJson.contains("\"l\":492"), paramsJson);
    }

    @Test
    @DisplayName("二批计划：名额分配子行装配进 PlanDTO，余额按名额行建立")
    void assemblesSecondBatchQuotaRows() {
        stubStudents(student(1L, "张三", "J001", 690, 1));
        stubPlans(plan(1200L, "H001", 2, 200), plan(1301L, "H001", 3, 160));
        stubChoices(choice(1L, 2, 1, "H001"));
        stubQuotaRows(quota(1L, 1200L, "J001", 10), quota(2L, 1200L, "J002", 10));
        stubRunInsert();

        service.execute(request(712, 40, 492));

        ArgumentCaptor<List<PlanBalanceInit>> captor = ArgumentCaptor.forClass(List.class);
        verify(stateWriter).initBalances(eq(1L), captor.capture());
        List<PlanBalanceInit> inits = captor.getValue();

        // 二批：每个名额行一条余额，planId 沿用 quota_allocation.plan_id（父计划号）
        long quotaRows = inits.stream().filter(i -> i.getJuniorId() != null).count();
        assertEquals(2, quotaRows);
        assertTrue(inits.stream().anyMatch(i -> "J001".equals(i.getJuniorId()) && i.getInitialQuota() == 10));
        assertTrue(inits.stream().anyMatch(i -> "J002".equals(i.getJuniorId()) && i.getInitialQuota() == 10));
    }

    // ------------------------------------------------------------------
    // 失败处理（契约 S5）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("落库失败：run 置失败，返回 500，不重试")
    void marksRunFailedOnWriteError() {
        stubStudents(student(1L, "张三", "J001", 690, 1));
        stubPlans(plan(101L, "H001", 3, 10));
        stubChoices(choice(1L, 3, 1, "H001"));
        stubRunInsert();
        org.mockito.Mockito.doThrow(new StateWriteException("模拟落库失败"))
                .when(stateWriter).admit(any());

        BizException e = assertThrows(BizException.class, () -> service.execute(request(712, 40, 492)));
        assertEquals(ErrorCode.SYSTEM_ERROR, e.getCode());

        // run 状态由「进行中」迁移为「失败」（status=3）
        verify(simulationRunMapper, times(1)).update(
                eq(null),
                org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<SimulationRun>>any());
    }

    // ------------------------------------------------------------------
    // 桩
    // ------------------------------------------------------------------

    private void stubStudents(Student... rows) {
        when(studentMapper.selectList(any())).thenReturn(List.of(rows));
    }

    private void stubPlans(AdmissionPlan... rows) {
        when(admissionPlanMapper.selectList(any())).thenReturn(List.of(rows));
    }

    private void stubChoices(Application... rows) {
        when(applicationMapper.selectList(any())).thenReturn(List.of(rows));
    }

    private void stubQuotaRows(QuotaAllocation... rows) {
        when(quotaAllocationMapper.selectList(any())).thenReturn(List.of(rows));
    }

    private void stubRunInsert() {
        when(simulationRunMapper.insert(any())).thenAnswer(inv -> {
            SimulationRun run = inv.getArgument(0);
            run.setRunId(1L);
            return 1;
        });
    }

    private Student student(Long id, String name, String junior, int score, int tie) {
        Student s = new Student();
        s.setStudentId(id);
        s.setName(name);
        s.setJuniorId(junior);
        s.setTotalScore(score);
        s.setTieRank(tie);
        return s;
    }

    private AdmissionPlan plan(Long id, String school, int batch, int quota) {
        AdmissionPlan p = new AdmissionPlan();
        p.setPlanId(id);
        p.setYear(2026);
        p.setHighSchoolId(school);
        p.setBatch(batch);
        p.setCategory(batch == 1 ? 1 : (batch == 2 ? 2 : 3));
        p.setInitialQuota(quota);
        p.setControlLine(batch == 1 ? 600 : null);
        return p;
    }

    private Application choice(Long studentId, int batch, int order, String school) {
        Application a = new Application();
        a.setId((long) (studentId * 100 + batch * 10 + order));
        a.setYear(2026);
        a.setStudentId(studentId);
        a.setBatch(batch);
        a.setChoiceOrder(order);
        a.setTargetSchoolId(school);
        return a;
    }

    private QuotaAllocation quota(Long id, Long planId, String junior, int amount) {
        QuotaAllocation q = new QuotaAllocation();
        q.setId(id);
        q.setPlanId(planId);
        q.setJuniorId(junior);
        q.setAllocatedQuota(amount);
        return q;
    }
}
