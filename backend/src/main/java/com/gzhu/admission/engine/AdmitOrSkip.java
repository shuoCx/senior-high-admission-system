package com.gzhu.admission.engine;

import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.SkipCmd;

import java.util.HashMap;
import java.util.Map;

/**
 * 录取 / 跳过判定（B · 引擎核心）。
 *
 * <p>职责：</p>
 * <ul>
 *   <li>余额判断与扣减：余额 &gt; 0 录取，否则跳过（原因=名额已满，带末位信息）；</li>
 *   <li>调用 {@code stateWriter.admit} / {@code stateWriter.skip} 落日志；</li>
 *   <li>末位信息缓存（技术方案 §5）：录取时按 (planId, juniorId) 记下分数/志愿序号/同分序号，
 *       名额已满的跳过直接取缓存，免去反查日志。</li>
 * </ul>
 *
 * <p>注意：二批按「高中×初中」名额行录取，余额键与日志里的计划编号是<b>名额行自己的 planId</b>
 * （如 1201），不是父计划编号（如 1200）——由调用方显式传 {@code rowPlanId} 区分。</p>
 */
public class AdmitOrSkip {

    private final Long runId;
    private final StateWriter stateWriter;
    private final Map<String, Integer> balances;

    /** 末位信息缓存：balanceKey -> 该名额行最近一次录取的考生信息（技术方案 §5） */
    private final Map<String, LastInfo> lastAdmitted = new HashMap<>();

    private long admitSeq = 0;

    /** 末位信息：分数 / 志愿序号 / 同分序号 */
    private record LastInfo(int score, int choiceOrder, int tieRank) {
        String format() {
            return score + "分/志愿" + choiceOrder + "/同分序" + tieRank;
        }
    }

    public AdmitOrSkip(Long runId, StateWriter stateWriter, Map<String, Integer> balances) {
        this.runId = runId;
        this.stateWriter = stateWriter;
        this.balances = balances;
    }

    public static String balanceKey(Long planId, String juniorId) {
        return planId + "#" + (juniorId == null ? "null" : juniorId);
    }

    /** 精确取某名额行的当前余额；不存在返回 0 */
    public int getBalance(Long planId, String juniorId) {
        return balances.getOrDefault(balanceKey(planId, juniorId), 0);
    }

    /** 余额是否存在（用于二批「该校未给该初中名额」判断，R-G03） */
    public boolean hasBalance(Long planId, String juniorId) {
        return balances.containsKey(balanceKey(planId, juniorId));
    }

    /**
     * 尝试录取；余额不足则写一条「名额已满」的跳过日志。
     *
     * @param rowPlanId     余额行 / 日志里的计划编号（二批为名额行编号，其余等于 plan.getPlanId()）
     * @param batch1ExamRank 第一批考生的考核排名（用于「名额已满（考核排名 X）」）；
     *                       非第一批或无排名传 null
     * @return true=录取成功，false=名额已满被跳过
     */
    public boolean tryAdmit(StudentDTO student, PlanDTO plan, Long rowPlanId, String juniorId,
                            int batch, int choiceOrder, int gradLevel, int choiceRound,
                            Integer batch1ExamRank) {
        String key = balanceKey(rowPlanId, juniorId);
        int remain = balances.getOrDefault(key, 0);
        if (remain <= 0) {
            // 第一批按 E 封版口径带考核排名（scene-04.csv：名额已满（考核排名 3））；二至四批保持「名额已满」
            String reason = (batch == 1 && batch1ExamRank != null)
                    ? "名额已满（考核排名 " + batch1ExamRank + "）"
                    : "名额已满";
            LastInfo info = lastAdmitted.get(key);
            skip(student, rowPlanId, juniorId, batch, gradLevel, choiceRound,
                    reason, remain, info == null ? null : info.format());
            return false;
        }

        remain--;
        balances.put(key, remain);
        admitSeq++;

        AdmitCmd cmd = new AdmitCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.getStudentId());
        cmd.setPlanId(rowPlanId);
        cmd.setJuniorId(juniorId);
        cmd.setBatch(batch);
        cmd.setChoiceOrder(choiceOrder);
        cmd.setAdmitSeq(admitSeq);
        cmd.setGradLevel(gradLevel);
        cmd.setChoiceRound(choiceRound);
        cmd.setBalanceAfter(remain);

        stateWriter.admit(cmd);

        // 技术方案 §5：录取时随手记末位信息（覆盖旧值），供本名额行后续「名额已满」跳过使用
        lastAdmitted.put(key, new LastInfo(student.getTotalScore(), choiceOrder, student.getTieRank()));
        return true;
    }

    /**
     * 写跳过日志（S2：只写 AdmissionLog，不改余额与结果）。
     *
     * @param rowPlanId 计划编号（二批为名额行编号）
     */
    public void skip(StudentDTO student, Long rowPlanId, String juniorId,
                     int batch, int gradLevel, int choiceRound,
                     String reason, int balanceAfter, String lastAdmittedInfo) {
        SkipCmd cmd = new SkipCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.getStudentId());
        cmd.setPlanId(rowPlanId);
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
