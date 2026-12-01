package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

/**
 * 结转命令：TransferCmd{runId, fromPlanId, toPlanId, amount}。
 *
 * <p>第一批结束（一→三）由引擎调用。契约 S3 / R-H08：幂等——
 * 同一 (runId, fromPlanId) 只成功一次，重复执行不加额。</p>
 */
@Data
public class TransferCmd {

    /** 所属运行 */
    private Long runId;

    /** 来源：第一批计划 */
    private Long fromPlanId;

    /** 去向：本校第三批统招计划（R-H02） */
    private Long toPlanId;

    /** 结转名额数（第一批剩余余额） */
    private Integer amount;
}
