package com.gzhu.admission.testsupport;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 12 个必测场景的基线对照（SC-01 … SC-12），与 E 的人工推演逐条对答案。
 *
 * <p><b>验收规格书</b>：E 的小数据集与 12 场景推演（`docs/dataset/scenes/sc-*.json`
 * 输入 + `docs/expected-results/scene-*.csv` 预期），封版 tag {@code pre-test-v1}。
 * 本类不改动这些数据，只读取并逐条比对——「不得用系统输出反充人工预期」的反向保障。</p>
 *
 * <p><b>数据依赖</b>：E 的 PR（#43, {@code feature/pretest-e}）尚未合并进 main 时，
 * 数据位于本地检出的 {@code ../.pretest-e/docs/dataset}；合并后自动切到
 * {@code ../docs/dataset}。也可用环境变量 {@code PRETEST_DATA_DIR} 指定。
 * 找不到数据时用 JUnit assumption 跳过，不误报失败。</p>
 *
 * <p><b>被测对象</b>：当前用 {@link FakeEngine}（与 E 的核算器同结构的参考实现）验证
 * 「测试基建 + 预期数据」自洽；B 的引擎就绪后，把 {@link #engine()} 换成
 * {@link EngineUnderTest} 适配器，本类即是 12 场景验收。</p>
 */
@DisplayName("12 必测场景基线对照（E 推演封版 pre-test-v1）")
class Scenario12BaselineTest {

    /**
     * 被测引擎：B 的引擎已接入（{@link RealEngineAdapter}），12 场景跑的是真实引擎。
     * 若需回归测试基建本身，可临时换回 {@code new FakeEngine(scene.params().g1(), scene.params().delta())}。
     */
    private static EngineUnderTest engine(EPretestLoader.Scene scene) {
        return new RealEngineAdapter();
    }

    private static Path datasetDir() {
        Path dir = EPretestLoader.locateDatasetDir();
        Assumptions.assumeTrue(dir != null,
                "未找到 E 的 12 场景数据集（docs/dataset）；合并 E 的 PR 或设置 PRETEST_DATA_DIR 后再跑");
        return dir;
    }

    // ------------------------------------------------------------------
    // 12 个场景：逐个跑 + 与预期逐条比对
    // ------------------------------------------------------------------

    @Test
    @DisplayName("SC-01 ~ SC-12：录取集合、余额、逐轮日志与 E 的预期逐条一致")
    void allTwelveScenesMatchExpectedResults() throws Exception {
        Path dir = datasetDir();
        List<EPretestLoader.Scene> scenes = EPretestLoader.loadAllScenes(dir);
        assertEquals(12, scenes.size(), "必须正好 12 个场景");

        List<String> failures = new ArrayList<>();
        for (EPretestLoader.Scene scene : scenes) {
            try {
                verifyScene(dir, scene);
            } catch (AssertionError e) {
                failures.add(scene.id() + " " + e.getMessage());
            }
        }
        assertTrue(failures.isEmpty(), "以下场景与 E 的预期不一致：" + System.lineSeparator()
                + String.join(System.lineSeparator(), failures));
    }

    private void verifyScene(Path datasetDir, EPretestLoader.Scene scene) throws Exception {
        TestRun run = TestRun.of(scene.catalog(), engine(scene));
        // ① 五条系统不变量必须先过（一票否决，R-L08）
        run.invariants().assertAll();

        // ② 逐轮日志与预期 CSV 的「投档」行逐条比对
        Path csvFile = EPretestLoader.expectedDirOf(datasetDir).resolve(sceneFileName(scene.id()));
        EPretestLoader.Expected expected = EPretestLoader.loadExpected(csvFile);
        List<EPretestLoader.TraceRow> expectedRows = expected.trace();
        List<EPretestLoader.TraceRow> actualRows = toTraceRows(scene.id(), scene.catalog(), run.writer());
        assertEquals(expectedRows.size(), actualRows.size(),
                scene.id() + " 逐轮记录条数不一致：预期 " + expectedRows.size() + " 条，实际 " + actualRows.size() + " 条");

        for (int i = 0; i < expectedRows.size(); i++) {
            EPretestLoader.TraceRow want = expectedRows.get(i);
            EPretestLoader.TraceRow got = actualRows.get(i);
            String where = scene.id() + " 第 " + (i + 1) + " 条投档记录";
            assertEquals(want.studentId(), got.studentId(), where + " 考生号");
            assertEquals(want.batch(), got.batch(), where + " 批次");
            assertEquals(want.gradLevel(), got.gradLevel(), where + " 梯度");
            assertEquals(want.choiceRound(), got.choiceRound(), where + " 志愿轮次");
            assertEquals(want.schoolId(), got.schoolId(), where + " 目标高中");
            assertEquals(want.planId(), got.planId(), where + " 计划");
            assertEquals(want.action(), got.action(), where + " 动作");
            assertEquals(want.balanceAfter(), got.balanceAfter(), where + " 当时余额");
            // 原因只比对「口径关键词」（名额已满 / 未达控制线 / 不在自招资格名单），
            // 预期里的括号补充（如「考核排名 3」）属于排版信息，不作为口径差异
            assertTrue(sameReason(want.reason(), got.reason()),
                    where + " 原因不一致：预期=" + want.reason() + "，实际=" + got.reason());
        }

        // ③ 计划余额与预期「计划结算」行逐条比对
        Map<String, Integer> wantBalances = new LinkedHashMap<>();
        for (EPretestLoader.Settlement s : expected.settlements()) {
            wantBalances.put(balanceKey(s.planId(), s.juniorId()), s.remaining());
        }
        Map<String, Integer> gotBalances = new LinkedHashMap<>();
        run.writer().balances().forEach(b -> gotBalances.put(balanceKey(b.planId(), b.juniorId()), b.remaining()));
        assertEquals(wantBalances, gotBalances, scene.id() + " 计划余额与预期不一致");

        // ④ 结转与预期「结转」行比对（条数与金额）
        List<EPretestLoader.TransferRow> wantTransfers = expected.transfers();
        assertEquals(wantTransfers.size(), run.writer().transfers().size(),
                scene.id() + " 结转条数与预期不一致");
        for (int i = 0; i < wantTransfers.size(); i++) {
            assertEquals(wantTransfers.get(i).amount(), run.writer().transfers().get(i).amount(),
                    scene.id() + " 第 " + (i + 1) + " 次结转金额不一致");
        }
    }

    // ------------------------------------------------------------------
    // 单场景可读性：每个场景单独一个失败点，便于课程日逐个对答案
    // ------------------------------------------------------------------

    @Test
    @DisplayName("SC-01 梯度优先（R-E02/E05）")
    void sc01() throws Exception {
        verifySingle(1);
    }

    @Test
    @DisplayName("SC-02 同梯度志愿优先（R-E03/E04）")
    void sc02() throws Exception {
        verifySingle(2);
    }

    @Test
    @DisplayName("SC-03 一批控制线严格大于（R-F02 裁决 #1）")
    void sc03() throws Exception {
        verifySingle(3);
    }

    @Test
    @DisplayName("SC-04 一批按考核排名、不走梯度（R-F01/F04）")
    void sc04() throws Exception {
        verifySingle(4);
    }

    @Test
    @DisplayName("SC-05 二批名额隔离（R-G01/G02/G03）")
    void sc05() throws Exception {
        verifySingle(5);
    }

    @Test
    @DisplayName("SC-06 二批结转（R-H03/H06/H08）")
    void sc06() throws Exception {
        verifySingle(6);
    }

    @Test
    @DisplayName("SC-07 一批结转与三、四批不互转（R-H02/H05）")
    void sc07() throws Exception {
        verifySingle(7);
    }

    @Test
    @DisplayName("SC-08 前批录取即锁定（R-D04/R-H01）")
    void sc08() throws Exception {
        verifySingle(8);
    }

    @Test
    @DisplayName("SC-09 前批落选不影响后批（R-D04）")
    void sc09() throws Exception {
        verifySingle(9);
    }

    @Test
    @DisplayName("SC-10 最低分 ≠ 末位考生分数（R-K01/K02/K03）")
    void sc10() throws Exception {
        verifySingle(10);

        // 统计口径显式断言（E 推演 §SC-10：3 人录取，最低分 640 志愿 1，末位 650 志愿 3）
        TestRun run = runOf(10);
        PlanStat stat = statOf(run, 1301, null);
        assertEquals(3, stat.count(), "SC-10 计划 1301 应录 3 人");
        assertEquals(640, stat.minScore(), "最低录取分 = min(总分)（R-K01）");
        assertEquals(1, stat.minTieRank(), "最低分者的同分序号");
        assertEquals(3, stat.lastChoice(), "末位考生的志愿序号（R-K02）");
        assertEquals(650, stat.lastScore(), "末位考生分数（R-K02）");
        assertEquals(1, stat.lastTieRank(), "末位考生的同分序号");
        assertTrue(!Objects.equals(stat.minScore(), stat.lastScore()),
                "最低分与末位分数不得混算（R-K03）");
    }

    @Test
    @DisplayName("SC-11 无人录取显示「无」（R-K04）")
    void sc11() throws Exception {
        verifySingle(11);

        // 无人录取时统计字段必须为 null 而不是 0（R-K04）
        TestRun run = runOf(11);
        assertEquals(0, run.writer().admits().size(), "SC-11 不应有任何录取");
        assertEquals(2, run.remainingOf(1301, null), "无人达线，计划名额一个没动（R-B06）");
        PlanStat stat = statOf(run, 1301, null);
        assertEquals(0, stat.count(), "录取数为 0");
        assertNull(stat.minScore(), "无人录取时最低分必须是 null（R-K04）");
        assertNull(stat.lastScore(), "无人录取时末位考生必须是 null（R-K04）");
        assertNull(stat.lastChoice(), "无人录取时末位志愿序号必须是 null（R-K04）");
    }

    @Test
    @DisplayName("SC-12 边界分与同分序号（R-B05/B06/E06）")
    void sc12() throws Exception {
        verifySingle(12);
    }

    private void verifySingle(int index) throws Exception {
        Path dir = datasetDir();
        List<EPretestLoader.Scene> all = EPretestLoader.loadAllScenes(dir);
        EPretestLoader.Scene scene = all.get(index - 1);
        verifyScene(dir, scene);
    }

    /** 取第 index 个场景跑一遍（供统计口径断言二次使用） */
    private static TestRun runOf(int index) throws Exception {
        Path dir = datasetDir();
        List<EPretestLoader.Scene> all = EPretestLoader.loadAllScenes(dir);
        EPretestLoader.Scene scene = all.get(index - 1);
        return TestRun.of(scene.catalog(), engine(scene));
    }

    // ------------------------------------------------------------------
    // 统计口径（R-K01~K04）：从录取记录回算计划五字段，不依赖引擎内部统计
    // ------------------------------------------------------------------

    /**
     * 计划级统计快照。null 表示「无」——无人录取时最低分/末位考生必须是 null 而非 0（R-K04）。
     *
     * @param count       录取人数（R-K01）
     * @param minScore    最低录取分（按总分，同分取序号小者）（R-K01）
     * @param minTieRank  最低分者的同分序号
     * @param lastChoice  末位考生的志愿序号（R-K02）
     * @param lastScore   末位考生的分数（R-K02）
     * @param lastTieRank 末位考生的同分序号
     */
    private record PlanStat(int count, Integer minScore, Integer minTieRank,
                            Integer lastChoice, Integer lastScore, Integer lastTieRank) {
    }

    /**
     * 按 planId（+ juniorId）回算统计五字段。
     *
     * <p>「末位考生」= admitSeq 最大的那位——即本计划最后一个被录取的人，与任务书「末位考生信息」同义。
     * 「最低录取分」= 全部录取者中总分最低者，与末位考生可能不是同一人（R-K03 的核心）。</p>
     */
    private static PlanStat statOf(TestRun run, long planId, String juniorId) {
        List<InMemoryStateWriter.AdmitRecord> records = new ArrayList<>(run.writer().admits().stream()
                .filter(r -> r.planId() == planId && Objects.equals(r.juniorId(), juniorId))
                .toList());
        if (records.isEmpty()) {
            return new PlanStat(0, null, null, null, null, null);
        }
        records.sort(Comparator.comparingLong(InMemoryStateWriter.AdmitRecord::admitSeq));
        InMemoryStateWriter.AdmitRecord last = records.get(records.size() - 1);
        InMemoryStateWriter.AdmitRecord lowest = records.stream()
                .min(Comparator.comparingInt((InMemoryStateWriter.AdmitRecord r) ->
                                run.catalog().student(r.studentId()).score())
                        .thenComparingInt(r -> run.catalog().student(r.studentId()).tieRank()))
                .orElseThrow();
        return new PlanStat(records.size(),
                run.catalog().student(lowest.studentId()).score(),
                run.catalog().student(lowest.studentId()).tieRank(),
                last.choiceOrder(),
                run.catalog().student(last.studentId()).score(),
                run.catalog().student(last.studentId()).tieRank());
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static String sceneFileName(String sceneId) {
        return "scene-" + sceneId.replaceAll("\\D", "") + ".csv";
    }

    /** 把内存替身的日志转成与预期 CSV 同构的「投档」行（按 E 的排序：批次 → 梯度 → 轮次 → 计划） */
    private static List<EPretestLoader.TraceRow> toTraceRows(String sceneId, ScenarioCatalog catalog,
                                                            InMemoryStateWriter writer) {
        List<InMemoryStateWriter.LogRow> logs = new ArrayList<>(writer.logs());
        logs.sort(Comparator
                .comparingInt((InMemoryStateWriter.LogRow l) -> l.batch() == null ? 0 : l.batch())
                .thenComparingInt(InMemoryStateWriter.LogRow::gradLevel)
                .thenComparingInt(InMemoryStateWriter.LogRow::choiceRound)
                .thenComparingLong(InMemoryStateWriter.LogRow::planId)
                .thenComparingLong(InMemoryStateWriter.LogRow::seq));
        List<EPretestLoader.TraceRow> rows = new ArrayList<>();
        for (InMemoryStateWriter.LogRow log : logs) {
            rows.add(new EPretestLoader.TraceRow(
                    sceneId, log.studentId(), log.batch() == null ? 0 : log.batch(),
                    log.gradLevel(), log.choiceRound(), schoolOf(catalog, log.planId()), log.planId(), null,
                    log.isAdmit() ? "录取" : "跳过", log.balanceAfter(), log.reason()));
        }
        return rows;
    }

    private static long schoolOf(ScenarioCatalog catalog, long planId) {
        return catalog.plans().stream()
                .filter(p -> p.planId() == planId)
                .map(ScenarioCatalog.PlanRule::schoolId)
                .findFirst().orElse(-1L);
    }

    /** 原因口径归一：预期里的括号补充（考核排名等）不算口径差异 */
    private static boolean sameReason(String expected, String actual) {
        String e = expected == null ? "" : expected;
        String a = actual == null ? "" : actual;
        if (e.isBlank() && a.isBlank()) {
            return true;
        }
        String eKey = e.split("（")[0].trim();
        String aKey = a.split("（")[0].trim();
        return eKey.equals(aKey);
    }

    private static String balanceKey(long planId, String juniorId) {
        return planId + "|" + (juniorId == null ? "" : juniorId);
    }

    /** 自检：数据集与预期文件成对存在（防止只拷了一半数据） */
    @Test
    @DisplayName("数据完整性自检：12 份输入 + 12 份预期都在")
    void datasetIsComplete() {
        Path dir = EPretestLoader.locateDatasetDir();
        Assumptions.assumeTrue(dir != null, "未找到 E 的数据集");
        Path expectedDir = EPretestLoader.expectedDirOf(dir);
        assertNotNull(expectedDir);
        for (int i = 1; i <= 12; i++) {
            String n = String.format("%02d", i);
            assertTrue(Files.exists(dir.resolve("scenes").resolve("sc-" + n + ".json")),
                    "缺少输入 sc-" + n + ".json");
            assertTrue(Files.exists(expectedDir.resolve("scene-" + n + ".csv")),
                    "缺少预期 scene-" + n + ".csv");
        }
    }

    // 备注：迁移到 B 的引擎时，只需把 engine(scene) 的实现从 FakeEngine 换成适配器；
    // 若 B 的引擎在个别场景与 E 的推演口径不一致，按规划书以 E 的封版推演为准，
    // 差异写入 docs/test/README.md 的「预期/实际对照报告」。
}
