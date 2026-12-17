package com.gzhu.admission.engine;

import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class InMemoryStateWriter implements StateWriter {

    private final Map<String, Integer> balances = new HashMap<>();
    private final List<String> logs = new ArrayList<>();
    private final Set<String> transferredKeys = new HashSet<>();
    private int admittedCount = 0;

    private String key(Long planId, String juniorId) {
        return planId + "#" + (juniorId == null ? "null" : juniorId);
    }

    @Override
    public void initBalances(Long runId, List<PlanBalanceInit> inits) {
        for (PlanBalanceInit init : inits) {
            balances.put(key(init.getPlanId(), init.getJuniorId()), init.getInitialQuota());
        }
        logs.add("initBalances runId=" + runId + ", rows=" + inits.size());
    }

    @Override
    public void admit(AdmitCmd cmd) {
        admittedCount++;
        balances.put(key(cmd.getPlanId(), cmd.getJuniorId()), cmd.getBalanceAfter());
        logs.add("ADMIT studentId=" + cmd.getStudentId()
                + " planId=" + cmd.getPlanId()
                + " juniorId=" + cmd.getJuniorId()
                + " batch=" + cmd.getBatch()
                + " choiceOrder=" + cmd.getChoiceOrder()
                + " gradLevel=" + cmd.getGradLevel()
                + " balanceAfter=" + cmd.getBalanceAfter());
    }

    @Override
    public void skip(SkipCmd cmd) {
        logs.add("SKIP studentId=" + cmd.getStudentId()
                + " planId=" + cmd.getPlanId()
                + " batch=" + cmd.getBatch()
                + " reason=" + cmd.getReason()
                + " balanceAfter=" + cmd.getBalanceAfter());
    }

    @Override
    public void transfer(TransferCmd cmd) {
        String k = cmd.getRunId() + "#" + cmd.getFromPlanId();
        if (transferredKeys.add(k)) {
            logs.add("TRANSFER from=" + cmd.getFromPlanId()
                    + " to=" + cmd.getToPlanId()
                    + " amount=" + cmd.getAmount());
        }
    }

    @Override
    public void transferBatch(TransferBatchCmd cmd) {
        String k = cmd.getRunId() + "#" + cmd.getFromPlanId();
        if (transferredKeys.add(k)) {
            logs.add("TRANSFER_BATCH from=" + cmd.getFromPlanId()
                    + " to=" + cmd.getToPlanId()
                    + " amount=" + cmd.getAmount()
                    + " details=" + cmd.getDetails());
        }
    }

    @Override
    public void finish(Long runId, RunSummary summary) {
        logs.add("FINISH runId=" + runId
                + " admittedCount=" + summary.getAdmittedCount()
                + " unadmittedCount=" + summary.getUnadmittedCount());
    }

    public List<String> getLogs() {
        return logs;
    }

    public Map<String, Integer> getBalances() {
        return balances;
    }

    public int getAdmittedCount() {
        return admittedCount;
    }
}
