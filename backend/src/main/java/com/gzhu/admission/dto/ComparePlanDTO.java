package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 对照实验中的计划层面差异（契约 §7.3：planDiff）。
 */
@Data
public class ComparePlanDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** runA 的已录取数 */
    private Integer runAAdmittedCount;

    /** runA 的剩余余额 */
    private Integer runARemaining;

    /** runB 的已录取数 */
    private Integer runBAdmittedCount;

    /** runB 的剩余余额 */
    private Integer runBRemaining;
}
