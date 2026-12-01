package com.gzhu.admission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gzhu.admission.entity.AdmissionResult;

/** 录取结果表 Mapper（UNIQUE(run_id, student_id) 兜底 R-L01） */
public interface AdmissionResultMapper extends BaseMapper<AdmissionResult> {
}
