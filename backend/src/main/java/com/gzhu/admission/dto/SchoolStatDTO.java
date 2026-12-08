package com.gzhu.admission.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 学校 × 批次分层统计（R-K05：学校总体与分批统计不混算）。
 */
@Data
public class SchoolStatDTO {

    /** 高中编号 */
    private String schoolId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 计划数 */
    private Integer planCount;

    /** 初始名额合计（含三批转入数） */
    private Integer initialQuota;

    /** 已录取数 */
    private Integer admittedCount;

    /** 完成率（0~1，保留 4 位小数） */
    private BigDecimal completionRate;

    /** 该学校该批次最低分，无人录取为「无」 */
    private Object minScore;
}
