package com.gzhu.admission.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 名额分配子计划 DTO。 */
@Data
public class QuotaAllocationDTO {

    private Long id;

    private Long planId;

    @NotBlank(message = "名额分配初中编号不能为空")
    private String juniorId;

    @NotNull(message = "名额数不能为空")
    @Min(value = 0, message = "名额数不能为负数")
    private Integer allocatedQuota;
}
