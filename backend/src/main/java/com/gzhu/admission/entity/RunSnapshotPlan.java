package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 运行结果快照（计划级）。
 *
 * <p>对应表 run_snapshot_plan。每个计划一行，记录该次运行后的
 * 已录取数与剩余名额，用于对照实验的「计划层面差异」。</p>
 */
@Data
@TableName("run_snapshot_plan")
public class RunSnapshotPlan {

    /** 自增主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属快照 */
    private Long snapshotRunId;

    /** 计划编号（当时） */
    private Long planId;

    /** 高中校名（当时） */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 已录取数 */
    private Integer admittedCount;

    /** 剩余名额 */
    private Integer remaining;
}
