package com.gzhu.admission.dto;

import lombok.Data;

/** 分数分布直方图单档（按 50 分一档）。 */
@Data
public class ScoreRangeDTO {

    /** 分数区间，形如 "700-749" */
    private String range;

    /** 该档已录取人数 */
    private Integer count;
}
