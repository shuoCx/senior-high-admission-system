package com.gzhu.admission.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 考生 DTO。 */
@Data
public class StudentDTO {

    private Long studentId;

    @NotBlank(message = "姓名不能为空")
    private String name;

    private String juniorId;

    /** 中考总分，范围由 service 校验（非法返回 1002） */
    @NotNull(message = "总分不能为空")
    private Integer totalScore;

    @NotNull(message = "同分序号不能为空")
    private Integer tieRank;
}
