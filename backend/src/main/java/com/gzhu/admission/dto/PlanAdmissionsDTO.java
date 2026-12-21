package com.gzhu.admission.dto;

import lombok.Data;

import java.util.List;

/** 计划录取名单 + 计划余额信息。 */
@Data
public class PlanAdmissionsDTO {

    /** 计划编号 */
    private Long planId;

    /** 高中校名 */
    private String schoolName;

    /** 批次 */
    private Integer batch;

    /** 计划类别 */
    private Integer category;

    /** 初始名额 */
    private Integer initialQuota;

    /** 转入数 */
    private Integer transferredIn;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;

    /** 录取名单（按 admitSeq 升序） */
    private List<AdmissionEntryDTO> admissions;

    /**
     * 报考本计划但因「前批已录取」而退出的考生（R-H01）。
     *
     * <p>这类考生按 R-H01 在前批被录取后即锁定，退出后续批次，投档时被静默跳过、
     * <b>不写 skip 日志</b>（与 E 封版预期一致，如 SC-08 的 S01）。因此计划名单里
     * 看不到他们，但「为何这个计划没录到高分考生」需要靠本列表解释。</p>
     */
    private List<EarlierBatchAdmittedDTO> earlierBatchAdmitted;
}
