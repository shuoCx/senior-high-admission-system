package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 投档执行结果（POST /api/runs 的响应 data）。
 */
@Data
public class RunExecuteDTO {

    /** 运行标识 */
    private Long runId;

    /** 运行编号（业务可读） */
    private String runNo;

    /** 1=进行中 2=完成 3=失败 */
    private Integer status;

    /** 已录取人数 */
    private Integer admittedCount;

    /** 未录取人数 */
    private Integer unadmittedCount;

    /** 本次规则参数（随 run 存档，R-J01） */
    private RunParamsDTO params;

    /** 输入数据版本快照（R-J02） */
    private Integer dataVersion;
}
