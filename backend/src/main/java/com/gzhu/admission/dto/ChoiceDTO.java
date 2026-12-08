package com.gzhu.admission.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 志愿 DTO。 */
@Data
public class ChoiceDTO {

    private Long id;

    private Integer year;

    @NotNull(message = "考生编号不能为空")
    private Long studentId;

    @NotNull(message = "批次不能为空")
    @Min(value = 1, message = "批次必须为 1~4")
    @Max(value = 4, message = "批次必须为 1~4")
    private Integer batch;

    /** 志愿序号，上限按批次为 1/3/6/6，由 service 校验 */
    @NotNull(message = "志愿序号不能为空")
    private Integer choiceOrder;

    @NotBlank(message = "志愿目标高中编号不能为空")
    private String targetSchoolId;
}
