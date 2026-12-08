package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/** 考生录取去向 + 逐轮处理记录（结果查询）。 */
@Data
public class StudentResultDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 所属初中校名 */
    private String juniorName;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 是否已被录取 */
    private Boolean admitted;

    /** 录取去向（未录取时为 null） */
    private AdmissionInfoDTO admission;

    /** 逐轮投档记录（按 seq 升序） */
    private List<TraceItemDTO> trace;

    /** 未录取原因（最后一条跳过日志的 reason，否则 null） */
    private String unadmittedReason;
}
