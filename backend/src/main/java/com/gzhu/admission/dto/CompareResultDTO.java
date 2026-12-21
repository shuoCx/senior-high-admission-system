package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/**
 * 对照实验结果（契约 §7.3：GET /api/runs/{idA}/compare/{idB}）。
 *
 * <p>H 的滑档对照演示直接依赖本 DTO：diffStudents 只列两次结果不同的考生，
 * planDiff 给计划层面的名额占用差异。</p>
 */
@Data
public class CompareResultDTO {

    /** runA 摘要 */
    private CompareRunDTO runA;

    /** runB 摘要 */
    private CompareRunDTO runB;

    /** 结果不同的考生（滑档案例主角） */
    private List<CompareStudentDTO> diffStudents;

    /** 两次结果一致的考生数 */
    private Long unchangedCount;

    /** 计划层面差异 */
    private List<ComparePlanDTO> planDiff;
}
