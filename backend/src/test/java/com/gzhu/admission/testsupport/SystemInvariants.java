package com.gzhu.admission.testsupport;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * 五条系统不变量的断言骨架（F 的阶段 0 交付物，对应规则清单 R-L01~R-L05 与任务书§五）。
 *
 * <p>这是「测试分」的直接技术载体：任何一次模拟运行结束后，引擎与落库都不得
 * 破坏下列五条不变量，任一破坏即一票否决（R-L08：先修复再验收）。</p>
 *
 * <table border="1">
 *   <caption>不变量与检查内容</caption>
 *   <tr><th>不变量</th><th>规则</th><th>检查内容</th><th>是否需要场景上下文</th></tr>
 *   <tr><td>① 每人最多录一次</td><td>R-L01 / R-L06</td>
 *       <td>录取记录按考生分组，不得出现两条及以上</td><td>否，仅看 StateWriter 记录</td></tr>
 *   <tr><td>② 不超有效名额</td><td>R-L02 / R-L07</td>
 *       <td>每行计划：已录取数 ≤ 初始名额 + 转入数（R-H06）</td><td>否，仅看余额行</td></tr>
 *   <tr><td>③ 录取记录对应有效志愿且满足资格与分数</td><td>R-L03</td>
 *       <td>志愿存在且序号一致；一批严格 &gt; 控制线且有自招资格；二批同一初中名额；
 *           二至四批总分 ≥ L（等号可参与）</td><td>是，需要 {@link ScenarioCatalog}</td></tr>
 *   <tr><td>④ 名额守恒</td><td>R-L04</td>
 *       <td>初始 + 转入 − 转出 − 已录取 = 剩余；转入/转出数与结转流水一致；剩余不为负</td><td>是（转入/转出量取自结转流水）</td></tr>
 *   <tr><td>⑤ 汇总与明细一致</td><td>R-L05</td>
 *       <td>引擎 RunSummary.admittedCount = 录取记录数 = 各计划已录取数合计</td><td>否</td></tr>
 * </table>
 *
 * <p>使用方式（测试里）：
 * <pre>{@code
 * SystemInvariants invariants = new SystemInvariants(catalog, writer);
 * invariants.assertAll();          // 一次性检查五条，失败消息列出全部违规项
 * // 或按条精确定位：
 * invariants.assertNoDuplicateAdmission();
 * invariants.assertNoOverQuota();
 * invariants.assertAdmissionsValid();
 * invariants.assertQuotaConservation();
 * invariants.assertSummaryConsistent();
 * }</pre></p>
 *
 * <p>设计取舍：本类只做「读状态 + 判违规」，不修改任何对象；因此可以同时用于
 * 内存替身（B 的引擎直测）与真实落库结果（C 的接入测试，只需把 writer 换成
 * 从数据库读出的等价快照——见 docs/test/README.md「与落库结果对接」）。
 * 每条检查返回违规描述列表，空列表即通过，便于在报告里逐条引用规则编号。</p>
 */
public final class SystemInvariants {

    private final ScenarioCatalog catalog;
    private final InMemoryStateWriter writer;

    public SystemInvariants(ScenarioCatalog catalog, InMemoryStateWriter writer) {
        this.catalog = catalog;
        this.writer = writer;
    }

    // ------------------------------------------------------------------
    // 总入口
    // ------------------------------------------------------------------

    /**
     * 一次性检查五条不变量；全部通过则静默返回，任一违规抛出 AssertionError，
     * 消息按规则编号列出全部问题（不是只报第一条），便于一次性看到所有缺陷。
     */
    public void assertAll() {
        List<String> violations = new ArrayList<>();
        violations.addAll(checkNoDuplicateAdmission());
        violations.addAll(checkNoOverQuota());
        violations.addAll(checkAdmissionsValid());
        violations.addAll(checkQuotaConservation());
        violations.addAll(checkSummaryConsistent());
        if (!violations.isEmpty()) {
            StringBuilder sb = new StringBuilder("系统不变量被破坏（R-L08 一票否决），共 ")
                    .append(violations.size()).append(" 处：");
            for (int i = 0; i < violations.size(); i++) {
                sb.append(System.lineSeparator()).append("  ").append(i + 1).append(". ").append(violations.get(i));
            }
            fail(sb.toString());
        }
    }

