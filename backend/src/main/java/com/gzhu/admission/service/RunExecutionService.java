package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.RunCreateRequest;
import com.gzhu.admission.dto.RunExecuteDTO;
import com.gzhu.admission.dto.RunParamsDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.engine.AdmissionEngine;
import com.gzhu.admission.engine.EngineException;
import com.gzhu.admission.engine.RunContext;
import com.gzhu.admission.engine.RunResult;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.AdmissionQualification;
import com.gzhu.admission.entity.Application;
import com.gzhu.admission.entity.QuotaAllocation;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.entity.Student;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.AdmissionQualificationMapper;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.QuotaAllocationMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.StudentMapper;
import com.gzhu.admission.statewriter.StateWriteException;
import com.gzhu.admission.statewriter.StateWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 投档执行服务：REST 层与引擎之间的装配层。
 *
 * <p>一次 {@link #execute(RunCreateRequest)} 完成「读库 → 组装 RunContext → 引擎投档 →
 * 落库」的完整链路（契约 §6 POST /api/runs）：</p>
 * <ol>
 *   <li>参数校验：G1 / Δ / L 的取值关系（g1 ≥ l、delta &gt; 0），不通过返回 400；</li>
 *   <li>读库组装 {@link RunContext}：考生 / 计划（含二批名额行）/ 志愿 / 自招资格；</li>
 *   <li>调用引擎的运行前校验（R-I01~R-I05），不通过直接返回 1001~1005，
 *       <b>此时尚未创建 run</b>，不产生垃圾运行记录（R-I06 不启动投档）；</li>
 *   <li>创建 {@code simulation_run}（status=进行中），存档 params_json（R-J01）与 data_version（R-J02）；</li>
 *   <li>调用 {@link AdmissionEngine#execute(RunContext)}：引擎自行 initBalances，
 *       结束后由 StateWriter.finish 做一致性复核并把 run 迁移为「完成」；</li>
 *   <li>任一异常即把 run 置「失败」（契约 S5 宁停勿错），再转成统一响应体抛出。</li>
 * </ol>
 *
 * <p><b>本方法不加 {@code @Transactional}</b>：StateWriter 各方法自带事务边界
 * （admit 三写合一同事务、skip 批量缓冲独立提交），外层再包事务会破坏
 * 「逐条提交 + finish 复核」的语义，15 万规模下也无法承受整 run 一个事务。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RunExecutionService {

    /** simulation_run.status：1=进行中 2=完成 3=失败 */
    private static final int STATUS_RUNNING = 1;
    private static final int STATUS_FAILED = 3;

    /** 中考总分上限（与引擎 R-I02、StudentService 对齐） */
    private static final int MAX_SCORE = 750;

    private final StudentMapper studentMapper;
    private final AdmissionPlanMapper admissionPlanMapper;
    private final ApplicationMapper applicationMapper;
    private final AdmissionQualificationMapper qualificationMapper;
    private final QuotaAllocationMapper quotaAllocationMapper;
    private final SimulationRunMapper simulationRunMapper;
    private final StateWriter stateWriter;
    private final ObjectMapper objectMapper;
    private final RunSnapshotService runSnapshotService;

    /**
     * 创建并执行一次完整投档。
     *
     * @param request 规则参数 {g1, delta, l}
     * @return 运行标识与录取统计
     * @throws BizException 参数非法（400）、输入校验不通过（1001~1005）、落库失败（500）
     */
    public RunExecuteDTO execute(RunCreateRequest request) {
        validateParams(request);

        RunContext ctx = buildContext(request);

        // R-I06：运行前校验不通过不得启动投档，也不得留下运行记录
        AdmissionEngine engine = new AdmissionEngine();
        try {
            engine.validate(ctx);
        } catch (EngineException e) {
            throw new BizException(mapEngineCode(e.getCode()), e.getMessage());
        }

        SimulationRun run = createRun(request);
        ctx.setRunId(run.getRunId());

        try {
            RunResult result = engine.execute(ctx);
            // 固化运行结果快照：快照不随「重置演示数据」删除，是跨数据版本对照的唯一依据
            try {
                runSnapshotService.capture(run, toParams(request), request.getDataLabel());
            } catch (Exception e) {
                // 快照固化失败不影响本次运行结果，只记日志
                log.warn("运行快照固化失败（不影响本次运行结果）：runId={} {}",
                        run.getRunId(), e.getMessage());
            }
            return toDto(run, request, result);
        } catch (EngineException e) {
            markFailed(run.getRunId());
            throw new BizException(mapEngineCode(e.getCode()), e.getMessage());
        } catch (StateWriteException e) {
            // 契约 S5：落库失败立即中止，不重试、不降级
            markFailed(run.getRunId());
            log.error("投档落库失败，run 已置失败：runId={}", run.getRunId(), e);
            throw new BizException(ErrorCode.SYSTEM_ERROR, "投档落库失败，运行已中止：" + e.getMessage());
        } catch (RuntimeException e) {
            markFailed(run.getRunId());
            log.error("投档执行异常，run 已置失败：runId={}", run.getRunId(), e);
            throw new BizException(ErrorCode.SYSTEM_ERROR, "投档执行失败：" + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // 1. 参数校验
    // ------------------------------------------------------------------

    private void validateParams(RunCreateRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "请求体不能为空");
        }
        Integer g1 = request.getG1();
        Integer delta = request.getDelta();
        Integer l = request.getL();
        if (g1 == null || delta == null || l == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "规则参数 g1 / delta / l 均不能为空");
        }
        if (delta <= 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "梯度间隔 delta 必须为正数：" + delta);
        }
        if (l < 0) {
            throw new BizException(ErrorCode.BAD_REQUEST, "最低控制线 l 不能为负：" + l);
        }
        if (g1 < l) {
            throw new BizException(ErrorCode.BAD_REQUEST,
                    "第一梯度线 g1 不能低于最低控制线 l：" + g1 + " < " + l);
        }
        if (g1 > MAX_SCORE) {
            throw new BizException(ErrorCode.BAD_REQUEST, "第一梯度线 g1 不能超过 " + MAX_SCORE + "：" + g1);
        }
    }

    // ------------------------------------------------------------------
    // 2. 读库组装 RunContext
    // ------------------------------------------------------------------

    private RunContext buildContext(RunCreateRequest request) {
        List<Student> students = studentMapper.selectList(
                new LambdaQueryWrapper<Student>().orderByAsc(Student::getStudentId));
        if (students.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "库中无考生数据，无法投档");
        }

        List<AdmissionPlan> plans = admissionPlanMapper.selectList(
                new LambdaQueryWrapper<AdmissionPlan>().orderByAsc(AdmissionPlan::getPlanId));
        if (plans.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PLAN, "库中无招生计划，无法投档");
        }

        List<Application> choices = applicationMapper.selectList(
                new LambdaQueryWrapper<Application>()
                        .orderByAsc(Application::getStudentId)
                        .orderByAsc(Application::getBatch)
                        .orderByAsc(Application::getChoiceOrder));

        List<AdmissionQualification> qualifications = qualificationMapper.selectList(
                new LambdaQueryWrapper<AdmissionQualification>()
                        .orderByAsc(AdmissionQualification::getId));

        RunContext ctx = new RunContext();
        ctx.setStudents(students.stream().map(RunExecutionService::toStudentDto).toList());
        ctx.setPlans(toPlanDtos(plans));
        ctx.setChoices(choices.stream().map(RunExecutionService::toChoiceDto).toList());
        ctx.setQualifications(qualifications.stream().map(RunExecutionService::toQualificationDto).toList());
        ctx.setStateWriter(stateWriter);
        ctx.setG1(request.getG1());
        ctx.setDelta(request.getDelta());
        ctx.setMinLine(request.getL());
        return ctx;
    }

    /**
     * 计划 DTO 组装：二批计划挂上名额分配子行。
     *
     * <p>名额行的 {@code planId} 沿用 {@code quota_allocation.plan_id}（即父计划编号），
     * 引擎据此建 {@code (plan_id, junior_id)} 余额行，与 run_plan_balance 的外键一致；
     * 二批结转的 from_plan_id 记父计划（R-H03 / OPEN-06）。</p>
     */
    private List<PlanDTO> toPlanDtos(List<AdmissionPlan> plans) {
        List<Long> batch2Ids = plans.stream()
                .filter(p -> p.getBatch() != null && p.getBatch() == 2)
                .map(AdmissionPlan::getPlanId)
                .toList();

        Map<Long, List<QuotaAllocationDTO>> quotaByPlan = batch2Ids.isEmpty()
                ? Map.of()
                : quotaAllocationMapper.selectList(new LambdaQueryWrapper<QuotaAllocation>()
                        .in(QuotaAllocation::getPlanId, batch2Ids)
                        .orderByAsc(QuotaAllocation::getId))
                .stream()
                .map(RunExecutionService::toQuotaDto)
                .collect(Collectors.groupingBy(QuotaAllocationDTO::getPlanId));

        return plans.stream().map(plan -> {
            PlanDTO dto = new PlanDTO();
            dto.setPlanId(plan.getPlanId());
            dto.setYear(plan.getYear());
            dto.setHighSchoolId(plan.getHighSchoolId());
            dto.setBatch(plan.getBatch());
            dto.setCategory(plan.getCategory());
            dto.setInitialQuota(plan.getInitialQuota());
            dto.setControlLine(plan.getControlLine());
            if (plan.getBatch() != null && plan.getBatch() == 2) {
                dto.setQuotaAllocations(quotaByPlan.getOrDefault(plan.getPlanId(), List.of()));
            }
            return dto;
        }).toList();
    }

    // ------------------------------------------------------------------
    // 3. 运行记录
    // ------------------------------------------------------------------

    private SimulationRun createRun(RunCreateRequest request) {
        SimulationRun run = new SimulationRun();
        run.setRunNo(null);
        run.setParamsJson(toParamsJson(request));
        run.setDataVersion(request.getDataVersion() == null ? 1 : request.getDataVersion());
        run.setStatus(STATUS_RUNNING);
        run.setCreatedAt(LocalDateTime.now());
        simulationRunMapper.insert(run);

        // run_no 用自增主键补齐为可读编号：RUN-000012
        String runNo = String.format("RUN-%06d", run.getRunId());
        run.setRunNo(runNo);
        simulationRunMapper.updateById(run);
        return run;
    }

    /** run 置失败（契约 S5）：只从「进行中」迁移，已完成的 run 不回退。 */
    private void markFailed(Long runId) {
        simulationRunMapper.update(null, new UpdateWrapper<SimulationRun>()
                .eq("run_id", runId)
                .eq("status", STATUS_RUNNING)
                .set("status", STATUS_FAILED));
    }

    private String toParamsJson(RunCreateRequest request) {
        RunParamsDTO params = new RunParamsDTO();
        params.setG1(request.getG1());
        params.setDelta(request.getDelta());
        params.setL(request.getL());
        try {
            return objectMapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            throw new BizException(ErrorCode.SYSTEM_ERROR, "规则参数存档失败：" + e.getMessage());
        }
    }

    /** 规则参数 DTO（供快照判定「低于最低控制线」使用）。 */
    private RunParamsDTO toParams(RunCreateRequest request) {
        RunParamsDTO params = new RunParamsDTO();
        params.setG1(request.getG1());
        params.setDelta(request.getDelta());
        params.setL(request.getL());
        return params;
    }

    // ------------------------------------------------------------------
    // 4. 结果与错误码映射
    // ------------------------------------------------------------------

    private RunExecuteDTO toDto(SimulationRun run, RunCreateRequest request, RunResult result) {
        RunExecuteDTO dto = new RunExecuteDTO();
        dto.setRunId(run.getRunId());
        dto.setRunNo(run.getRunNo());
        dto.setStatus(2);
        dto.setAdmittedCount(result.getAdmittedCount());
        dto.setUnadmittedCount(result.getUnadmittedCount());
        dto.setDataVersion(run.getDataVersion());

        RunParamsDTO params = new RunParamsDTO();
        params.setG1(request.getG1());
        params.setDelta(request.getDelta());
        params.setL(request.getL());
        dto.setParams(params);
        return dto;
    }

    /** 引擎校验枚举 → REST 业务码（契约 §5：1001~1005）。 */
    private int mapEngineCode(EngineException.Code code) {
        if (code == null) {
            return ErrorCode.BAD_REQUEST;
        }
        return switch (code) {
            case DUPLICATE_STUDENT -> ErrorCode.DUPLICATE_STUDENT;
            case INVALID_SCORE -> ErrorCode.ILLEGAL_SCORE;
            case DUPLICATE_CHOICE -> ErrorCode.DUPLICATE_CHOICE;
            case INVALID_PLAN -> ErrorCode.INVALID_PLAN;
            case DUPLICATE_TIE_RANK -> ErrorCode.DUPLICATE_TIE_RANK;
        };
    }

    // ------------------------------------------------------------------
    // 实体 → DTO
    // ------------------------------------------------------------------

    private static StudentDTO toStudentDto(Student entity) {
        StudentDTO dto = new StudentDTO();
        dto.setStudentId(entity.getStudentId());
        dto.setName(entity.getName());
        dto.setJuniorId(entity.getJuniorId());
        dto.setTotalScore(entity.getTotalScore());
        dto.setTieRank(entity.getTieRank());
        return dto;
    }

    private static ChoiceDTO toChoiceDto(Application entity) {
        ChoiceDTO dto = new ChoiceDTO();
        dto.setId(entity.getId());
        dto.setYear(entity.getYear());
        dto.setStudentId(entity.getStudentId());
        dto.setBatch(entity.getBatch());
        dto.setChoiceOrder(entity.getChoiceOrder());
        dto.setTargetSchoolId(entity.getTargetSchoolId());
        return dto;
    }

    private static QualificationDTO toQualificationDto(AdmissionQualification entity) {
        QualificationDTO dto = new QualificationDTO();
        dto.setId(entity.getId());
        dto.setStudentId(entity.getStudentId());
        dto.setHighSchoolId(entity.getHighSchoolId());
        dto.setQualified(entity.getQualified());
        dto.setExamRank(entity.getExamRank());
        return dto;
    }

    private static QuotaAllocationDTO toQuotaDto(QuotaAllocation entity) {
        QuotaAllocationDTO dto = new QuotaAllocationDTO();
        dto.setId(entity.getId());
        dto.setPlanId(entity.getPlanId());
        dto.setJuniorId(entity.getJuniorId());
        dto.setAllocatedQuota(entity.getAllocatedQuota());
        return dto;
    }
}
