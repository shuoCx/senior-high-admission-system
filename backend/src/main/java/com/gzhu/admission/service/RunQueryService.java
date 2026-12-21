package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.RunDTO;
import com.gzhu.admission.dto.RunDetailDTO;
import com.gzhu.admission.entity.AdmissionLog;
import com.gzhu.admission.entity.AdmissionResult;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionLogMapper;
import com.gzhu.admission.mapper.AdmissionResultMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 运行只读查询：仅查库统计，不做任何推算。 */
@Service
@RequiredArgsConstructor
public class RunQueryService {

    private final SimulationRunMapper simulationRunMapper;
    private final AdmissionResultMapper admissionResultMapper;
    private final AdmissionLogMapper admissionLogMapper;

    public PageResult<RunDTO> page(Integer page, Integer size) {
        Page<SimulationRun> p = PageSupport.of(page, size);
        simulationRunMapper.selectPage(p, new LambdaQueryWrapper<SimulationRun>()
                .orderByDesc(SimulationRun::getRunId));
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public RunDetailDTO detail(Long runId) {
        SimulationRun run = simulationRunMapper.selectById(runId);
        if (run == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行不存在：" + runId);
        }
        long admittedCount = admissionResultMapper.selectCount(
                new LambdaQueryWrapper<AdmissionResult>().eq(AdmissionResult::getRunId, runId));
        long logCount = admissionLogMapper.selectCount(
                new LambdaQueryWrapper<AdmissionLog>().eq(AdmissionLog::getRunId, runId));

        RunDetailDTO dto = new RunDetailDTO();
        dto.setRunId(run.getRunId());
        dto.setRunNo(run.getRunNo());
        dto.setStatus(run.getStatus());
        dto.setDataVersion(run.getDataVersion());
        dto.setCreatedAt(run.getCreatedAt());
        dto.setParamsJson(run.getParamsJson());
        dto.setAdmittedCount(admittedCount);
        dto.setLogCount(logCount);
        fillProgress(dto, runId, run.getStatus());
        return dto;
    }

    /**
     * 填进度字段（契约 §6「状态+进度：当前批次/轮次、已录人数」）。
     *
     * <p>进度<b>只从真实投档日志推导</b>，不造假：取日志中出现过的最大
     * (batch, choice_round)，即引擎实际推进到的位置；完成态进度恒为 100%。</p>
     */
    private void fillProgress(RunDetailDTO dto, Long runId, Integer status) {
        Integer maxBatch = admissionLogMapper.selectMaxBatch(runId);
        Integer maxRound = maxBatch == null
                ? null
                : admissionLogMapper.selectMaxChoiceRound(runId, maxBatch);
        RunProgress.Snapshot snapshot = RunProgress.of(maxBatch, maxRound, status);
        dto.setCurrentBatch(snapshot.currentBatch());
        dto.setCurrentRound(snapshot.currentRound());
        dto.setProgressPercent(snapshot.progressPercent());
    }

    private RunDTO toDto(SimulationRun run) {
        RunDTO dto = new RunDTO();
        dto.setRunId(run.getRunId());
        dto.setRunNo(run.getRunNo());
        dto.setStatus(run.getStatus());
        dto.setDataVersion(run.getDataVersion());
        dto.setCreatedAt(run.getCreatedAt());
        dto.setParamsJson(run.getParamsJson());
        return dto;
    }
}
