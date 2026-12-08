package com.gzhu.admission.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 模拟运行列表 DTO。 */
@Data
public class RunDTO {

    private Long runId;

    private String runNo;

    /** 1=进行中 2=完成 3=失败 */
    private Integer status;

    private Integer dataVersion;

    private LocalDateTime createdAt;

    /** 规则参数原样返回 */
    private String paramsJson;
}
