package com.gzhu.admission.dto;

import lombok.Data;

/** 考生录取去向信息。 */
@Data
public class AdmissionInfoDTO {

    /** 录取高中校名 */
    private String schoolName;

    /** 录取批次 */
    private Integer batch;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 投档顺序（全局递增） */
    private Long admitSeq;
}
