package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 倒挂对比：同一高中第二批（名额分配）与第三批（统招）最低分并排。
 *
 * <p>某一批次无数据时对应字段填「无」，diff 亦为「无」。</p>
 */
@Data
public class InvertedCompareDTO {

    /** 高中编号 */
    private String schoolId;

    /** 高中校名 */
    private String schoolName;

    /** 第二批最低分，无数据为「无」 */
    private Object batch2MinScore;

    /** 第三批最低分，无数据为「无」 */
    private Object batch3MinScore;

    /** 差值（第二批 − 第三批），任一批次无数据时为「无」 */
    private Object diff;
}
