package com.gzhu.admission.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 初中 DTO。 */
@Data
public class JuniorSchoolDTO {

    /** 初中编号（新增必填，由 service 校验） */
    private String schoolId;

    @NotBlank(message = "校名不能为空")
    private String name;

    private Integer year;
}
