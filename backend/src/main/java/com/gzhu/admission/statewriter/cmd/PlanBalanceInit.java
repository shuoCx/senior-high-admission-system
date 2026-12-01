package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

/**
 * 余额初始化命令：PlanBalanceInit{planId, juniorId?, initialQuota}。
 *
 * <p>initBalances 使用；每计划一行，二批每名额行一行（juniorId 非空），
 * 其余批次 juniorId 为 null。</p>
 */
@Data
public class PlanBalanceInit {

    /** 计划编号 */
    private Long planId;

    /** 名额到校初中编号（仅二批子计划，可为 null） */
    private String juniorId;

    /** 初始名额（运行开始时快照） */
    private Integer initialQuota;
}
