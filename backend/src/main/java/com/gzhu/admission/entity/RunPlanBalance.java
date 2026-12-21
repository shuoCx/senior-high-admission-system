package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 计划余额（按运行隔离）。
 *
 * <p>对应表 run_plan_balance。提示文件的五张分批余额表统一为本表（决策 1）：
 * 每计划一行；第二批每名额行一行（juniorId 非空）。</p>
 *
 * <p>数据库层兜底的不变量：
 * <ul>
 *   <li>UNIQUE(run_id, plan_id, uk_junior)：uk_junior 为生成列
 *       COALESCE(junior_id,'')，使唯一索引覆盖一/三/四批 junior_id 为 NULL 的行</li>
 *   <li>CHECK(remaining = initial_quota + transferred_in - transferred_out - admitted_count)：
 *       名额守恒（R-L04，含转出项）</li>
 *   <li>CHECK(admitted_count &lt;= initial_quota + transferred_in)：不超额（R-L02）</li>
 * </ul></p>
 *
 * <p>生成列 uk_junior 不映射为实体字段，插入/更新由数据库自动计算。</p>
 */
@Data
@TableName("run_plan_balance")
public class RunPlanBalance {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属运行 */
    private Long runId;

    /** 计划编号 */
    private Long planId;

    /** 名额到校初中编号（仅二批子计划使用，其余批次为 NULL） */
    private String juniorId;

    /** 初始名额（运行开始时快照） */
    private Integer initialQuota;

    /** 转入数（仅三批，R-H06：有效计划数＝初始计划数＋转入数） */
    private Integer transferredIn;

    /**
     * 转出数（一/二批结转走的名额，R-H02/H03）。
     *
     * <p>结转时来源行 {@code transferred_out += amount, remaining -= amount}；
     * 与 R-L04 守恒式 {@code 初始＋转入−转出＝已录取＋剩余} 对应。</p>
     */
    private Integer transferredOut;

    /** 已录取数 */
    private Integer admittedCount;

    /** 计划余额 */
    private Integer remaining;
}
