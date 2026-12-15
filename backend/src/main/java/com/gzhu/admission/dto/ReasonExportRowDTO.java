package com.gzhu.admission.dto;

import lombok.Data;

/** 未录取原因导出行（P1-6，原因只取 admission_log.reason）。 */
@Data
public class ReasonExportRowDTO {

    private Long studentId;

    private String studentName;

    private String juniorName;

    private Integer score;

    /** 最后一次被跳过时日志记录的原因 */
    private String reason;
}
