package com.gzhu.admission.statewriter.cmd;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 结转明细行：details[{juniorId, amount}]（仅二批）。
 *
 * <p>二批结转先按高中汇总各初中余额（R-H03），明细行即汇总证据链。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TransferBatchDetail {

    /** 初中编号 */
    private String juniorId;

    /** 该初中剩余名额 */
    private Integer amount;
}
