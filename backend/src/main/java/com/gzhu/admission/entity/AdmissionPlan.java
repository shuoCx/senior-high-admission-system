package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 招生计划（静态定义）。
 *
 * <p>对应表 admission_plan。余额不放本表——按 run 隔离存放于
 * run_plan_balance（决策 1：静态定义与运行态分离）。
 * UNIQUE(high_school_id, batch, category) 兜底一校一批一类计划（R-C03）。</p>
 */
@Data
@TableName("admission_plan")
public class AdmissionPlan {

    /** 计划编号 */
    @TableId(value = "plan_id", type = IdType.AUTO)
    private Long planId;

    /** 年度 */
    private Integer year;

    /** 高中编号 */
    private String highSchoolId;

    /** 批次 1-4 */
    private Integer batch;

    /** 1=自主招生 2=名额分配 3=统招 */
    private Integer category;

    /** 初始名额（切分比例 R-C01：自招10% → 名额分配=总计划×50% → 余为统招） */
    private Integer initialQuota;

    /** 计划控制线，仅一/二批（≥L，R-B07） */
    private Integer controlLine;
}
