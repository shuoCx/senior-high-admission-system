package com.gzhu.admission.statewriter.cmd;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 结转明细行：details[{planId, juniorId, amount}]（仅二批）。
 *
 * <p>二批结转先按高中汇总各初中余额（R-H03），明细行即汇总证据链。</p>
 *
 * <p><b>planId 的必要性</b>：二批的余额行按「高中×初中」拆分，落在<b>名额行自己的计划编号</b>
 * 上（如 1201/1202），而结转流水的 {@code from_plan_id} 记的是<b>父计划号</b>（如 1200，
 * FAQ-06 已裁决）。因此仅凭「父计划号 + 初中编号」无法定位来源余额行，必须在明细里带上
 * 名额行编号，才能精确执行来源侧的「转出」更新（{@code transferred_out += amount,
 * remaining -= amount}），使 R-L04「初始＋转入−转出＝已录取＋剩余」在结转后依然成立。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TransferBatchDetail {

    /**
     * 名额行自己的计划编号（余额行 plan_id，如 1201/1202）。
     *
     * <p>为 null 时落库侧回退用父计划号定位（仅当余额行直接落在父计划上时成立）。</p>
     */
    private Long planId;

    /** 初中编号 */
    private String juniorId;

    /** 该初中剩余名额 */
    private Integer amount;

    /** 兼容构造：只给初中与名额（planId 留空，由落库侧回退定位） */
    public TransferBatchDetail(String juniorId, Integer amount) {
        this(null, juniorId, amount);
    }
}
