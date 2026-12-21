package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 投档日志（逐轮）。
 *
 * <p>对应表 admission_log。决策 4：逐轮记录当时余额，是<b>已发生投档决策</b>的
 * 落选解释（名额已满/资格不符/未达计划控制线）的唯一数据源——G 的解释类
 * 查询一律走本表，不得自行推算。</p>
 *
 * <p><b>注意</b>：契约 §7.2 的 unadmittedReason 共五类，但本表只覆盖其中三类——
 * 「低于控制线」的考生从未进入候选池（FAQ-04 裁决：不写 skip 日志），
 * 「前批已录取」的考生在后续批次被静默跳过（同样不写日志）。
 * 这两类由服务端按本次 run 的 L 与前批录取记录实时判定，见契约 §7.2.1。</p>
 *
 * <p>轮次坐标即 (batch, grad_level, choice_round) 三列（引擎设计决策 2）；
 * 只记「该轮实际处理的考生」，空轮不记。last_admitted_info 为落地新增列，
 * 承接契约 SkipCmd.lastAdmittedInfo 末位考生信息。</p>
 */
@Data
@TableName("admission_log")
public class AdmissionLog {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属运行 */
    private Long runId;

    /** run 内全局处理顺序（由 StateWriterImpl 按 run 递增分配） */
    private Long seq;

    /** 批次 */
    private Integer batch;

    /** 梯度层级（第一批固定 0） */
    private Integer gradLevel;

    /** 志愿轮次 */
    private Integer choiceRound;

    /** 计划编号 */
    private Long planId;

    /** 名额到校初中编号（仅二批） */
    private String juniorId;

    /** 考生编号 */
    private Long studentId;

    /** 1=录取 2=跳过 */
    private Integer action;

    /**
     * 跳过原因：名额已满 / 不在自招资格名单 / 未达计划控制线（须严格大于 N）。
     *
     * <p>不含「低于控制线」「前批已录取」——这两类不产生投档决策，故不写本列，
     * 由服务端实时判定（契约 §7.2.1）。</p>
     */
    private String reason;

    /** 当时余额（决策 4，任务书 §四.1 明文要求） */
    private Integer balanceAfter;

    /** 末位考生信息（落选解释证据，如 "710分/志愿2/同分序31"） */
    private String lastAdmittedInfo;
}
