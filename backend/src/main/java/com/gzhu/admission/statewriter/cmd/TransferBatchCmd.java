package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

import java.util.List;

/**
 * 批量结转命令：TransferBatchCmd{runId, fromPlanId, toPlanId, amount,
 * details[{juniorId, amount}]}。
 *
 * <p>第二批结束（按初中汇总后）由引擎调用。契约 S3 / R-H03 / R-H08：
 * 先按高中汇总各初中余额，明细行落 transfer_detail 作证据链，
 * 结转幂等由 UNIQUE(run_id, from_plan_id) 兜底。</p>
 */
@Data
public class TransferBatchCmd {

    /** 所属运行 */
    private Long runId;

    /** 来源：第二批计划 */
    private Long fromPlanId;

    /** 去向：本校第三批统招计划（R-H03） */
    private Long toPlanId;

    /** 结转名额总数（各初中余额之和） */
    private Integer amount;

    /** 按初中明细（汇总证据链 R-H03） */
    private List<TransferBatchDetail> details;
}
