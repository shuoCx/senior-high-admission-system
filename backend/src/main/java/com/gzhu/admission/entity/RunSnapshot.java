package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运行结果快照（头）。
 *
 * <p>对应表 run_snapshot。用途：演示库「重置演示数据」会删除 simulation_run
 * 及其结果表，先跑的那次运行在库里立刻消失，跨数据版本的对照无从比较。
 * 运行结束那一刻把结果固化成快照，快照不随重置删除，就成了 A 套 / B 套
 * 对照的唯一依据。</p>
 *
 * <p>快照使用**独立自增主键** snapshot_run_id：重置会把 simulation_run.run_id
 * 归 1、run_no 也会重复（RUN-000001），快照必须独立编号才能长期区分。
 * 本表**故意不加外键**指向 simulation_run——它会被重置删除。</p>
 */
@Data
@TableName("run_snapshot")
public class RunSnapshot {

    /** 快照运行标识（独立自增） */
    @TableId(value = "snapshot_run_id", type = IdType.AUTO)
    private Long snapshotRunId;

    /** 当时的 simulation_run.run_id（仅作追溯，重置后会复用） */
    private Long runId;

    /** 当时的运行编号（同样可能因重置而重复） */
    private String runNo;

    /** 输入数据版本（R-J02） */
    private Integer dataVersion;

    /** 规则参数 G1 / Delta / L（JSON） */
    private String paramsJson;

    /** 录取人数 */
    private Integer admittedCount;

    /** 未录取人数 */
    private Integer unadmittedCount;

    /** 数据版本标签（如 A 套 / B 套；手动运行为空） */
    private String dataLabel;

    /** 快照时间 */
    private LocalDateTime capturedAt;
}
