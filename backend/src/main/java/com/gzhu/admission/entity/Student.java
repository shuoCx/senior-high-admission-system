package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 考生（静态基础数据）。
 *
 * <p>对应表 student。注意：录取状态不放本表——按 run 隔离后由
 * admission_result 统一维护（database-design.md v1.0 决策 1），
 * 表内 UNIQUE(total_score, tie_rank) 兜底同分序号唯一（R-E06/R-I05）。</p>
 */
@Data
@TableName("student")
public class Student {

    /** 考生编号 */
    @TableId(value = "student_id", type = IdType.AUTO)
    private Long studentId;

    /** 虚构姓名 */
    private String name;

    /** 所属初中编号 */
    private String juniorId;

    /** 中考总分＝投档分（R-A03：不考虑政策加分） */
    private Integer totalScore;

    /** 同分序号，数值越小优先（R-E06） */
    private Integer tieRank;
}
