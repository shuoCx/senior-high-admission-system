package com.gzhu.admission.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 高中 DTO。 */
@Data
public class HighSchoolDTO {

    /** 高中编号（新增必填，由 service 校验） */
    private String schoolId;

    @NotBlank(message = "校名不能为空")
    private String name;

    /** 1=示范性（第三批） 2=非示范（第四批） */
    @Min(value = 1, message = "学校类型只能为 1 或 2")
    @Max(value = 2, message = "学校类型只能为 1 或 2")
    private Integer gradeType;

    /** 统招接收批次 3 或 4 */
    @Min(value = 3, message = "统招接收批次只能为 3 或 4")
    @Max(value = 4, message = "统招接收批次只能为 3 或 4")
    private Integer recruitBatch;

    private Integer year;
}
