package com.gzhu.admission.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 模拟运行详情 DTO，附进度统计。
 *
 * <p>进度字段（契约 §6「状态+进度：当前批次/轮次、已录人数」）全部由
 * {@code RunQueryService} 从<b>真实落库数据</b>推导，<b>不做任何假进度</b>：</p>
 * <ul>
 *   <li>{@code currentBatch} / {@code currentRound}：取 {@code admission_log} 中
 *       最大 {@code (batch, choice_round)} 的那一轮，即投档实际推进到的位置；</li>
 *   <li>{@code progressPercent}：按「已完成轮次 / 总轮次」计算，
 *       总轮次由存档参数推导（梯度档数 × 志愿上限，见 {@code RunProgress}）。</li>
 * </ul>
 *
 * <p>注意：当前 {@code POST /api/runs} 是<b>同步执行</b>——接口返回即投档结束，
 * 因此正常路径下 {@code status} 恒为 2（完成），进度为 100%。
 * 进度字段对「运行中」状态的 run 仍然有意义：引擎中途抛错置为失败时，
 * 可从日志看到它停在了哪一批哪一轮，用于定位。</p>
 */
@Data
public class RunDetailDTO {

    private Long runId;

    private String runNo;

    private Integer status;

    private Integer dataVersion;

    private LocalDateTime createdAt;

    private String paramsJson;

    /** 已录取人数（admission_result 计数） */
    private Long admittedCount;

    /** 投档日志条数（admission_log 计数） */
    private Long logCount;

    /** 当前投档批次（1~4）；无任何投档痕迹时为 null */
    private Integer currentBatch;

    /** 当前批次内的投档轮次（志愿序号）；无任何投档痕迹时为 null */
    private Integer currentRound;

    /** 投档进度百分比（0~100，整数）；无任何投档痕迹时为 0 */
    private Integer progressPercent;
}
