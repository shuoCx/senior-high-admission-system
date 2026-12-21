package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 对照实验中的考生差异条目（契约 §7.3：diffStudents）。
 *
 * <p>只列出两次运行结果不同的考生——滑档案例的主角即在此列。</p>
 */
@Data
public class CompareStudentDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** runA 的结果 */
    private CompareAdmissionDTO runA;

    /** runB 的结果 */
    private CompareAdmissionDTO runB;

    /** 变化说明（如「A 未录取 → B 被 X 校第 3 批录取」） */
    private String changeNote;
}
