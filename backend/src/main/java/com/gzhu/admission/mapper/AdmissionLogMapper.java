package com.gzhu.admission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gzhu.admission.entity.AdmissionLog;

/**
 * 投档日志表 Mapper。
 *
 * <p>契约边界（6.1 三条接口边界）：C 写入 / G 只读——解释类查询
 * （落选四类原因）一律走本表，G 不得自行推算。除 StateWriter 写入外，
 * 本 Mapper 仅供 G 的查询统计 API 只读使用。</p>
 */
public interface AdmissionLogMapper extends BaseMapper<AdmissionLog> {
}
