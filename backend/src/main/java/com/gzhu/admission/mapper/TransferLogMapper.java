package com.gzhu.admission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gzhu.admission.entity.TransferLog;

/** 结转流水表 Mapper（UNIQUE(run_id, from_plan_id) 兜底 R-H08 幂等） */
public interface TransferLogMapper extends BaseMapper<TransferLog> {
}
