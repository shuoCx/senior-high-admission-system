package com.gzhu.admission.testsupport;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.engine.AdmissionEngine;
import com.gzhu.admission.engine.RunContext;
import com.gzhu.admission.entity.AdmissionLog;
import com.gzhu.admission.entity.AdmissionResult;
import com.gzhu.admission.entity.RunPlanBalance;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.entity.TransferDetail;
import com.gzhu.admission.entity.TransferLog;
import com.gzhu.admission.mapper.AdmissionLogMapper;
import com.gzhu.admission.mapper.AdmissionResultMapper;
import com.gzhu.admission.mapper.RunPlanBalanceMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.TransferDetailMapper;
import com.gzhu.admission.mapper.TransferLogMapper;
import com.gzhu.admission.statewriter.impl.StateWriterImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端验证：真实引擎 + 真实 StateWriterImpl 落库跑一次完整投档，
 * 验证「结转来源侧转出并归零」在真库生效（R-L04 守恒式含转出项）。
 *
 * <p>用真实库的 plan 1（一批 H001）/ 2（二批 H001）/ 3（三批 H001）与 student 1~3，
 * 跑完在真库里逐行核对余额，最后清掉本次验证产生的数据。</p>
 */
@SpringBootTest
class TransferOutDbVerifyTest {

    @Autowired
    private SimulationRunMapper runMapper;
    @Autowired
    private RunPlanBalanceMapper balanceMapper;
    @Autowired
    private AdmissionLogMapper admissionLogMapper;
    @Autowired
    private AdmissionResultMapper admissionResultMapper;
    @Autowired
    private TransferLogMapper transferLogMapper;
    @Autowired
    private TransferDetailMapper transferDetailMapper;
    @Autowired
    private StateWriterImpl stateWriter;

