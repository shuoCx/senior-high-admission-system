package com.gzhu.admission.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 计划类别维度汇总统计。 */
@Data
public class CategoryStatDTO {

    /** 1=自主招生 2=名额分配 3=统招 */
    private Integer category;

    /** 计划数 */
    private Integer planCount;

    /** 已录取数 */
    private Integer admittedCount;

    /** 完成率（0~1，保留 4 位小数） */
    private BigDecimal completionRate;
}
