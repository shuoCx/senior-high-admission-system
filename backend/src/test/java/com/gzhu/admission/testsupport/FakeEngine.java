package com.gzhu.admission.testsupport;

import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 自测用引擎替身：严格照 docs/engine/engine-design.md 第三节骨架实现一遍。
 *
 * <p>它的作用不是「替 B 写引擎」，而是给 {@link SystemInvariants} 与
 * {@link TestRun} 提供一个<b>已知正确</b>的输入，证明测试基建本身能跑通、
 * 断言能抓错（见 {@code SystemInvariantsTest}）。真实验收时把它换成
 * {@link EngineUnderTest} 的 B 适配器即可，测试代码一行不用改。</p>
 *
 * <p>实现遵循的设计要点：</p>
 * <ul>
 *   <li>第一批：候选 = 第 1 志愿指向该校 ∧ 在自招资格名单 ∧ 总分严格 &gt; 控制线（R-F02）；
 *       按考核排名升序录满即止，grad 固定 0（R-F04）。</li>
 *   <li>二至四批：池 = 总分 ≥ L 且未录取（R-B06 等号可参与）；
 *       梯度高→低（R-E02）、同梯度志愿序号小→大（R-E03）；
 *       组内按总分降序、同分序号升序（R-E04）。</li>
 *   <li>第二批按「高中×初中」名额行录取，跨初中不互相挤占（R-G01/G02/G03）。</li>
 *   <li>录取即退出后续所有批次（R-D04/R-H01）；落选留在池中继续后续轮次。</li>
 *   <li>一批→三批、二批（先按初中汇总）→三批各结转一次（R-H02/H03/H08）。</li>
 * </ul>
 */
public final class FakeEngine implements EngineUnderTest {

    /** 梯度间隔 Δ（R-B03 默认 40）；测试场景可按需覆盖 */
    private final int g1;
    private final int delta;

    private ScenarioCatalog catalog;
    private InMemoryStateWriter writer;
    private long runId;
    private final Set<Long> admitted = new LinkedHashSet<>();
    private long admitSeq;

    public FakeEngine(int g1, int delta) {
        this.g1 = g1;
        this.delta = delta;
    }

    /** 梯度线取 712 / 672 / 632 …（R-B03 示例参数） */
    public static FakeEngine withDefaultGradients(int l) {
        return new FakeEngine(l + 220, 40);
    }

    @Override
    public void run(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer) {
        this.runId = runId;
        this.catalog = catalog;
        this.writer = writer;
        this.admitted.clear();
        this.admitSeq = 0;

        processBatch1();
        transfer1To3();
        processGradientBatch(2, 3);
        transfer2To3();
        processGradientBatch(3, 6);
        processGradientBatch(4, 6);

        RunSummary summary = new RunSummary();
        summary.setAdmittedCount((long) admitted.size());
        summary.setUnadmittedCount((long) (catalog.students().size() - admitted.size()));
        writer.finish(runId, summary);
    }

    // ------------------------------------------------------------------
    // 第一批（R-F01/F02/F04）
    // ------------------------------------------------------------------

