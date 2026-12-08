package com.gzhu.admission.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 自主招生资格 DTO。 */
@Data
public class QualificationDTO {

    private Long id;

    @NotNull(message = "考生编号不能为空")
    private Long studentId;

    @NotBlank(message = "高中编号不能为空")
    private String highSchoolId;

    /** 资格状态，默认 1 */
    private Integer qualified;

    @NotNull(message = "考核排名不能为空")
    @Min(value = 1, message = "考核排名必须大于 0")
    private Integer examRank;
}
