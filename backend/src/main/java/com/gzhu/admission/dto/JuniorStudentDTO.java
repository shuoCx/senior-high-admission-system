package com.gzhu.admission.dto;

import lombok.Data;

/** 初中考生录取情况。 */
@Data
public class JuniorStudentDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 是否已被录取 */
    private Boolean admitted;

    /** 录取高中校名（未录取为 null） */
    private String schoolName;

    /** 录取批次（未录取为 null） */
    private Integer batch;

    /** 录取志愿序号（未录取为 null） */
    private Integer choiceOrder;

    /** 投档顺序（未录取为 null） */
    private Long admitSeq;
}
