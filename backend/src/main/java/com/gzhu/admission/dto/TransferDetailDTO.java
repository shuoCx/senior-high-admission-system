package com.gzhu.admission.dto;

import lombok.Data;

/** 结转明细（仅二批，按初中）。 */
@Data
public class TransferDetailDTO {

    /** 所属结转流水 */
    private Long transferId;

    /** 初中编号 */
    private String juniorId;

    /** 初中校名 */
    private String juniorName;

    /** 该初中结转名额 */
    private Integer amount;
}
