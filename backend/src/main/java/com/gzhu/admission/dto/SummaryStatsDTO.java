package com.gzhu.admission.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 总览统计：计划数 / 录取数 / 计划名额 / 完成率 / 未录取数。 */
@Data
public class SummaryStatsDTO {

    /** 计划数 */
    private Long planCount;

    /** 已录取数 */
    private Long admittedCount;

    /** 计划名额总数（初始名额＋转入数） */
    private Long planQuotaTotal;

    /** 完成率（0~1，保留 4 位小数） */
    private BigDecimal completionRate;

    /** 未录取人数＝考生总数 − 已录取数 */
    private Long unadmittedCount;
}
