package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/** 计划录取名单 + 计划余额信息。 */
@Data
public class PlanAdmissionsDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 计划类别 */
    private Integer category;

    /** 初始名额 */
    private Integer initialQuota;

    /** 转入数 */
    private Integer transferredIn;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;

    /** 录取名单（按 admitSeq 升序） */
    private List<AdmissionEntryDTO> admissions;
}
