package com.gzhu.admission.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gzhu.admission.entity.AdmissionLog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 投档日志表 Mapper。
 *
 * <p>契约边界（6.1 三条接口边界）：C 写入 / G 只读——解释类查询
 * （落选四类原因）一律走本表，G 不得自行推算。除 StateWriter 写入外，
 * 本 Mapper 仅供 G 的查询统计 API 只读使用。</p>
 */
public interface AdmissionLogMapper extends BaseMapper<AdmissionLog> {

    /**
     * 本次运行推进到的最大 (batch, choice_round)——投档进度的唯一数据源。
     *
     * <p>「当前批次 / 当前轮次」定义为引擎<b>实际写过日志</b>的最大坐标：
     * 先按 batch 取最大批次，再在该批次内取最大 choice_round，
     * 两者合成「停在哪一批哪一轮」。</p>
     *
     * <p>注意：一批的日志 grad_level 恒为 0（走考核排名不走梯度，R-F01），
     * 故进度坐标只用 (batch, choice_round)，不用梯度档数。</p>
     *
     * @param runId 运行标识
     * @return 长度为 2 的数组：{maxBatch, maxRound}；无日志时两元素均为 null
     */
    @Select("SELECT MAX(batch) FROM admission_log WHERE run_id = #{runId}")
    Integer selectMaxBatch(@Param("runId") Long runId);

    /** 同 {@link #selectMaxBatch}，取该批次内的最大志愿序号。 */
    @Select("SELECT MAX(choice_round) FROM admission_log WHERE run_id = #{runId} AND batch = #{batch}")
    Integer selectMaxChoiceRound(@Param("runId") Long runId, @Param("batch") Integer batch);
}
