package com.gzhu.admission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gzhu.admission.entity.Application;

/** 志愿表 Mapper（R-D03 同批重复志愿由表 UNIQUE 兜底拒绝） */
public interface ApplicationMapper extends BaseMapper<Application> {
}
