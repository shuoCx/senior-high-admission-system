package com.gzhu.admission.testsupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用 H 的滑档案例数据集做「测试基建端到端校验」。
 *
 * <p>验证链（三方独立计算，互相印证）：</p>
 * <ol>
 *   <li><b>H 的推演</b>：人工逐轮手算 + 独立核算器 {@code refsim.py}，产出 {@code expected/run-*.json}；</li>
 *   <li><b>F 的不变量</b>：把 H 的预期数据喂给 {@link SystemInvariants}，检查预期本身是否自洽；</li>
 *   <li><b>引擎复算</b>：用 {@link FakeEngine} 按同一数据集重算，与 H 的预期逐条对答案。</li>
 * </ol>
 *
 * <p>三者一致，说明：本测试基建能处理真实四批场景；H 的推演没有算术错误；
 * 引擎骨架与推演口径一致。**这不替代 B 的引擎验收**——B 的引擎到位后，
 * 把数据集同样喂给它，预期文件就是现成的验收规格书（见 docs/test/README.md）。</p>
 */
@DisplayName("滑档案例数据集端到端校验（H 的推演 × F 的基建 × 引擎复算）")
class SlipCaseCrossValidationTest {

    /** 仓库根：测试运行目录是 backend/，向上两级到仓库根 */
    private static Path repoRoot() {
        return Path.of("..").toAbsolutePath().normalize();
    }

    private static Path dataFile(String name) {
        return repoRoot().resolve("docs/test/slip-cases/data/" + name + ".json");
    }

    /** 数据集名 → 预期文件名：baseline → run-baseline；variant-a1 → run-a1（H 的命名约定） */
    private static Path expectedFile(String name) {
        String expectedName = name.startsWith("variant-") ? name.substring("variant-".length()) : name;
        return repoRoot().resolve("docs/test/slip-cases/expected/run-" + expectedName + ".json");
    }

    private static final List<String> RUNS = List.of("baseline", "variant-a1", "variant-b1", "variant-b2");

    // ------------------------------------------------------------------
    // ① 预期数据自洽：不变量检查器的第一个真实用户
    // ------------------------------------------------------------------

    @Test
    @DisplayName("H 的四个预期运行自身满足五条系统不变量（重复录取 / 汇总 / 余额守恒）")
    void expectedRunsAreSelfConsistent() {
        for (String run : RUNS) {
            SlipCaseLoader.Expected expected = loadExpected(run);
            ScenarioCatalog catalog = loadScenario(run).catalog();
            InMemoryStateWriter snapshot = snapshotOf(expected, catalog);
            SystemInvariants invariants = new SystemInvariants(catalog, snapshot);
            List<String> violations = new ArrayList<>();
            violations.addAll(invariants.checkNoDuplicateAdmission());
            violations.addAll(invariants.checkSummaryConsistent());
            violations.addAll(invariants.checkQuotaConservation());
            assertTrue(violations.isEmpty(),
                    run + " 的预期数据自身不满足不变量（H 侧推演或导出有问题）："
                            + String.join(System.lineSeparator(), violations));
        }
    }

    // ------------------------------------------------------------------
    // ② 引擎复算与预期逐条一致
    // ------------------------------------------------------------------

    /**
     * 比较口径说明：H 的 {@code admitSeq} 是「按批内计划顺序」编号的（H102 三批 4 人先于 H101 三批 4 人），
     * 而本替身的 admitSeq 由引擎侧调用顺序决定。**录取集合（谁录到哪）才是验收对象**，
     * 录取顺序号属于实现细节，故此处按集合比对；顺序一致性留给 B 的引擎按 R-E02/E03 另行断言。
     */
    @Test
    @DisplayName("引擎复算：录取集合与 H 的预期逐条一致（四个运行）")
    void engineMatchesExpectedAdmissions() {
        for (String run : RUNS) {
            SlipCaseLoader.Scenario scenario = loadScenario(run);
            SlipCaseLoader.Expected expected = loadExpected(run);
            TestRun actual = TestRun.of(scenario.catalog(),
                    new FakeEngine(scenario.params().g1(), scenario.params().delta()));

            Set<String> want = new LinkedHashSet<>();
            expected.admissions().forEach(a -> want.add(a.key()));
            Set<String> got = new LinkedHashSet<>(SlipCaseLoader.actualAdmissionKeys(actual.writer()));

            assertEquals(want, got, run + "：录取集合与预期不一致；多出="
                    + minus(got, want) + "，缺失=" + minus(want, got));
        }
    }

