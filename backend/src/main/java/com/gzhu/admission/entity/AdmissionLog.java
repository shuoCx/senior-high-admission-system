package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 投档日志（逐轮）。
 *
 * <p>对应表 admission_log。决策 4：逐轮记录当时余额，是落选四类解释
 * （低于控制线/名额已满/资格不符/前批已录取）的唯一数据源——G 的解释类
 * 查询一律走本表，不得自行推算。</p>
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

    /** 跳过原因：名额已满/低于控制线/资格不符/前批已录取 */
    private String reason;

    /** 当时余额（决策 4，任务书 §四.1 明文要求） */
    private Integer balanceAfter;

    /** 末位考生信息（落选解释证据，如 "710分/志愿2/同分序31"） */
    private String lastAdmittedInfo;
}
