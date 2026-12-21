package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 对照实验中的单次录取结果（契约 §7.3：diffStudents 的 runA结果 / runB结果）。
 */
@Data
public class CompareAdmissionDTO {

    /** 是否被录取 */
    private Boolean admitted;

    /** 录取高中校名（未录取为 null） */
    private String schoolName;

    /** 录取批次（未录取为 null） */
    private Integer batch;

    /** 录取所用志愿序号（未录取为 null） */
    private Integer choiceOrder;

    /** 未录取原因（取最后一条跳过日志的 reason，未录取且无日志为 null） */
    private String unadmittedReason;
}
