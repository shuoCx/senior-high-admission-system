package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 高中（静态基础数据）。
 *
 * <p>对应表 high_school。grade_type：1=示范性（第三批）、2=非示范（第四批）；
 * recruit_batch：统招接收批次 3 或 4（R-C03：每所高中只在第三或第四批之一设置统招计划）。</p>
 */
@Data
@TableName("high_school")
public class HighSchool {

    /** 高中编号 */
    @TableId(value = "school_id", type = IdType.INPUT)
    private String schoolId;

    /** 校名 */
    private String name;

    /** 1=示范性（第三批） 2=非示范（第四批） */
    private Integer gradeType;

    /** 统招接收批次 3 或 4（R-C03） */
    private Integer recruitBatch;

    /** 年度 */
    private Integer year;
}
