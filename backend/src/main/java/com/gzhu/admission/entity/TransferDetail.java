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
 */
@Data
@TableName("transfer_detail")
public class TransferDetail {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属结转流水 */
    private Long transferId;

    /** 初中编号 */
    private String juniorId;

    /** 该初中剩余名额（汇总证据链） */
    private Integer amount;
}
