package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 初中（静态基础数据）。
 *
 * <p>对应表 junior_school，主键为业务编号 school_id。</p>
 */
@Data
@TableName("junior_school")
public class JuniorSchool {

    /** 初中编号 */
    @TableId(value = "school_id", type = IdType.INPUT)
    private String schoolId;

    /** 校名 */
    private String name;

    /** 年度 */
    private Integer year;
}