    @Test
    @DisplayName("真库：结转后来源计划余额归零，R-L04（初始+转入−转出−已录=剩余）逐行成立")
    void transferOutZeroesSourceBalanceInRealDb() {
        SimulationRun run = new SimulationRun();
        run.setRunNo("VERIFY-TRANSFER-OUT");
        run.setParamsJson("{\"l\": 492, \"g1\": 712, \"delta\": 40}");
        run.setDataVersion(1);
        run.setStatus(1);
        runMapper.insert(run);
        Long runId = run.getRunId();

        RunContext ctx = new RunContext();
        ctx.setRunId(runId);
        ctx.setStateWriter(stateWriter);
        ctx.setG1(712);
        ctx.setDelta(40);
        ctx.setMinLine(492);

        // 计划：1=一批 H001（自招），2=二批 H001（名额分配，J001/J002 各 100），3=三批 H001
        PlanDTO p1 = new PlanDTO();
        p1.setPlanId(1L); p1.setHighSchoolId("H001"); p1.setBatch(1);
        p1.setCategory(1); p1.setControlLine(712); p1.setInitialQuota(40);

        PlanDTO p2 = new PlanDTO();
        p2.setPlanId(2L); p2.setHighSchoolId("H001"); p2.setBatch(2);
        p2.setCategory(2); p2.setControlLine(672); p2.setInitialQuota(200);

        QuotaAllocationDTO qaJ001 = new QuotaAllocationDTO();
        qaJ001.setPlanId(2L); qaJ001.setJuniorId("J001"); qaJ001.setAllocatedQuota(100);
        QuotaAllocationDTO qaJ002 = new QuotaAllocationDTO();
        qaJ002.setPlanId(2L); qaJ002.setJuniorId("J002"); qaJ002.setAllocatedQuota(100);
        p2.setQuotaAllocations(List.of(qaJ001, qaJ002));

        PlanDTO p3 = new PlanDTO();
        p3.setPlanId(3L); p3.setHighSchoolId("H001"); p3.setBatch(3);
        p3.setCategory(3); p3.setInitialQuota(160);

        ctx.setPlans(List.of(p1, p2, p3));

        // 考生：1(J001,750)、2(J002,712)、3(J001,712)
        ctx.setStudents(List.of(
                student(1L, "J001", 750, 1),
                student(2L, "J002", 712, 1),
                student(3L, "J001", 712, 2)));

        List<ChoiceDTO> choices = new ArrayList<>();
        choices.add(choice(1L, 1, 1, "H001"));
        choices.add(choice(2L, 1, 1, "H001"));
        choices.add(choice(3L, 1, 1, "H001"));
        choices.add(choice(1L, 2, 1, "H001"));
        choices.add(choice(2L, 2, 1, "H001"));
        choices.add(choice(3L, 2, 1, "H001"));
        ctx.setChoices(choices);

        List<QualificationDTO> quals = new ArrayList<>();
        quals.add(qual(1L, "H001", 1));
        quals.add(qual(2L, "H001", 2));
        quals.add(qual(3L, "H001", 3));
        ctx.setQualifications(quals);

        new AdmissionEngine().execute(ctx);

        List<RunPlanBalance> rows = balanceMapper.selectList(
                new LambdaQueryWrapper<RunPlanBalance>().eq(RunPlanBalance::getRunId, runId));
        System.out.println("=== 真库余额行（runId=" + runId + "）===");
        for (RunPlanBalance r : rows) {
            int expect = r.getInitialQuota() + r.getTransferredIn()
                    - r.getTransferredOut() - r.getAdmittedCount();
            System.out.printf("planId=%s junior=%s 初始=%d 转入=%d 转出=%d 已录=%d 剩余=%d 期望=%d %s%n",
                    r.getPlanId(), r.getJuniorId(), r.getInitialQuota(), r.getTransferredIn(),
                    r.getTransferredOut(), r.getAdmittedCount(), r.getRemaining(), expect,
                    expect == r.getRemaining() ? "OK" : "VIOLATED");
            assertEquals(expect, r.getRemaining(),
                    "R-L04 守恒被破坏：planId=" + r.getPlanId() + "，juniorId=" + r.getJuniorId());
        }

        // 一批 plan 1：录 3 人、剩 37 → 全部结转到三批 → 转出 37、余额归零
        RunPlanBalance b1 = rows.stream().filter(r -> r.getPlanId() == 1L).findFirst().orElseThrow();
        // 一批控制线 712 须严格大于：考生 1(750) 录取，考生 2/3(712) 未达控制线
        assertEquals(1, b1.getAdmittedCount(), "一批只录 1 人（712 恰好等于控制线，不得录取）");
        assertEquals(39, b1.getTransferredOut(), "一批剩余 39 应全部转出");
        assertEquals(0, b1.getRemaining(), "一批结转后余额应归零");

        // 二批 plan 2：J001 录 1 剩 99、J002 录 1 剩 99 → 逐初中明细转出 99、余额归零
        for (RunPlanBalance r : rows) {
            if (r.getPlanId() == 2L) {
                assertEquals(99, r.getTransferredOut(), "二批名额行应转出 99");
                assertEquals(0, r.getRemaining(), "二批名额行结转后余额应归零");
            }
        }

        // 三批 plan 3：初始 160 + 转入 (37 + 99 + 99) − 已录 = 剩余
        RunPlanBalance b3 = rows.stream().filter(r -> r.getPlanId() == 3L).findFirst().orElseThrow();
        assertEquals(237, b3.getTransferredIn(), "三批应转入 39+99+99=237");
        assertTrue(b3.getRemaining() >= 0);
        System.out.println("=== 三批 plan3：初始 160 转入 235 已录 " + b3.getAdmittedCount()
                + " 剩余 " + b3.getRemaining() + " ===");

        // 清理本次验证数据（按外键依赖顺序：明细 → 流水 → 日志 → 结果 → 余额 → run）
        cleanUp(runId);
    }

    private void cleanUp(Long runId) {
        transferDetailMapper.delete(new LambdaQueryWrapper<TransferDetail>()
                .inSql(TransferDetail::getTransferId,
                        "SELECT transfer_id FROM transfer_log WHERE run_id = " + runId));
        transferLogMapper.delete(new LambdaQueryWrapper<TransferLog>().eq(TransferLog::getRunId, runId));
        admissionLogMapper.delete(new LambdaQueryWrapper<AdmissionLog>().eq(AdmissionLog::getRunId, runId));
        admissionResultMapper.delete(new LambdaQueryWrapper<AdmissionResult>()
                .eq(AdmissionResult::getRunId, runId));
        balanceMapper.delete(new LambdaQueryWrapper<RunPlanBalance>().eq(RunPlanBalance::getRunId, runId));
        runMapper.deleteById(runId);
    }

    private static StudentDTO student(long id, String junior, int score, int tie) {
        StudentDTO s = new StudentDTO();
        s.setStudentId(id); s.setName("考生" + id); s.setJuniorId(junior);
        s.setTotalScore(score); s.setTieRank(tie);
        return s;
    }

    private static ChoiceDTO choice(long sid, int batch, int order, String school) {
        ChoiceDTO c = new ChoiceDTO();
        c.setStudentId(sid); c.setBatch(batch); c.setChoiceOrder(order); c.setTargetSchoolId(school);
        return c;
    }

    private static QualificationDTO qual(long sid, String school, int rank) {
        QualificationDTO q = new QualificationDTO();
        q.setStudentId(sid); q.setHighSchoolId(school); q.setExamRank(rank); q.setQualified(1);
        return q;
    }
}
