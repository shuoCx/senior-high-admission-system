package com.gzhu.admission.dto;

import lombok.Data;

/** 计划录取名单中的单条记录。 */
@Data
public class AdmissionEntryDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 投档顺序 */
    private Long admitSeq;
}
