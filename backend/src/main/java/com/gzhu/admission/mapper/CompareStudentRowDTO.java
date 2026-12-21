package com.gzhu.admission.mapper;

import lombok.Data;

/**
 * 对照实验用的考生行（StatsMapper 的内部投影）。
 */
@Data
public class CompareStudentRowDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 是否被录取（0/1） */
    private Integer admitted;

    /** 录取高中校名（未录取为 null） */
    private String schoolName;

    /** 录取批次（未录取为 null） */
    private Integer batch;

    /** 录取所用志愿序号（未录取为 null） */
    private Integer choiceOrder;
}
