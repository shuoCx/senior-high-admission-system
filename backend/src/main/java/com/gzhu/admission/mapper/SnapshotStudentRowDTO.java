package com.gzhu.admission.mapper;

import lombok.Data;

/**
 * 某次运行下考生的录取去向 + 最后一条跳过原因（快照固化用的一次性查询结果）。
 *
 * <p>字段与 CompareStudentRowDTO 对齐，额外带 unadmittedReason——
 * 快照要在运行结束那一刻把「为什么没录上」固定下来，
 * 否则重置之后 admission_log 也会被清空。</p>
 */
@Data
public class SnapshotStudentRowDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 是否被录取（1=是 0=否） */
    private Integer admitted;

    /** 录取高中校名 */
    private String schoolName;

    /** 录取批次 */
    private Integer batch;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 最后一条跳过日志的原因（未录取者才有） */
    private String unadmittedReason;
}
