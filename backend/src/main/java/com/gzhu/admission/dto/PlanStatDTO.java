package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 计划级五字段统计（R-K01~K06、契约 7.1）。
 *
 * <p>五个统计字段可能为「无」（R-K04：无人录取时不得用 0 代替），
 * 因此使用 Object 承载数值或字符串「无」。</p>
 */
@Data
public class PlanStatDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 1=自主招生 2=名额分配 3=统招 */
    private Integer category;

    /** 初始名额（优先取 run_plan_balance 快照） */
    private Integer initialQuota;

    /** 转入数（仅三批） */
    private Integer transferredIn;

    /** 转出数（一/二批结转走的名额；结转后来源计划余额归零，R-L04） */
    private Integer transferredOut;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;

    /** 最低录取分：该计划已录取考生 total_score 的最小值，无人录取为「无」 */
    private Object minScore;

    /** 最低分同分序号，无人录取为「无」 */
    private Object minScoreTieRank;

    /** 末位考生志愿序号（admit_seq 最大者），无人录取为「无」 */
    private Object lastAdmittedChoiceOrder;

    /** 末位考生分数，无人录取为「无」 */
    private Object lastAdmittedScore;

    /** 末位考生同分序号，无人录取为「无」 */
    private Object lastAdmittedTieRank;
}
