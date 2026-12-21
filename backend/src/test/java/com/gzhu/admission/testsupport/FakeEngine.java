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
 * 自测用引擎替身：按 docs/engine/engine-design.md 第三节骨架实现了一遍。
 *
 * <p>作用不是「替 B 写引擎」，而是给 {@link SystemInvariants} 与 {@link TestRun}
 * 提供一个<b>已对齐验收规格书</b>的输入，证明测试基建能跑通、断言能抓错，
 * 并能在 E 的 12 场景上逐条对答案（见 {@code Scenario12BaselineTest}）。
 * 真实验收时把它换成 {@link EngineUnderTest} 的 B 适配器即可，测试代码一行不用改。</p>
 *
 * <p>循环结构刻意与 E 的核算器（docs/walkthrough/tools/refrun.py）保持一致，
 * 这样逐轮日志（含 skip 的 reason 与当时余额）可以与 {@code docs/expected-results/*.csv}
 * 逐条比对：</p>
 * <ul>
 *   <li>第一批：按计划 → 候选（资格/控制线判定，不达线也留 skip 记录）→ 考核排名升序录满即止。</li>
 *   <li>二至四批：梯度高→低 → 志愿序号小→大 → 计划行 → 组内按总分降序、同分序号升序。</li>
 *   <li>二批按「高中×初中」名额行录取，跨初中不互相挤占（R-G01/G02/G03）。</li>
 *   <li>录取即退出后续批次（R-D04/R-H01）；落选留在池中继续后续轮次。</li>
 *   <li>一批→三批、二批（先按初中汇总）→三批各结转一次（R-H02/H03/H08）。</li>
 * </ul>
 */
public final class FakeEngine implements EngineUnderTest {

    /** 梯度间隔 Δ（R-B03 默认 40） */
    private final int g1;
    private final int delta;

    /** 志愿上限（R-D01）：一批 1、二批 3、三批 6、四批 6 */
    private static final Map<Integer, Integer> CAPS = Map.of(1, 1, 2, 3, 3, 6, 4, 6);

    private ScenarioCatalog catalog;
    private InMemoryStateWriter writer;
    private long runId;
    private final Set<Long> admitted = new LinkedHashSet<>();
    private long admitSeq;

    public FakeEngine(int g1, int delta) {
        this.g1 = g1;
        this.delta = delta;
    }

    /** 梯度线取 L+220 / 40（R-B03 示例参数 712/40 在 L=492 时即此值） */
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
        processGradientBatch(2);
        transfer2To3();
        processGradientBatch(3);
        processGradientBatch(4);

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
            List<ScenarioCatalog.StudentRule> candidates = new ArrayList<>();
            for (ScenarioCatalog.ChoiceRule choice : catalog.choicesInSchool(1, 1, plan.schoolId())) {
                ScenarioCatalog.StudentRule student = catalog.student(choice.studentId());
                Integer rank = catalog.qualRank(student.studentId(), plan.schoolId());
                if (rank == null) {
                    skip(student, plan, 1, 0, 1, "不在自招资格名单");
                } else if (plan.controlLine() != null && student.score() <= plan.controlLine()) {
                    // R-F02 裁决 #1：严格大于，等于控制线不录
                    skip(student, plan, 1, 0, 1, "未达计划控制线（须严格大于 " + plan.controlLine() + "）");
                } else {
                    candidates.add(student);
                }
            }
            candidates.sort(Comparator
                    .comparingInt((ScenarioCatalog.StudentRule s) -> catalog.qualRank(s.studentId(), plan.schoolId()))
                    .thenComparingInt(ScenarioCatalog.StudentRule::score));
            for (ScenarioCatalog.StudentRule student : candidates) {
                if (admitted.contains(student.studentId())) {
                    continue;
                }
                if (writer.balance(plan.planId(), null).remaining() > 0) {
                    admit(student, plan, 1, 0, 1);
                } else {
                    Integer rank = catalog.qualRank(student.studentId(), plan.schoolId());
                    skip(student, plan, 1, 0, 1, "名额已满（考核排名 " + rank + "）");
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // 二至四批梯度引擎（R-E01~E04 / R-G）
    // ------------------------------------------------------------------

    private void processGradientBatch(int batch) {
        int cap = CAPS.getOrDefault(batch, 6);
        // 二批只按「名额行」录取（父计划 juniorId 为空，不接收录取）；其余批次按普通计划行
        List<ScenarioCatalog.PlanRule> planRows = catalog.plans().stream()
                .filter(p -> p.batch() == batch)
                .filter(p -> batch != 2 || p.isJuniorQuotaRow())
                .toList();
        for (int grad = 1; grad <= gradientCount(); grad++) {
            for (int order = 1; order <= cap; order++) {
                for (ScenarioCatalog.PlanRule plan : planRows) {
                    List<ScenarioCatalog.StudentRule> group = new ArrayList<>();
                    for (ScenarioCatalog.ChoiceRule choice : catalog.choicesInSchool(batch, order, plan.schoolId())) {
                        ScenarioCatalog.StudentRule student = catalog.student(choice.studentId());
                        if (admitted.contains(student.studentId())) {
                            continue; // R-H01 已录取即退出
                        }
                        if (gradOf(student.score()) != grad) {
                            continue;
                        }
                        if (batch == 2) {
                            if (!plan.isJuniorQuotaRow() || !plan.juniorId().equals(student.juniorId())) {
                                continue; // 二批只能竞争本校名额（R-G01/G02）
                            }
                        } else if (plan.isJuniorQuotaRow()) {
                            continue;
                        }
                        group.add(student);
                    }
                    // R-E04 核心排序键：总分降序 → 同分序号升序
                    group.sort(Comparator.comparingInt(ScenarioCatalog.StudentRule::score).reversed()
                            .thenComparingInt(ScenarioCatalog.StudentRule::tieRank));
                    for (ScenarioCatalog.StudentRule student : group) {
                        if (admitted.contains(student.studentId())) {
                            continue;
                        }
                        InMemoryStateWriter.BalanceRow balance = writer.balance(plan.planId(), plan.juniorId());
                        if (balance == null) {
                            continue;
                        }
                        if (balance.remaining() > 0) {
                            admit(student, plan, batch, grad, order);
                        } else {
                            skip(student, plan, batch, grad, order, "名额已满");
                        }
                    }
                }
            }
        }
    }

    /** R-B03/B04/B05 梯度归属：G1、G1−Δ… 最后一档截至 L；恰好等于梯度线归较高梯度 */
    private int gradOf(int score) {
        int[] band = bandOf(score);
        return band == null ? -1 : band[0];
    }

    /**
     * 与 E 的核算器（docs/walkthrough/tools/refrun.py build_bands）同一构造：
     * 第一档 [G1, +∞)；其后每档下界 = 上一档下界 − Δ；最后一档 [L, 上一档下界 − 1]。
     *
     * @return {梯度序号, 下界, 上界}；低于 L 返回 null（R-B06 不参与任何批次）
     */
    private int[] bandOf(int score) {
        if (score < catalog.l()) {
            return null;
        }
        if (score >= g1) {
            return new int[]{1, g1, Integer.MAX_VALUE};
        }
        int level = 2;
        int hi = g1;
        while (true) {
            int lo = hi - delta;
            if (lo <= catalog.l()) {
                return (score >= catalog.l() && score <= hi - 1) ? new int[]{level, catalog.l(), hi - 1} : null;
            }
            if (score >= lo && score <= hi - 1) {
                return new int[]{level, lo, hi - 1};
            }
            hi = lo;
            level++;
        }
    }

    /** 梯度总数（G1 到 L 之间能切出的档数，与 E 的 bands 长度一致） */
    private int gradientCount() {
        int count = 1;
        int hi = g1;
        while (true) {
            int lo = hi - delta;
            if (lo <= catalog.l()) {
                return count + 1; // 末档 [L, hi-1]
            }
            hi = lo;
            count++;
        }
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
        // 规则口径：二批按「高中」汇总各初中剩余后并入本校三批，只结转一次（R-H03/H08）。
        // 同一高中可能有多条二批计划行（如计划 1200 与 1201 同属高中 101），
        // 结转来源按「高中」去重，取该校第一条二批计划作为流水来源，避免重复加额。
        Map<Long, Long> firstParentBySchool = new LinkedHashMap<>();
        catalog.batch2ParentSchools().forEach((planId, schoolId) ->
                firstParentBySchool.putIfAbsent(schoolId, planId));

        for (Map.Entry<Long, Long> entry : firstParentBySchool.entrySet()) {
            long schoolId = entry.getKey();
            long sourcePlanId = entry.getValue();
            ScenarioCatalog.PlanRule to = batch3TargetOf(schoolId);
            if (to == null) {
                continue;
            }
            int total = 0;
            List<TransferBatchDetail> details = new ArrayList<>();
            for (Map.Entry<Long, Long> parent : catalog.batch2ParentSchools().entrySet()) {
                if (parent.getValue() != schoolId) {
                    continue;
                }
                for (ScenarioCatalog.PlanRule quotaRow : catalog.quotaRowsOf(parent.getKey())) {
                    InMemoryStateWriter.BalanceRow balance = writer.balance(quotaRow.planId(), quotaRow.juniorId());
                    if (balance != null && balance.remaining() > 0) {
                        total += balance.remaining();
                        TransferBatchDetail detail = new TransferBatchDetail();
                        detail.setPlanId(quotaRow.planId());
                        detail.setJuniorId(quotaRow.juniorId());
                        detail.setAmount(balance.remaining());
                        details.add(detail);
                    }
                }
            }
            if (total <= 0) {
                continue;
            }
            TransferBatchCmd cmd = new TransferBatchCmd();
            cmd.setRunId(runId);
            cmd.setFromPlanId(sourcePlanId);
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
    // 录取 / 跳过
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
