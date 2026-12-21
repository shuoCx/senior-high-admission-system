package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 录取引擎顶层入口（B · 引擎核心）。
 *
 * <p>一次 {@link #execute(RunContext)} 即一次完整模拟：</p>
 * <ol>
 *   <li>3.0 输入校验（R-I01~I05）：不通过直接抛 {@link EngineException}，不启动投档（R-I06）；</li>
 *   <li>{@code initBalances} 初始化全部余额行（R-J01 快照，契约 §3.0）；</li>
 *   <li>批次轮转：第一批 → 结转① → 第二批 → 结转② → 第三批 → 第四批；</li>
 *   <li>{@code finish(runId, summary)} 触发统计生成并做汇总复核（契约 S6）。</li>
 * </ol>
 */
public class AdmissionEngine {

    /** 中考总分合法区间（与 StudentService 的 0~750 对齐；R-I02 非法分数） */
    private static final int MIN_SCORE = 0;
    private static final int MAX_SCORE = 750;

    /**
     * 生产入口：引擎在投档前调用 {@code stateWriter.initBalances}（R-J01）。
     */
    public RunResult execute(RunContext ctx) {
        return execute(ctx, true);
    }

    /**
     * 测试适配器入口：{@code writer} 已由 {@code InMemoryStateWriter.seeded(catalog)} 预置余额
     * （R-J01 快照已建），不再重复调用 {@code initBalances}。
     *
     * <p>为什么需要它：{@code InMemoryStateWriter.seeded} 已经调用过一次 initBalances，
     * 重复调用会抛「initBalances 重复调用：余额已初始化并封版」——见 {@code EngineUnderTest} 的调用约定。</p>
     */
    public RunResult executePrepared(RunContext ctx) {
        return execute(ctx, false);
    }

    private RunResult execute(RunContext ctx, boolean initBalances) {
        Objects.requireNonNull(ctx, "RunContext 不能为空");
        StateWriter stateWriter = ctx.getStateWriter();
        if (stateWriter == null) {
            throw new IllegalArgumentException("RunContext.stateWriter 不能为空");
        }
        Long runId = ctx.getRunId();
        if (runId == null) {
            throw new IllegalArgumentException("RunContext.runId 不能为空");
        }
        Integer g1 = ctx.getG1();
        Integer delta = ctx.getDelta();
        Integer minLine = ctx.getMinLine();
        if (g1 == null || delta == null || minLine == null) {
            throw new IllegalArgumentException("RunContext 缺少参数：g1 / delta / minLine 均不能为空");
        }
        if (delta <= 0) {
            throw new IllegalArgumentException("梯度间隔 delta 必须为正数：" + delta);
        }
        if (minLine < 0) {
            throw new IllegalArgumentException("最低控制线 L 不能为负：" + minLine);
        }
        if (g1 < minLine) {
            throw new IllegalArgumentException("第一梯度线 G1 不能低于最低控制线 L：" + g1 + " < " + minLine);
        }

        // R-I06：运行前校验不通过不得启动投档（也不能先 initBalances）
        validate(ctx);

        Map<String, Integer> balances = new LinkedHashMap<>();
        List<PlanBalanceInit> inits = new ArrayList<>();

        if (ctx.getPlans() != null) {
            for (PlanDTO plan : ctx.getPlans()) {
                if (plan.getBatch() == 2 && plan.getQuotaAllocations() != null
                        && !plan.getQuotaAllocations().isEmpty()) {
                    // 二批：按「高中×初中」名额行切余额；余额键 = (名额行 planId, juniorId)
                    // 注意用 qa.planId（名额行自己的计划编号）而不是父计划编号——二批录取记录、
                    // 余额行都落在名额行上（E 的 SC-05/SC-06 预期 CSV：计划 1201/1202 + juniorId）
                    for (QuotaAllocationDTO qa : plan.getQuotaAllocations()) {
                        Long rowPlanId = qa.getPlanId() != null ? qa.getPlanId() : plan.getPlanId();
                        int quota = qa.getAllocatedQuota() == null ? 0 : qa.getAllocatedQuota();
                        balances.put(AdmitOrSkip.balanceKey(rowPlanId, qa.getJuniorId()), quota);

                        PlanBalanceInit init = new PlanBalanceInit();
                        init.setPlanId(rowPlanId);
                        init.setJuniorId(qa.getJuniorId());
                        init.setInitialQuota(quota);
                        inits.add(init);
                    }
                } else {
                    int quota = plan.getInitialQuota() == null ? 0 : plan.getInitialQuota();
                    balances.put(AdmitOrSkip.balanceKey(plan.getPlanId(), null), quota);

                    PlanBalanceInit init = new PlanBalanceInit();
                    init.setPlanId(plan.getPlanId());
                    init.setJuniorId(null);
                    init.setInitialQuota(quota);
                    inits.add(init);
                }
            }
        }

        if (initBalances) {
            stateWriter.initBalances(runId, inits);
        }

        Set<Long> admittedStudents = new HashSet<>();
        AdmitOrSkip admitOrSkip = new AdmitOrSkip(runId, stateWriter, balances);

        new BatchRoundRunner(ctx, admitOrSkip, balances, admittedStudents).run();

        int totalStudents = ctx.getStudents() == null ? 0 : ctx.getStudents().size();
        int admittedCount = admittedStudents.size();
        int unadmittedCount = totalStudents - admittedCount;

        RunSummary summary = new RunSummary();
        summary.setAdmittedCount((long) admittedCount);
        summary.setUnadmittedCount((long) unadmittedCount);
        summary.setPlanCount(ctx.getPlans() == null ? 0 : ctx.getPlans().size());
        summary.setFinishedAt(LocalDateTime.now());

        // 契约 S6：结束必须 finish（不调用会触发只读封版断言失败）
        stateWriter.finish(runId, summary);

        RunResult result = new RunResult();
        result.setRunId(runId);
        result.setAdmittedCount(admittedCount);
        result.setUnadmittedCount(unadmittedCount);

        if (ctx.getStudents() != null) {
            for (StudentDTO s : ctx.getStudents()) {
                if (admittedStudents.contains(s.getStudentId())) {
                    result.getAdmittedTo().put(s.getStudentId(), "已录取");
                }
            }
        }

        return result;
    }

    // ------------------------------------------------------------------
    // 3.0 输入校验（R-I01 ~ R-I05）
    // ------------------------------------------------------------------

    /**
     * 投档开始前的输入校验，按技术方案 §6 的五个枚举逐一对应：
     * 重复考生 / 非法分数 / 重复志愿 / 无效计划 / 重复同分序号。
     * 任一不通过即抛 {@link EngineException}，中止整个 run（R-I06）。
     *
     * <p>对装配层公开：{@code RunExecutionService} 在创建 simulation_run 之前先调用本方法，
     * 保证「校验不通过 → 不启动投档 → 不留下运行记录」（R-I06）。</p>
     */
    public void validate(RunContext ctx) {
        List<StudentDTO> students = ctx.getStudents() == null ? List.of() : ctx.getStudents();
        List<PlanDTO> plans = ctx.getPlans() == null ? List.of() : ctx.getPlans();
        List<ChoiceDTO> choices = ctx.getChoices() == null ? List.of() : ctx.getChoices();

        // R-I01 / R-I02 / R-I05
        Set<Long> studentIds = new HashSet<>();
        Set<String> scoreTieKeys = new HashSet<>();
        for (StudentDTO s : students) {
            if (s == null || s.getStudentId() == null) {
                throw new EngineException(EngineException.Code.DUPLICATE_STUDENT, "存在考生编号为空的记录");
            }
            if (!studentIds.add(s.getStudentId())) {
                throw new EngineException(EngineException.Code.DUPLICATE_STUDENT,
                        "重复考生：studentId=" + s.getStudentId());
            }
            Integer score = s.getTotalScore();
            if (score == null || score < MIN_SCORE || score > MAX_SCORE) {
                throw new EngineException(EngineException.Code.INVALID_SCORE,
                        "非法分数：studentId=" + s.getStudentId() + "，score=" + score
                                + "（合法区间 " + MIN_SCORE + "~" + MAX_SCORE + "）");
            }
            if (s.getTieRank() == null) {
                throw new EngineException(EngineException.Code.INVALID_SCORE,
                        "非法分数：studentId=" + s.getStudentId() + " 缺少同分序号");
            }
            if (!scoreTieKeys.add(score + "#" + s.getTieRank())) {
                throw new EngineException(EngineException.Code.DUPLICATE_TIE_RANK,
                        "重复同分序号：score=" + score + "，tieRank=" + s.getTieRank()
                                + "（R-E06 同一总分内同分序号唯一）");
            }
        }

        // R-I04：计划本身合法 + 各批次有哪些高中在招生
        Set<Long> planIds = new HashSet<>();
        Map<Integer, Set<String>> schoolsInBatch = new HashMap<>();
        for (PlanDTO p : plans) {
            if (p == null || p.getPlanId() == null) {
                throw new EngineException(EngineException.Code.INVALID_PLAN, "存在计划编号为空的记录");
            }
            if (!planIds.add(p.getPlanId())) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：计划编号重复 planId=" + p.getPlanId());
            }
            Integer batch = p.getBatch();
            if (batch == null || batch < 1 || batch > 4) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：批次非法 planId=" + p.getPlanId() + "，batch=" + batch);
            }
            if (p.getHighSchoolId() == null || p.getHighSchoolId().isBlank()) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：缺少高中编号 planId=" + p.getPlanId());
            }
            if (p.getInitialQuota() == null || p.getInitialQuota() < 0) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：初始名额非法 planId=" + p.getPlanId() + "，initialQuota=" + p.getInitialQuota());
            }
            if (batch == 1 && p.getControlLine() == null) {
                // R-F02：第一批必须设置计划控制线（严格大于），缺控制线无法判定达线
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：第一批计划缺少控制线 controlLine（R-F02）planId=" + p.getPlanId());
            }
            if (batch == 2 && p.getQuotaAllocations() != null) {
                for (QuotaAllocationDTO qa : p.getQuotaAllocations()) {
                    if (qa == null || qa.getJuniorId() == null || qa.getJuniorId().isBlank()) {
                        throw new EngineException(EngineException.Code.INVALID_PLAN,
                                "无效计划：二批名额行缺少初中 planId=" + p.getPlanId());
                    }
                    if (qa.getAllocatedQuota() == null || qa.getAllocatedQuota() < 0) {
                        throw new EngineException(EngineException.Code.INVALID_PLAN,
                                "无效计划：二批名额数非法 planId=" + p.getPlanId()
                                        + "，juniorId=" + qa.getJuniorId() + "，allocatedQuota=" + qa.getAllocatedQuota());
                    }
                }
            }
            schoolsInBatch.computeIfAbsent(batch, k -> new HashSet<>()).add(p.getHighSchoolId());
        }

        // R-I03 / R-D03：同一考生同一批次内重复填报（同序号或同高中）
        Set<String> orderKeys = new HashSet<>();
        Set<String> schoolKeys = new HashSet<>();
        for (ChoiceDTO c : choices) {
            if (c == null || c.getStudentId() == null || c.getBatch() == null || c.getChoiceOrder() == null) {
                throw new EngineException(EngineException.Code.DUPLICATE_CHOICE, "存在字段缺失的志愿记录");
            }
            if (!orderKeys.add(c.getStudentId() + "#" + c.getBatch() + "#" + c.getChoiceOrder())) {
                throw new EngineException(EngineException.Code.DUPLICATE_CHOICE,
                        "重复志愿：同考生同批次志愿序号重复 studentId=" + c.getStudentId()
                                + "，batch=" + c.getBatch() + "，order=" + c.getChoiceOrder());
            }
            String target = c.getTargetSchoolId();
            if (target == null || target.isBlank()) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：志愿缺少目标高中 studentId=" + c.getStudentId());
            }
            if (!schoolKeys.add(c.getStudentId() + "#" + c.getBatch() + "#" + target)) {
                throw new EngineException(EngineException.Code.DUPLICATE_CHOICE,
                        "重复志愿：同一考生同批次重复填报同一高中（R-D03）studentId=" + c.getStudentId()
                                + "，batch=" + c.getBatch() + "，targetSchoolId=" + target);
            }
            Set<String> schools = schoolsInBatch.getOrDefault(c.getBatch(), Set.of());
            if (!schools.contains(target)) {
                throw new EngineException(EngineException.Code.INVALID_PLAN,
                        "无效计划：志愿指向的学校在该批次没有招生计划 studentId=" + c.getStudentId()
                                + "，batch=" + c.getBatch() + "，targetSchoolId=" + target);
            }
        }
    }
}
