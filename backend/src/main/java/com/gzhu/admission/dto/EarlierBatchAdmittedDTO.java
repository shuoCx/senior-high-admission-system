package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 计划录取名单中「因前批已录取而退出」的考生（契约 §7.4 · earlierBatchAdmitted）。
 *
 * <p>按 R-H01，考生一旦被前批录取即锁定并退出后续批次。这类考生报考了本计划，
 * 但投档时被静默跳过、不写 skip 日志（与 E 封版预期一致，如 SC-08 的 S01），
 * 因此只能由查询侧按「已被更早批次录取」实时推导。</p>
 */
@Data
public class EarlierBatchAdmittedDTO {

    /** 考生编号 */
    private Long studentId;

    /** 考生姓名 */
    private String name;

    /** 中考总分 */
    private Integer score;

    /** 同分序号 */
    private Integer tieRank;

    /** 前批录取批次号（更早的批次） */
    private Integer earlierBatch;

    /** 前批录取的学校名称 */
    private String earlierSchoolName;
}
