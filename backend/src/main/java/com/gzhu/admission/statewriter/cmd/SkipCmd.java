package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

/**
 * 跳过命令：SkipCmd{runId, studentId, planId, juniorId?, batch,
 * gradLevel, choiceRound, reason, balanceAfter, lastAdmittedInfo?}。
 *
 * <p>每次跳过由引擎调用。实现须满足契约 S2：只写 AdmissionLog，
 * 不改任何余额与结果——解释查询唯一数据源（决策 4）。
 * 日志写入允许批量缓冲（契约 S4，1000 行/批，finish 前 flush 完毕）。</p>
 */
@Data
public class SkipCmd {

    /** 所属运行 */
    private Long runId;

    /** 考生编号 */
    private Long studentId;

    /** 计划编号 */
    private Long planId;

    /** 名额到校初中编号（仅二批，可为 null） */
    private String juniorId;

    /** 批次 */
    private Integer batch;

    /** 梯度层级（第一批固定 0） */
    private Integer gradLevel;

    /** 志愿轮次 */
    private Integer choiceRound;

    /**
     * 跳过原因：名额已满 / 不在自招资格名单 / 未达计划控制线（须严格大于 N）。
     *
     * <p>不含「低于控制线」「前批已录取」——这两类考生不产生投档决策，
     * 按 FAQ-04 / R-H01 不写 skip 日志，由服务端实时判定（契约 §7.2.1）。</p>
     */
    private String reason;

    /** 当时余额（决策 4） */
    private Integer balanceAfter;

    /** 末位考生信息（落选解释证据，可为 null；引擎格式化字符串，如 "710分/志愿2/同分序31"） */
    private String lastAdmittedInfo;
}
