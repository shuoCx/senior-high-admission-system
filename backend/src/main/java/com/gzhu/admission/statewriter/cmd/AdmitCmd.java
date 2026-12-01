package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

/**
 * 录取命令：AdmitCmd{runId, studentId, planId, juniorId?, batch,
 * choiceOrder, admitSeq, gradLevel, choiceRound, balanceAfter}。
 *
 * <p>每次录取由引擎调用。实现须满足契约 S1（三写合一）：
 * 余额更新 + 写 AdmissionResult + 写 AdmissionLog 同事务落库，
 * 任一失败整体回滚（R-L01 / R-L02）。</p>
 */
@Data
public class AdmitCmd {

    /** 所属运行 */
    private Long runId;

    /** 考生编号 */
    private Long studentId;

    /** 计划编号 */
    private Long planId;

    /** 名额到校初中编号（仅二批，可为 null） */
    private String juniorId;

    /** 录取批次 */
    private Integer batch;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 投档顺序（全局递增，引擎内存态维护） */
    private Long admitSeq;

    /** 梯度层级（第一批固定 0） */
    private Integer gradLevel;

    /** 志愿轮次 */
    private Integer choiceRound;

    /** 录取后的当时余额（决策 4：日志记录当时余额） */
    private Integer balanceAfter;
}
