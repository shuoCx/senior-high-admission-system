package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 对照实验中的单次运行摘要（契约 §7.3：runA / runB）。
 */
@Data
public class CompareRunDTO {

    /** 运行标识 */
    private Long runId;

    /** 运行编号 */
    private String runNo;

    /** 1=进行中 2=完成 3=失败 */
    private Integer status;

    /** 规则参数（从 params_json 解析） */
    private RunParamsDTO params;

    /** 输入数据版本快照 */
    private Integer dataVersion;
}
