package com.gzhu.admission.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 批次维度汇总统计。 */
@Data
public class BatchStatDTO {

    /** 批次 */
    private Integer batch;

    /** 计划数 */
    private Integer planCount;

    /** 已录取数 */
    private Integer admittedCount;

    /** 完成率（0~1，保留 4 位小数） */
    private BigDecimal completionRate;

    /** 未被录取人数（本系统按批次口径不单列，置 0） */
    private Integer unadmittedCount;
}
