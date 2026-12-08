package com.gzhu.admission.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 模拟运行详情 DTO，附进度统计。 */
@Data
public class RunDetailDTO {

    private Long runId;

    private String runNo;

    private Integer status;

    private Integer dataVersion;

    private LocalDateTime createdAt;

    private String paramsJson;

    /** 已录取人数（admission_result 计数） */
    private Long admittedCount;

    /** 投档日志条数（admission_log 计数） */
    private Long logCount;
}