    private void processBatch1() {
        for (ScenarioCatalog.PlanRule plan : catalog.plansInBatch(1)) {
            if (plan.isJuniorQuotaRow()) {
                continue;
            }
            List<ScenarioCatalog.StudentRule> candidates = new ArrayList<>();
            for (ScenarioCatalog.StudentRule student : catalog.students()) {
                if (admitted.contains(student.studentId())) {
                    continue;
                }
                boolean choicePointsHere = catalog.choicesOf(student.studentId(), 1).stream()
                        .anyMatch(c -> c.order() == 1 && c.schoolId() == plan.schoolId());
                if (!choicePointsHere) {
                    continue;
                }
                if (catalog.qualRank(student.studentId(), plan.schoolId()) == null) {
                    continue; // R-F01 资格名单前置
                }
                if (plan.controlLine() != null && student.score() <= plan.controlLine()) {
                    continue; // R-F02 严格大于才可录
                }
                candidates.add(student);
            }
            candidates.sort(Comparator.comparingInt(s -> catalog.qualRank(s.studentId(), plan.schoolId())));
            for (ScenarioCatalog.StudentRule student : candidates) {
                if (writer.balance(plan.planId(), null).remaining() <= 0) {
                    skip(student, plan, 1, 0, 1, "名额已满");
                } else {
                    admit(student, plan, 1, 0, 1);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 二至四批梯度引擎（R-E01~E04 / R-G）
    // ------------------------------------------------------------------

    private void processGradientBatch(int batch, int choiceLimit) {
        for (int grad = 1; grad <= gradientCount(); grad++) {
            for (int order = 1; order <= choiceLimit; order++) {
                // 本轮的「计划 → 应录考生组」；二批按名额行（高中×初中）拆分
                Map<Long, List<ScenarioCatalog.StudentRule>> groups = new LinkedHashMap<>();
                for (ScenarioCatalog.StudentRule student : catalog.students()) {
                    if (admitted.contains(student.studentId())) {
                        continue;
                    }
                    if (student.score() < catalog.l() || gradOf(student.score()) != grad) {
                        continue;
                    }
                    ScenarioCatalog.ChoiceRule choice = choiceAt(student.studentId(), batch, order);
                    if (choice == null) {
                        continue;
                    }
                    ScenarioCatalog.PlanRule plan = targetPlan(batch, choice.schoolId(), student.juniorId());
                    if (plan != null) {
                        groups.computeIfAbsent(plan.planId(), k -> new ArrayList<>()).add(student);
                    }
                }
                // 循环变量 grad / order 不是 effectively final，lambda 内需用副本
                final int roundGrad = grad;
                final int roundOrder = order;
                groups.forEach((planId, students) -> {
                    ScenarioCatalog.PlanRule plan = catalog.plan(planId);
                    List<ScenarioCatalog.StudentRule> group = new ArrayList<>(students);
                    // R-E04 核心排序键：总分降序 → 同分序号升序
                    group.sort(Comparator.comparingInt(ScenarioCatalog.StudentRule::score).reversed()
                            .thenComparingInt(ScenarioCatalog.StudentRule::tieRank));
                    for (ScenarioCatalog.StudentRule student : group) {
                        if (admitted.contains(student.studentId())) {
                            continue; // 同轮次内可能被前面的组录掉
                        }
                        InMemoryStateWriter.BalanceRow balance = balanceOf(plan);
                        if (balance == null) {
                            skip(student, plan, batch, roundGrad, roundOrder, "无效计划");
                        } else if (balance.remaining() <= 0) {
                            skip(student, plan, batch, roundGrad, roundOrder, "名额已满");
                        } else {
                            admit(student, plan, batch, roundGrad, roundOrder);
                        }
                    }
                });
            }
        }
    }

    /** 某批次某学校对某考生应使用的计划行：二批取该初中的名额行，其余取计划本身 */
    private ScenarioCatalog.PlanRule targetPlan(int batch, long schoolId, String juniorId) {
        if (batch == 2) {
            return catalog.plans().stream()
                    .filter(p -> p.batch() == 2 && p.isJuniorQuotaRow()
                            && p.schoolId() == schoolId && juniorId.equals(p.juniorId()))
                    .findFirst().orElse(null);
        }
        return catalog.plans().stream()
                .filter(p -> p.batch() == batch && !p.isJuniorQuotaRow() && p.schoolId() == schoolId)
                .findFirst().orElse(null);
    }

    private InMemoryStateWriter.BalanceRow balanceOf(ScenarioCatalog.PlanRule plan) {
        return writer.balance(plan.planId(), plan.juniorId());
    }

    /** 考生在 batch 批的第 order 志愿（无则 null） */
    private ScenarioCatalog.ChoiceRule choiceAt(long studentId, int batch, int order) {
        return catalog.choicesOf(studentId, batch).stream()
                .filter(c -> c.order() == order).findFirst().orElse(null);
    }

    /** R-B03/B04/B05 梯度归属：G1、G1−Δ… 最后一档截至 L；恰好等于梯度线归较高梯度 */
    private int gradOf(int score) {
        if (score >= g1) {
            return 1;
        }
        int level = 1;
        int line = g1;
        while (line - delta >= catalog.l()) {
            line -= delta;
            level++;
            if (score >= line) {
                return level;
            }
        }
        return Math.max(level, 1);
    }

    /** 梯度总数（G1 到 L 之间能切出的档数） */
    private int gradientCount() {
        int count = 1;
        int line = g1;
        while (line - delta >= catalog.l()) {
            line -= delta;
            count++;
        }
        return count;
    }

    // ------------------------------------------------------------------
    // 结转（R-H02 / R-H03 / R-H06 / R-H08）
    // ------------------------------------------------------------------

    private void transfer1To3() {
        for (ScenarioCatalog.PlanRule from : catalog.plansInBatch(1)) {
            ScenarioCatalog.PlanRule to = batch3TargetOf(from.schoolId());
            if (to == null) {
                continue;
            }
            int remaining = writer.balance(from.planId(), null).remaining();
            if (remaining <= 0) {
                continue;
            }
            TransferCmd cmd = new TransferCmd();
            cmd.setRunId(runId);
            cmd.setFromPlanId(from.planId());
            cmd.setToPlanId(to.planId());
            cmd.setAmount(remaining);
            writer.transfer(cmd);
        }
    }

    private void transfer2To3() {
        for (ScenarioCatalog.PlanRule schoolPlan : catalog.plansInBatch(2)) {
            if (schoolPlan.isJuniorQuotaRow()) {
                continue;
            }
            ScenarioCatalog.PlanRule to = batch3TargetOf(schoolPlan.schoolId());
            if (to == null) {
                continue;
            }
            int total = 0;
            List<TransferBatchDetail> details = new ArrayList<>();
            for (ScenarioCatalog.PlanRule quotaRow : catalog.plansInBatch(2)) {
                if (!quotaRow.isJuniorQuotaRow() || quotaRow.schoolId() != schoolPlan.schoolId()) {
                    continue;
                }
                InMemoryStateWriter.BalanceRow balance = writer.balance(quotaRow.planId(), quotaRow.juniorId());
                if (balance != null && balance.remaining() > 0) {
                    total += balance.remaining();
                    TransferBatchDetail detail = new TransferBatchDetail();
                    detail.setJuniorId(quotaRow.juniorId());
                    detail.setAmount(balance.remaining());
                    details.add(detail);
                }
            }
            if (total <= 0) {
                continue;
            }
            TransferBatchCmd cmd = new TransferBatchCmd();
            cmd.setRunId(runId);
            cmd.setFromPlanId(schoolPlan.planId());
            cmd.setToPlanId(to.planId());
            cmd.setAmount(total);
            cmd.setDetails(details);
            writer.transferBatch(cmd);
        }
    }

    private ScenarioCatalog.PlanRule batch3TargetOf(long schoolId) {
        return catalog.plansInBatch(3).stream()
                .filter(p -> p.schoolId() == schoolId).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------
    // 录取 / 跳过（R-E04 排序键执行处）
    // ------------------------------------------------------------------

    private void admit(ScenarioCatalog.StudentRule student, ScenarioCatalog.PlanRule plan,
                       int batch, int grad, int order) {
        InMemoryStateWriter.BalanceRow balance = writer.balance(plan.planId(), plan.juniorId());
        int balanceAfter = balance.remaining() - 1;
        AdmitCmd cmd = new AdmitCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.studentId());
        cmd.setPlanId(plan.planId());
        cmd.setJuniorId(plan.juniorId());
        cmd.setBatch(batch);
        cmd.setChoiceOrder(order);
        cmd.setAdmitSeq(++admitSeq);
        cmd.setGradLevel(grad);
        cmd.setChoiceRound(order);
        cmd.setBalanceAfter(balanceAfter);
        writer.admit(cmd);
        admitted.add(student.studentId());
    }

    private void skip(ScenarioCatalog.StudentRule student, ScenarioCatalog.PlanRule plan,
                      int batch, int grad, int order, String reason) {
        InMemoryStateWriter.BalanceRow balance = writer.balance(plan.planId(), plan.juniorId());
        SkipCmd cmd = new SkipCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(student.studentId());
        cmd.setPlanId(plan.planId());
        cmd.setJuniorId(plan.juniorId());
        cmd.setBatch(batch);
        cmd.setGradLevel(grad);
        cmd.setChoiceRound(order);
        cmd.setReason(reason);
        cmd.setBalanceAfter(balance == null ? null : balance.remaining());
        writer.skip(cmd);
    }
}
