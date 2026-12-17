package com.gzhu.admission.engine;

import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.SkipCmd;

import java.util.Map;

public class AdmitOrSkip {

    private final Long runId;
    private final StateWriter stateWriter;
    private final Map<String, Integer> balances;
    private long admitSeq = 0;

    public AdmitOrSkip(Long runId, StateWriter stateWriter, Map<String, Integer> balances) {
        this.runId = runId;
        this.stateWriter = stateWriter;
        this.balances = balances;
    }

    public static String balanceKey(Long planId, String juniorId) {
        return planId + "#" + (juniorId == null ? "null" : juniorId);
    }

    public int getBalance(Long planId, String juniorId) {
        return balances.getOrDefault(balanceKey(planId, juniorId), 0);
    }

    public boolean tryAdmit(StudentDTO student, PlanDTO plan, String juniorId,
                            int batch, int choiceOrder, int gradLevel, int choiceRound) {
        String key = balanceKey(plan.getPlanId(), juniorId);
        int remain = balances.getOrDefault(key, 0);
        if (remain <= 0) {
            skip(student, plan, juniorId, batch, gradLevel, choiceRound,
                    "名额已满", remain, null);
            return false;
        }

        remain--;
        balances.put(key, remain);
        admitSeq++;

        AdmitCmd cmd = new AdmitCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.getStudentId());
        cmd.setPlanId(plan.getPlanId());
        cmd.setJuniorId(juniorId);
        cmd.setBatch(batch);
        cmd.setChoiceOrder(choiceOrder);
        cmd.setAdmitSeq(admitSeq);
        cmd.setGradLevel(gradLevel);
        cmd.setChoiceRound(choiceRound);
        cmd.setBalanceAfter(remain);

        stateWriter.admit(cmd);
        return true;
    }

    public void skip(StudentDTO student, PlanDTO plan, String juniorId,
                     int batch, int gradLevel, int choiceRound,
                     String reason, int balanceAfter, String lastAdmittedInfo) {
        SkipCmd cmd = new SkipCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.getStudentId());
        cmd.setPlanId(plan.getPlanId());
        cmd.setJuniorId(juniorId);
        cmd.setBatch(batch);
        cmd.setGradLevel(gradLevel);
        cmd.setChoiceRound(choiceRound);
        cmd.setReason(reason);
        cmd.setBalanceAfter(balanceAfter);
        cmd.setLastAdmittedInfo(lastAdmittedInfo);

        stateWriter.skip(cmd);
    }
}
