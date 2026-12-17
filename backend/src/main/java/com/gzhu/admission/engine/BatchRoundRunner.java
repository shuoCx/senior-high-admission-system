package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BatchRoundRunner {

    private final RunContext ctx;
    private final AdmitOrSkip admitOrSkip;
    private final Map<String, Integer> balances;
    private final Set<Long> admittedStudents;

    public BatchRoundRunner(RunContext ctx, AdmitOrSkip admitOrSkip,
                            Map<String, Integer> balances, Set<Long> admittedStudents) {
        this.ctx = ctx;
        this.admitOrSkip = admitOrSkip;
        this.balances = balances;
        this.admittedStudents = admittedStudents;
    }

    public void run() {
        runBatch1();
        transfer1To3();
        new LadderEngine(ctx, 2, 3, true, admitOrSkip, admittedStudents).run();
        transfer2To3();
        new LadderEngine(ctx, 3, 6, false, admitOrSkip, admittedStudents).run();
        new LadderEngine(ctx, 4, 6, false, admitOrSkip, admittedStudents).run();
    }

    private void runBatch1() {
        Map<Long, StudentDTO> studentMap = new HashMap<>();
        for (StudentDTO s : ctx.getStudents()) {
            studentMap.put(s.getStudentId(), s);
        }

        Map<Long, QualificationDTO> qualMap = new HashMap<>();
        if (ctx.getQualifications() != null) {
            for (QualificationDTO q : ctx.getQualifications()) {
                if (q.getQualified() == null || q.getQualified() == 1) {
                    qualMap.put(q.getStudentId() * 100000L + q.getHighSchoolId().hashCode(), q);
                }
            }
        }

        for (PlanDTO plan : ctx.getPlans()) {
            if (plan.getBatch() != 1) continue;

            List<StudentDTO> candidates = new ArrayList<>();
            for (ChoiceDTO c : ctx.getChoices()) {
                if (c.getBatch() != 1 || c.getChoiceOrder() != 1) continue;
                if (!plan.getHighSchoolId().equals(c.getTargetSchoolId())) continue;
                if (admittedStudents.contains(c.getStudentId())) continue;

                StudentDTO s = studentMap.get(c.getStudentId());
                if (s == null) continue;

                // 第一批：总分严格大于计划控制线（R-F02）
                if (s.getTotalScore() <= plan.getControlLine()) continue;

                QualificationDTO q = qualMap.get(s.getStudentId() * 100000L + plan.getHighSchoolId().hashCode());
                if (q == null) continue;

                candidates.add(s);
            }

            candidates.sort(Comparator.comparingInt(s -> {
                QualificationDTO q = qualMap.get(s.getStudentId() * 100000L + plan.getHighSchoolId().hashCode());
                return q == null ? Integer.MAX_VALUE : q.getExamRank();
            }));

            for (StudentDTO s : candidates) {
                if (admittedStudents.contains(s.getStudentId())) continue;
                boolean ok = admitOrSkip.tryAdmit(s, plan, null, 1, 1, 0, 1);
                if (ok) admittedStudents.add(s.getStudentId());
            }
        }
    }

    private PlanDTO findBatch3Plan(String highSchoolId) {
        for (PlanDTO p : ctx.getPlans()) {
            if (p.getBatch() == 3 && highSchoolId.equals(p.getHighSchoolId())) {
                return p;
            }
        }
        return null;
    }

    private void transfer1To3() {
        for (PlanDTO from : ctx.getPlans()) {
            if (from.getBatch() != 1) continue;
            PlanDTO to = findBatch3Plan(from.getHighSchoolId());
            if (to == null) continue;

            int remain = admitOrSkip.getBalance(from.getPlanId(), null);
            if (remain <= 0) continue;

            balances.put(AdmitOrSkip.balanceKey(to.getPlanId(), null),
                    balances.getOrDefault(AdmitOrSkip.balanceKey(to.getPlanId(), null), 0) + remain);

            TransferCmd cmd = new TransferCmd();
            cmd.setRunId(ctx.getRunId());
            cmd.setFromPlanId(from.getPlanId());
            cmd.setToPlanId(to.getPlanId());
            cmd.setAmount(remain);
            ctx.getStateWriter().transfer(cmd);
        }
    }

    private void transfer2To3() {
        for (PlanDTO from : ctx.getPlans()) {
            if (from.getBatch() != 2) continue;
            PlanDTO to = findBatch3Plan(from.getHighSchoolId());
            if (to == null) continue;

            int total = 0;
            List<TransferBatchDetail> details = new ArrayList<>();

            if (from.getQuotaAllocations() != null) {
                for (QuotaAllocationDTO qa : from.getQuotaAllocations()) {
                    int remain = admitOrSkip.getBalance(from.getPlanId(), qa.getJuniorId());
                    if (remain > 0) {
                        total += remain;
                        details.add(new TransferBatchDetail(qa.getJuniorId(), remain));
                    }
                }
            }

            if (total <= 0) continue;

            balances.put(AdmitOrSkip.balanceKey(to.getPlanId(), null),
                    balances.getOrDefault(AdmitOrSkip.balanceKey(to.getPlanId(), null), 0) + total);

            TransferBatchCmd cmd = new TransferBatchCmd();
            cmd.setRunId(ctx.getRunId());
            cmd.setFromPlanId(from.getPlanId());
            cmd.setToPlanId(to.getPlanId());
            cmd.setAmount(total);
            cmd.setDetails(details);
            ctx.getStateWriter().transferBatch(cmd);
        }
    }
}
