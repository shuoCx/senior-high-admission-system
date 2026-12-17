package com.gzhu.admission.engine;

import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AdmissionEngine {

    public RunResult execute(RunContext ctx) {
        StateWriter stateWriter = ctx.getStateWriter();
        Long runId = ctx.getRunId();

        Map<String, Integer> balances = new HashMap<>();
        List<PlanBalanceInit> inits = new ArrayList<>();

        if (ctx.getPlans() != null) {
            for (PlanDTO plan : ctx.getPlans()) {
                if (plan.getBatch() == 2 && plan.getQuotaAllocations() != null
                        && !plan.getQuotaAllocations().isEmpty()) {
                    for (QuotaAllocationDTO qa : plan.getQuotaAllocations()) {
                        int quota = qa.getAllocatedQuota() == null ? 0 : qa.getAllocatedQuota();
                        balances.put(AdmitOrSkip.balanceKey(plan.getPlanId(), qa.getJuniorId()), quota);

                        PlanBalanceInit init = new PlanBalanceInit();
                        init.setPlanId(plan.getPlanId());
                        init.setJuniorId(qa.getJuniorId());
                        init.setInitialQuota(quota);
                        inits.add(init);
                    }
                } else {
                    int quota = plan.getInitialQuota() == null ? 0 : plan.getInitialQuota();
                    balances.put(AdmitOrSkip.balanceKey(plan.getPlanId(), null), quota);

                    PlanBalanceInit init = new PlanBalanceInit();
                    init.setPlanId(plan.getPlanId());
                    init.setJuniorId(null);
                    init.setInitialQuota(quota);
                    inits.add(init);
                }
            }
        }

        stateWriter.initBalances(runId, inits);

        Set<Long> admittedStudents = new HashSet<>();
        AdmitOrSkip admitOrSkip = new AdmitOrSkip(runId, stateWriter, balances);

        new BatchRoundRunner(ctx, admitOrSkip, balances, admittedStudents).run();

        int totalStudents = ctx.getStudents() == null ? 0 : ctx.getStudents().size();
        int admittedCount = admittedStudents.size();
        int unadmittedCount = totalStudents - admittedCount;

        RunSummary summary = new RunSummary();
        summary.setAdmittedCount((long) admittedCount);
        summary.setUnadmittedCount((long) unadmittedCount);
        summary.setPlanCount(ctx.getPlans() == null ? 0 : ctx.getPlans().size());
        summary.setFinishedAt(LocalDateTime.now());

        stateWriter.finish(runId, summary);

        RunResult result = new RunResult();
        result.setRunId(runId);
        result.setAdmittedCount(admittedCount);
        result.setUnadmittedCount(unadmittedCount);

        if (ctx.getStudents() != null) {
            for (StudentDTO s : ctx.getStudents()) {
                if (admittedStudents.contains(s.getStudentId())) {
                    result.getAdmittedTo().put(s.getStudentId(), "已录取");
                }
            }
        }

        if (stateWriter instanceof InMemoryStateWriter) {
            result.getLogs().addAll(((InMemoryStateWriter) stateWriter).getLogs());
        }

        return result;
    }
}