    @Test
    @DisplayName("引擎复算：计划余额与 H 的预期逐行一致（四个运行）")
    void engineMatchesExpectedBalances() {
        for (String run : RUNS) {
            SlipCaseLoader.Scenario scenario = loadScenario(run);
            SlipCaseLoader.Expected expected = loadExpected(run);
            TestRun actual = TestRun.of(scenario.catalog(),
                    new FakeEngine(scenario.params().g1(), scenario.params().delta()));

            Map<String, InMemoryStateWriter.BalanceRow> got = SlipCaseLoader.actualBalances(actual.writer());
            assertEquals(expected.balances().keySet(), got.keySet(), run + "：余额行集合不一致");

            List<String> diffs = new ArrayList<>();
            for (Map.Entry<String, SlipCaseLoader.ExpectedBalance> e : expected.balances().entrySet()) {
                InMemoryStateWriter.BalanceRow row = got.get(e.getKey());
                SlipCaseLoader.ExpectedBalance want = e.getValue();
                if (row.initialQuota() != want.initialQuota()
                        || row.transferredIn() != want.transferredIn()
                        || row.remaining() != want.remaining()) {
                    diffs.add(e.getKey() + " 期望(初始=" + want.initialQuota() + ", 转入=" + want.transferredIn()
                            + ", 剩余=" + want.remaining() + ") 实际(初始=" + row.initialQuota()
                            + ", 转入=" + row.transferredIn() + ", 剩余=" + row.remaining() + ")");
                }
            }
            assertTrue(diffs.isEmpty(), run + "：余额与预期不一致：" + String.join(System.lineSeparator(), diffs));
        }
    }

    @Test
    @DisplayName("引擎复算：四个运行全流程均满足五条系统不变量")
    void engineRunsSatisfyAllInvariants() {
        for (String run : RUNS) {
            SlipCaseLoader.Scenario scenario = loadScenario(run);
            TestRun actual = TestRun.of(scenario.catalog(),
                    new FakeEngine(scenario.params().g1(), scenario.params().delta()));
            actual.invariants().assertAll();
            assertTrue(actual.writer().isFinished(), run + "：引擎未调用 finish（契约 S6）");
        }
    }

    // ------------------------------------------------------------------
    // ③ 滑档案例的关键结论（H 文档 §四/§五/§六）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("案例一：秦朗（18）三批未录、四批被 H103 录取")
    void caseOneQinLangSlipsAtBatchThreeThenAdmittedAtFour() {
        TestRun run = runBaseline();
        InMemoryStateWriter.AdmitRecord record = run.admissionOf(18);
        assertEquals(4, record.batch(), "秦朗应在四批被录取");
        assertEquals(121L, record.planId(), "秦朗四批录取计划应为 H103（plan 121）");
        // 三批的两个志愿都应有「名额已满」的跳过记录（落选解释证据，R-K）
        assertTrue(run.writer().logs().stream().anyMatch(l -> l.isSkip() && l.studentId() == 18
                        && l.batch() != null && l.batch() == 3 && "名额已满".equals(l.reason())),
                "秦朗三批落选必须留下 reason=名额已满 的日志");
    }

    @Test
    @DisplayName("案例二：高博文（20）全程未录取")
    void caseTwoGaoBowenNeverAdmitted() {
        TestRun run = runBaseline();
        assertEquals(null, run.admissionOf(20), "高博文应全程未录取");
    }

    @Test
    @DisplayName("同梯度反例：601 分许嘉禾（第一志愿）抢走 H101 末位，630/628/626（第二志愿）全部落选")
    void sameGradientLowerScoreWithEarlierChoiceWins() {
        TestRun run = runBaseline();
        assertEquals(103L, run.admissionOf(21).planId(), "许嘉禾（601）应被 H101 三批录取");
        assertEquals(3, run.admissionOf(21).batch());
        for (long studentId : List.of(18L, 19L, 20L)) {
            assertTrue(run.writer().logs().stream().anyMatch(l -> l.isSkip() && l.studentId() == studentId
                            && l.batch() != null && l.batch() == 3 && "名额已满".equals(l.reason())),
                    "考生 " + studentId + " 三批 H101 应因名额已满落选");
        }
    }

