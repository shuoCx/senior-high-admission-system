package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 录取结果。
 *
 * <p>对应表 admission_result。UNIQUE(run_id, student_id) 在数据库层
 * 兜底 R-L01（每名考生每次模拟最多录取一次，一票否决红线）。</p>
 */
@Data
@TableName("admission_result")
public class AdmissionResult {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属运行 */
    private Long runId;

    /** 考生编号 */
    private Long studentId;

    /** 录取计划编号 */
    private Long planId;

    /** 录取批次 */
    private Integer batch;

    /** 录取所用志愿序号 */
    private Integer choiceOrder;

    /** 投档顺序（全局递增） */
    private Long admitSeq;
}
