package com.gzhu.admission.dto;

import lombok.Data;

/**
 * 逐轮投档记录（admission_log 只读展示）。
 *
 * <p>reason / lastAdmittedInfo 直接取自日志，不自行推算落选原因。</p>
 */
@Data
public class TraceItemDTO {

    /** 批次 */
    private Integer batch;

    /** 梯度层级（第一批固定 0） */
    private Integer gradLevel;

    /** 志愿轮次 */
    private Integer choiceRound;

    /** 目标高中校名（可空） */
    private String targetSchool;

    /** 处理动作：录取 / 跳过 */
    private String actionText;

    /** 跳过原因（可直接展示的原始证据） */
    private String reason;

    /** 当时计划余额 */
    private Integer balanceAfter;

    /** 末位考生信息 */
    private String lastAdmittedInfo;
}
