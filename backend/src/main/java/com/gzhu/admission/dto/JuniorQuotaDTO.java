package com.gzhu.admission.dto;

import lombok.Data;

/** 初中名额使用（run_plan_balance 中 junior_id 对应的行）。 */
@Data
public class JuniorQuotaDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 初始名额 */
    private Integer initialQuota;

    /** 转入数 */
    private Integer transferredIn;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;
}