    @Test
    @DisplayName("完整录取：baseline 录取 29 人，未录取 3 人")
    void baselineAdmitted29Unadmitted3() {
        TestRun run = runBaseline();
        assertEquals(29, run.writer().admits().size());
        long unadmitted = run.catalog().students().size() - run.writer().admits().size();
        assertEquals(3, unadmitted);
    }

    @Test
    @DisplayName("变体 B2（只改四批志愿）：只有高博文一人结果变化")
    void variantB2OnlyGaoBowenChanges() {
        TestRun baseline = runBaseline();
        SlipCaseLoader.Scenario b2 = loadScenario("variant-b2");
        TestRun variant = TestRun.of(b2.catalog(), new FakeEngine(b2.params().g1(), b2.params().delta()));

        List<Long> changed = new ArrayList<>();
        for (var student : baseline.catalog().students()) {
            var a = baseline.admissionOf(student.studentId());
            var b = variant.admissionOf(student.studentId());
            String keyA = a == null ? "未录取" : a.batch() + "|" + a.planId();
            String keyB = b == null ? "未录取" : b.batch() + "|" + b.planId();
            if (!keyA.equals(keyB)) {
                changed.add(student.studentId());
            }
        }
        assertEquals(List.of(20L), changed, "B2 变体应只改变高博文（20）一人的录取结果");
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static TestRun runBaseline() {
        SlipCaseLoader.Scenario scenario = loadScenario("baseline");
        return TestRun.of(scenario.catalog(),
                new FakeEngine(scenario.params().g1(), scenario.params().delta()));
    }

    private static SlipCaseLoader.Scenario loadScenario(String run) {
        try {
            return SlipCaseLoader.loadScenario(dataFile(run));
        } catch (Exception e) {
            throw new IllegalStateException("加载滑档数据集失败：" + dataFile(run) + "（测试需在 backend/ 目录下运行）", e);
        }
    }

    private static SlipCaseLoader.Expected loadExpected(String run) {
        try {
            return SlipCaseLoader.loadExpected(expectedFile(run));
        } catch (Exception e) {
            throw new IllegalStateException("加载滑档预期失败：" + expectedFile(run), e);
        }
    }

    /** 用 H 的预期数据构造只读快照：余额行 + 按 admitSeq 回放的录取记录（用于检查预期自身是否自洽） */
    private static InMemoryStateWriter snapshotOf(SlipCaseLoader.Expected expected, ScenarioCatalog catalog) {
        InMemoryStateWriter writer = InMemoryStateWriter.empty();
        List<com.gzhu.admission.statewriter.cmd.PlanBalanceInit> inits = new ArrayList<>();
        expected.balances().values().forEach(b -> {
            var init = new com.gzhu.admission.statewriter.cmd.PlanBalanceInit();
            init.setPlanId(b.planId());
            init.setJuniorId(b.juniorId());
            init.setInitialQuota(b.initialQuota());
            inits.add(init);
        });
        writer.initBalances(1L, inits);

        // 把预期录取顺序按 admitSeq 回放；二批按考生的初中定位名额行（R-G03）
        java.util.concurrent.atomic.AtomicLong seq = new java.util.concurrent.atomic.AtomicLong(0);
        expected.admissions().stream()
                .sorted((x, y) -> Long.compare(x.admitSeq(), y.admitSeq()))
                .forEach(a -> {
                    String juniorId = null;
                    if (a.batch() == 2) {
                        ScenarioCatalog.StudentRule student = catalog.students().stream()
                                .filter(s -> s.studentId() == a.studentId()).findFirst().orElseThrow();
                        juniorId = student.juniorId();
                    }
                    var cmd = new com.gzhu.admission.statewriter.cmd.AdmitCmd();
                    cmd.setRunId(1L);
                    cmd.setStudentId(a.studentId());
                    cmd.setPlanId(a.planId());
                    cmd.setJuniorId(juniorId);
                    cmd.setBatch(a.batch());
                    cmd.setChoiceOrder(a.choiceOrder());
                    cmd.setAdmitSeq(seq.incrementAndGet());
                    cmd.setGradLevel(0);
                    cmd.setChoiceRound(a.choiceOrder());
                    cmd.setBalanceAfter(0);
                    try {
                        writer.admit(cmd);
                    } catch (RuntimeException e) {
                        throw new IllegalStateException("回放 H 的预期录取失败：" + a, e);
                    }
                });
        return writer;
    }

    private static Set<String> minus(Set<String> a, Set<String> b) {
        Set<String> copy = new LinkedHashSet<>(a);
        copy.removeAll(b);
        return copy;
    }
}
