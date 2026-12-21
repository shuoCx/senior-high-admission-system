package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 结转明细（仅二批，按初中）。
 *
 * <p>对应表 transfer_detail。二批结转先按高中汇总各初中剩余名额
 * （R-H03），明细行即汇总证据链。UNIQUE(transfer_id, junior_id)。</p>
 *
 * <p><b>planId</b>：名额行自己的计划编号（二批余额行落在这里，如 1201/1202）。
 * 结转流水的 {@code from_plan_id} 记的是父计划（如 1200，FAQ-06 已裁决），
 * 故来源侧「转出」定位需要靠本列还原到具体名额行；为 null 表示该余额行落在父计划上。</p>
 */
@Data
@TableName("transfer_detail")
public class TransferDetail {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属结转流水 */
    private Long transferId;

    /** 名额行编号（二批余额行定位用；null 表示余额行落在父计划上） */
    private Long planId;

    /** 初中编号 */
    private String juniorId;

    /** 该初中剩余名额（汇总证据链） */
    private Integer amount;
}
