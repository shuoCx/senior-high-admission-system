package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 结转流水（主表）。
 *
 * <p>对应表 transfer_log。R-H07：必须保留结转流水（高中从一、二批流标
 * 到三批的明细）。UNIQUE(run_id, from_plan_id) 在数据库层兜底 R-H08
 * 结转幂等：每来源计划每运行只结转一次，重复执行不再加额。</p>
 */
@Data
@TableName("transfer_log")
public class TransferLog {

    /** 结转流水号 */
    @TableId(value = "transfer_id", type = IdType.AUTO)
    private Long transferId;

    /** 所属运行 */
    private Long runId;

    /** 来源：一/二批计划 */
    private Long fromPlanId;

    /** 去向：本校三批统招（R-H02/H03） */
    private Long toPlanId;

    /** 结转名额数 */
    private Integer amount;
}