    /** 生成不变量检查报告文本（供预期/实际对照报告直接粘贴，见 docs/test/README.md） */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("五条系统不变量检查报告").append(System.lineSeparator());
        sb.append("运行状态：").append(writer.isFinished() ? "已完成（finish 已调用）" : "未 finish").append(System.lineSeparator());
        sb.append("录取记录数：").append(writer.admits().size())
                .append("　投档日志数：").append(writer.logs().size())
                .append("　结转次数：").append(writer.transfers().size()).append(System.lineSeparator());
        appendSection(sb, "① R-L01 每人最多录一次", checkNoDuplicateAdmission());
        appendSection(sb, "② R-L02 不超有效名额", checkNoOverQuota());
        appendSection(sb, "③ R-L03 录取记录对应有效志愿且满足资格与分数", checkAdmissionsValid());
        appendSection(sb, "④ R-L04 名额守恒", checkQuotaConservation());
        appendSection(sb, "⑤ R-L05 汇总与明细一致", checkSummaryConsistent());
        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String title, List<String> violations) {
        sb.append(System.lineSeparator()).append("【").append(title).append("】");
        if (violations.isEmpty()) {
            sb.append(" 通过").append(System.lineSeparator());
            return;
        }
        sb.append(" 不通过（").append(violations.size()).append(" 处）").append(System.lineSeparator());
        for (String violation : violations) {
            sb.append("  - ").append(violation).append(System.lineSeparator());
        }
    }

    // ------------------------------------------------------------------
    // ① R-L01 每人最多录一次
    // ------------------------------------------------------------------

    public List<String> checkNoDuplicateAdmission() {
        List<String> violations = new ArrayList<>();
        Map<Long, Integer> counts = new LinkedHashMap<>();
        for (InMemoryStateWriter.AdmitRecord record : writer.admits()) {
            counts.merge(record.studentId(), 1, Integer::sum);
        }
        counts.forEach((studentId, count) -> {
            if (count > 1) {
                violations.add("[R-L01/R-L06] 考生重复录取：studentId=" + studentId
                        + "，共 " + count + " 条录取记录（一票否决红线）");
            }
        });
        return violations;
    }

    public void assertNoDuplicateAdmission() {
        assertEmpty(checkNoDuplicateAdmission(), "R-L01");
    }

    // ------------------------------------------------------------------
    // ② R-L02 不超有效名额
    // ------------------------------------------------------------------

    public List<String> checkNoOverQuota() {
        List<String> violations = new ArrayList<>();
        for (InMemoryStateWriter.BalanceRow row : writer.balances()) {
            int effective = row.effectiveQuota();
            if (row.admittedCount() > effective) {
                violations.add("[R-L02/R-L07] 超额录取：planId=" + row.planId()
                        + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId())
                        + "，已录=" + row.admittedCount() + " > 有效名额=" + effective
                        + "（初始 " + row.initialQuota() + " + 转入 " + row.transferredIn() + "）");
            }
            if (row.remaining() < 0) {
                violations.add("[R-L02/R-L07] 余额为负：planId=" + row.planId()
                        + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId())
                        + "，remaining=" + row.remaining());
            }
        }
        return violations;
    }

    public void assertNoOverQuota() {
        assertEmpty(checkNoOverQuota(), "R-L02");
    }

    // ------------------------------------------------------------------
    // ③ R-L03 录取记录对应有效志愿且满足资格与分数
    // ------------------------------------------------------------------

    public List<String> checkAdmissionsValid() {
        List<String> violations = new ArrayList<>();
        for (InMemoryStateWriter.AdmitRecord record : writer.admits()) {
            ScenarioCatalog.StudentRule student = findStudent(record.studentId());
            ScenarioCatalog.PlanRule plan = findPlan(record);
            if (student == null) {
                violations.add("[R-L03] 录取记录指向不存在的考生：studentId=" + record.studentId());
                continue;
            }
            if (plan == null) {
                violations.add("[R-L03] 录取记录指向不存在的计划：planId=" + record.planId()
                        + (record.juniorId() == null ? "" : "，juniorId=" + record.juniorId()));
                continue;
            }
            // 批次一致
            if (plan.batch() != record.batch()) {
                violations.add("[R-L03] 录取批次与计划不符：planId=" + plan.planId()
                        + " 属第 " + plan.batch() + " 批，记录为第 " + record.batch() + " 批（studentId="
                        + student.studentId() + "）");
            }
            // 志愿有效（R-D02：志愿指向具体计划；此处校验考生确实填报了该学校、该序号）
            List<ScenarioCatalog.ChoiceRule> choices = catalog.choicesOf(student.studentId(), record.batch());
            boolean choiceMatched = choices.stream().anyMatch(c -> c.order() == record.choiceOrder()
                    && c.schoolId() == plan.schoolId());
            if (!choiceMatched) {
                violations.add("[R-L03/R-D02] 录取记录无对应有效志愿：studentId=" + student.studentId()
                        + "，batch=" + record.batch() + "，choiceOrder=" + record.choiceOrder()
                        + "，schoolId=" + plan.schoolId());
            }
            // 分数门槛：一批严格 > 控制线（R-F02），二至四批 ≥ L（R-B06 等号可参与）
            if (plan.batch() == 1) {
                if (plan.controlLine() == null) {
                    violations.add("[R-L03/R-F02] 一批计划未设置控制线：planId=" + plan.planId());
                } else if (student.score() <= plan.controlLine()) {
                    violations.add("[R-L03/R-F02] 一批录取低于/等于控制线：studentId=" + student.studentId()
                            + "，score=" + student.score() + "，控制线=" + plan.controlLine() + "（须严格大于）");
                }
                // R-F01：必须在该校自招资格名单内
                if (catalog.qualRank(student.studentId(), plan.schoolId()) == null) {
                    violations.add("[R-L03/R-F01] 一批录取考生不在自招资格名单：studentId="
                            + student.studentId() + "，schoolId=" + plan.schoolId());
                }
            } else if (student.score() < catalog.l()) {
                violations.add("[R-L03/R-B06] 二至四批录取考生低于最低控制线 L：studentId="
                        + student.studentId() + "，score=" + student.score() + "，L=" + catalog.l());
            }
            // 二批名额隔离：只能录到「本校×本初中」的名额行（R-G01/G02/G03）
            if (plan.batch() == 2) {
                if (plan.juniorId() == null) {
                    violations.add("[R-L03/R-G03] 二批录取落在非名额行计划上：planId=" + plan.planId()
                            + "（二批应按高中×初中名额行录取）");
                } else if (!plan.juniorId().equals(student.juniorId())) {
                    violations.add("[R-L03/R-G01/G02] 二批跨初中挤占名额：studentId=" + student.studentId()
                            + "，考生初中=" + student.juniorId() + "，名额行初中=" + plan.juniorId()
                            + "，planId=" + plan.planId());
                }
                if (record.juniorId() != null && !plan.juniorId().equals(record.juniorId())) {
                    violations.add("[R-L03/R-G03] 二批录取记录的 juniorId 与计划名额行不一致："
                            + "planId=" + plan.planId() + "，记录 juniorId=" + record.juniorId());
                }
            } else if (plan.isJuniorQuotaRow()) {
                violations.add("[R-L03/R-G03] 非二批录取落在带 juniorId 的名额行上：planId=" + plan.planId());
            }
        }
        return violations;
    }

    public void assertAdmissionsValid() {
        assertEmpty(checkAdmissionsValid(), "R-L03");
    }

    // ------------------------------------------------------------------
    // ④ R-L04 名额守恒：初始 + 转入 − 转出 = 已录取 + 剩余
    // ------------------------------------------------------------------

    public List<String> checkQuotaConservation() {
        List<String> violations = new ArrayList<>();
        Map<Long, Integer> transferredIn = new HashMap<>();
        Map<Long, Integer> transferredOut = new HashMap<>();
        Map<Long, Map<String, Integer>> transferredOutByJunior = new HashMap<>();
        for (InMemoryStateWriter.TransferRecord transfer : writer.transfers()) {
            transferredIn.merge(transfer.toPlanId(), transfer.amount(), Integer::sum);
            // 一批结转：来源是普通计划行（junior_id 为 null），转出量记在该行上
            transferredOut.merge(transfer.fromPlanId(), transfer.amount(), Integer::sum);
            // 二批结转：来源是父计划，但余额行按「高中×初中」拆分在名额行编号上，
            // 转出量须逐明细归集到「名额行编号 × 初中」
            if (transfer.details() != null && !transfer.details().isEmpty()) {
                for (TransferBatchDetail d : transfer.details()) {
                    long rowPlanId = d.getPlanId() != null ? d.getPlanId() : transfer.fromPlanId();
                    transferredOutByJunior
                            .computeIfAbsent(rowPlanId, k -> new HashMap<>())
                            .merge(d.getJuniorId(), d.getAmount(), Integer::sum);
                }
            }
        }
        for (InMemoryStateWriter.BalanceRow row : writer.balances()) {
            int in = transferredIn.getOrDefault(row.planId(), 0);
            // 转出量：二批行取该初中的明细合计，其余取整行合计
            int out = row.juniorId() == null
                    ? transferredOut.getOrDefault(row.planId(), 0)
                    : transferredOutByJunior.getOrDefault(row.planId(), Map.of())
                            .getOrDefault(row.juniorId(), 0);
            // R-L04：初始名额＋转入−转出＝已录取人数＋剩余人数（转出项不可缺）
            int expectedRemaining = row.initialQuota() + in - out - row.admittedCount();
            if (row.remaining() != expectedRemaining) {
                violations.add("[R-L04] 名额守恒被破坏：planId=" + row.planId()
                        + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId())
                        + "，剩余=" + row.remaining()
                        + "，期望=初始 " + row.initialQuota() + " + 转入 " + in
                        + " − 转出 " + out
                        + " − 已录取 " + row.admittedCount()
                        + " = " + expectedRemaining);
            }
            if (row.transferredIn() != in) {
                violations.add("[R-L04/R-H06] 余额行转入数与结转流水不一致：planId=" + row.planId()
                        + "，余额行 transferredIn=" + row.transferredIn() + "，流水合计=" + in);
            }
            if (row.transferredOut() != out) {
                violations.add("[R-L04/R-H07] 余额行转出数与结转流水不一致：planId=" + row.planId()
                        + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId())
                        + "，余额行 transferredOut=" + row.transferredOut() + "，流水合计=" + out);
            }
            if (row.remaining() < 0) {
                violations.add("[R-L04/R-L02] 剩余名额为负：planId=" + row.planId()
                        + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId())
                        + "，remaining=" + row.remaining());
            }
        }
        // 每条结转的来源计划必须是有余额行的计划，或二批的逻辑计划（父计划，余额由名额行承载）
        for (InMemoryStateWriter.TransferRecord transfer : writer.transfers()) {
            boolean fromExists = writer.balances().stream().anyMatch(r -> r.planId() == transfer.fromPlanId());
            boolean isBatch2Parent = catalog.batch2ParentSchools().containsKey(transfer.fromPlanId());
            if (!fromExists && !isBatch2Parent) {
                violations.add("[R-L04/R-H07] 结转来源计划没有余额行：fromPlanId=" + transfer.fromPlanId());
            }
            boolean toExists = writer.balances().stream().anyMatch(r -> r.planId() == transfer.toPlanId());
            if (!toExists) {
                violations.add("[R-L04/R-H07] 结转去向计划没有余额行：toPlanId=" + transfer.toPlanId());
            }
        }
        return violations;
    }

    public void assertQuotaConservation() {
        assertEmpty(checkQuotaConservation(), "R-L04");
    }

    // ------------------------------------------------------------------
    // ⑤ R-L05 汇总与明细一致
    // ------------------------------------------------------------------

    public List<String> checkSummaryConsistent() {
        List<String> violations = new ArrayList<>();
        long recordCount = writer.admits().size();
        int detailSum = writer.balances().stream().mapToInt(InMemoryStateWriter.BalanceRow::admittedCount).sum();
        if (detailSum != recordCount) {
            violations.add("[R-L05] 各计划已录取数合计 " + detailSum + " ≠ 录取记录数 " + recordCount);
        }
        if (writer.summary() != null && writer.summary().getAdmittedCount() != null) {
            long summaryCount = writer.summary().getAdmittedCount();
            if (summaryCount != recordCount) {
                violations.add("[R-L05] 引擎汇总 admittedCount=" + summaryCount
                        + " ≠ 录取记录数 " + recordCount);
            }
            if (summaryCount != detailSum) {
                violations.add("[R-L05] 引擎汇总 admittedCount=" + summaryCount
                        + " ≠ 各计划已录取数合计 " + detailSum);
            }
        }
        // 日志与资料完整性：每条录取记录都应有一条对应的录取日志（决策 4 解释证据链）
        long admitLogCount = writer.logs().stream().filter(InMemoryStateWriter.LogRow::isAdmit).count();
        if (admitLogCount != recordCount) {
            violations.add("[R-L05] 录取日志数 " + admitLogCount + " ≠ 录取记录数 " + recordCount
                    + "（日志缺失会导致落选解释无据可查）");
        }
        return violations;
    }

    public void assertSummaryConsistent() {
        assertEmpty(checkSummaryConsistent(), "R-L05");
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private ScenarioCatalog.StudentRule findStudent(long studentId) {
        return catalog.students().stream().filter(s -> s.studentId() == studentId).findFirst().orElse(null);
    }

    private ScenarioCatalog.PlanRule findPlan(InMemoryStateWriter.AdmitRecord record) {
        // 二批同一 planId 下有多条初中名额行（高中×初中二维），必须按 juniorId 精确定位
        return catalog.plans().stream()
                .filter(p -> p.planId() == record.planId()
                        && Objects.equals(p.juniorId(), record.juniorId()))
                .findFirst()
                .orElseGet(() -> catalog.plans().stream()
                        .filter(p -> p.planId() == record.planId() && p.juniorId() == null)
                        .findFirst().orElse(null));
    }
    private static void assertEmpty(List<String> violations, String ruleId) {
        if (!violations.isEmpty()) {
            StringBuilder sb = new StringBuilder("不变量 ").append(ruleId).append(" 被破坏，共 ")
                    .append(violations.size()).append(" 处：");
            for (String violation : violations) {
                sb.append(System.lineSeparator()).append("  - ").append(violation);
            }
            fail(sb.toString());
        }
    }
}
