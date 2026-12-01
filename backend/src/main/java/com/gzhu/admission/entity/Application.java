package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 志愿。
 *
 * <p>对应表 application。决策 3：志愿指向「批次＋高中」（target_school_id），
 * 不存 plan_id——第二批名额隔离在关联条件中自动成立（R-G03）。
 * UNIQUE(student_id, batch, choice_order) 保证同批志愿序号唯一；
 * UNIQUE(student_id, batch, target_school_id) 兜底同批次重复志愿拒绝（R-D03/R-I03，裁决 #3）。</p>
 */
@Data
@TableName("application")
public class Application {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 年度 */
    private Integer year;

    /** 考生编号 */
    private Long studentId;

    /** 批次 */
    private Integer batch;

    /** 志愿序号（上限 1/3/6/6，R-D01） */
    private Integer choiceOrder;

    /** 志愿目标高中编号 */
    private String targetSchoolId;
}
