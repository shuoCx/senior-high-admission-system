package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.SimulationRunMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 快照只读守卫：存在已完成的模拟运行时，静态数据禁止再修改（R-J02）。
 */
@Service
@RequiredArgsConstructor
public class SnapshotGuard {

    private final SimulationRunMapper simulationRunMapper;

    /** 所有写操作落库前调用。 */
    public void assertEditable() {
        Long count = simulationRunMapper.selectCount(
                new LambdaQueryWrapper<SimulationRun>().eq(SimulationRun::getStatus, 2));
        if (count != null && count > 0) {
            throw new BizException(ErrorCode.SNAPSHOT_LOCKED, "该数据已被运行快照引用，禁止修改");
        }
    }
}
