package com.gzhu.admission.statewriter.cmd;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运行摘要：RunSummary{admittedCount, unadmittedCount, ...}。
 *
 * <p>finish 使用（契约 S6：finish 触发统计生成；run 状态迁移为
 * 「完成」，此后该 run 输入只读）。实现侧额外做数据一致性复核
 * （R-L04 名额守恒 / R-L02 不超额 / R-L05 汇总与明细一致），
 * 复核不过抛 StateWriteException，运行置失败。</p>
 */
@Data
public class RunSummary {

    /** 录取总人数（引擎内存态汇总） */
    private Long admittedCount;

    /** 未录取总人数 */
    private Long unadmittedCount;

    /** 参与运行的计划数（可选） */
    private Integer planCount;

    /** 结束时间（可选） */
    private LocalDateTime finishedAt;
}
