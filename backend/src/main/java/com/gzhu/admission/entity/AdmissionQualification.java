package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 自主招生资格。
 *
 * <p>对应表 admission_qualification。UNIQUE(high_school_id, exam_rank)
 * 兜底考核排名校内唯一（R-F03），保证第一批按考核排名录取顺序自洽。</p>
 */
@Data
@TableName("admission_qualification")
public class AdmissionQualification {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 考生编号 */
    private Long studentId;

    /** 高中编号 */
    private String highSchoolId;

    /** 资格状态 */
    private Integer qualified;

    /** 考核排名（校内唯一，R-F03） */
    private Integer examRank;
}
