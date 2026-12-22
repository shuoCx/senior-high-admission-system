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

    /**
     * 快照运行标识（仅「快照对照」接口填充；按 run 对照时为 null）。
     *
     * <p>跨数据版本对照时两次运行的 run_no 可能重复（重置会让 run_id 归 1），
     * 用快照编号才能唯一区分两次对照。</p>
     */
    private Long snapshotRunId;

    /**
     * 数据版本标签（仅「快照对照」接口填充；按 run 对照时为 null）。
     *
     * <p>如「A 套」「B 套」，来自一键导入时选择的套件名。</p>
     */
    private String dataLabel;
}
