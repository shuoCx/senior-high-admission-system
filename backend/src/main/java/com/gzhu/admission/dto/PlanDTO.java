package com.gzhu.admission.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 招生计划 DTO；batch=2 时可携带名额分配子计划。 */
@Data
public class PlanDTO {

    private Long planId;

    private Integer year;

    @NotBlank(message = "高中编号不能为空")
    private String highSchoolId;

    @NotNull(message = "批次不能为空")
    @Min(value = 1, message = "批次必须为 1~4")
    @Max(value = 4, message = "批次必须为 1~4")
    private Integer batch;

    @NotNull(message = "类别不能为空")
    @Min(value = 1, message = "类别必须为 1~3")
    @Max(value = 3, message = "类别必须为 1~3")
    private Integer category;

    @NotNull(message = "初始名额不能为空")
    @Min(value = 0, message = "初始名额不能为负数")
    private Integer initialQuota;

    /** 计划控制线，仅一/二批 */
    private Integer controlLine;

    @Valid
    private List<QuotaAllocationDTO> quotaAllocations;
}
