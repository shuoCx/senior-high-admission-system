package com.gzhu.admission.dto;

import lombok.Data;

/** 录取名单导出行（P1-6）。 */
@Data
public class AdmissionExportRowDTO {

    private Long studentId;

    private String studentName;

    private String juniorName;

    private Integer score;

    private Integer tieRank;

    private Integer batch;

    private Integer category;

    private String schoolName;

    private Long planId;

    private Integer choiceOrder;

    private Integer admitSeq;
}
