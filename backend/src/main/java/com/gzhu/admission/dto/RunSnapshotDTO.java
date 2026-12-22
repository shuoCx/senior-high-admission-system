package com.gzhu.admission.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运行结果快照摘要（对照实验页的快照下拉用）。
 *
 * <p>对应表 run_snapshot。snapshotRunId 是快照自己的编号，
 * 与 simulation_run.run_id 不是一回事（重置会让 run_id 归 1）。</p>
 */
@Data
public class RunSnapshotDTO {

    /** 快照运行标识（独立自增） */
    private Long snapshotRunId;

    /** 当时的 simulation_run.run_id */
    private Long runId;

    /** 当时的运行编号 */
    private String runNo;

    /** 输入数据版本（R-J02） */
    private Integer dataVersion;

    /** 数据版本标签（如 A 套 / B 套；手动运行为空） */
    private String dataLabel;

    /** 录取人数 */
    private Integer admittedCount;

    /** 未录取人数 */
    private Integer unadmittedCount;

    /** 快照时间 */
    private LocalDateTime capturedAt;

    /** 规则参数 G1 / Delta / L */
    private RunParamsDTO params;
}
