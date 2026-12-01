package com.gzhu.admission.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 名额分配子计划（第二批"高中×初中"二维名额本体）。
 *
 * <p>对应表 quota_allocation。UNIQUE(plan_id, junior_id) 兜底
 * 名额二维隔离（R-G01/G02/G03：不同初中的名额不得互相挤占）。</p>
 */
@Data
@TableName("quota_allocation")
public class QuotaAllocation {

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 所属二批计划 */
    private Long planId;

    /** 名额到校的初中编号 */
    private String juniorId;

    /** 分给该初中的名额数 */
    private Integer allocatedQuota;
}
