package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/** 结转流水 + 明细。 */
@Data
public class TransferDTO {

    /** 结转流水号 */
    private Long transferId;

    /** 来源计划编号 */
    private Long fromPlanId;

    /** 去向计划编号 */
    private Long toPlanId;

    /** 来源高中校名 */
    private String fromSchoolName;

    /** 去向高中校名 */
    private String toSchoolName;

    /** 来源计划批次 */
    private Integer fromBatch;

    /** 去向计划批次 */
    private Integer toBatch;

    /** 结转名额数 */
    private Integer amount;

    /** 结转明细（按 transfer_id 分组，可为空列表） */
    private List<TransferDetailDTO> details;
}
