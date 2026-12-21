package com.gzhu.admission.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 各计划余额与完成率。 */
@Data
public class PlanBalanceDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 计划类别 */
    private Integer category;

    /** 名额分配初中编号（仅二批按「高中×初中」拆分的行有值，R-G03） */
    private String juniorId;

    /** 名额分配初中校名（仅二批行有值） */
    private String juniorName;

    /** 初始名额 */
    private Integer initialQuota;

    /** 转入数 */
    private Integer transferredIn;

    /** 转出数（一/二批结转走的名额；结转后来源计划余额归零，R-L04） */
    private Integer transferredOut;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;

    /** 完成率（0~1，保留 4 位小数） */
    private BigDecimal completionRate;
}
