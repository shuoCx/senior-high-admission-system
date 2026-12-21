package com.gzhu.admission.mapper;

import lombok.Data;

/**
 * 对照实验用的计划行（StatsMapper 的内部投影）。
 */
@Data
public class ComparePlanRowDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 已录取数 */
    private Integer admittedCount;

    /** 剩余余额 */
    private Integer remaining;
}
