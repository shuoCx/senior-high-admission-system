package com.gzhu.admission.testsupport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 12 场景逐考生对照器（F · W15 #40「自动对照流水线」）。
 *
 * <p>输入两份结果：E 的人工推演预期（`docs/expected-results/scene-*.csv`）
 * 与引擎实际输出，输出固定三列 diff：{@code 考生号 | 预期去向 | 实际去向}。
 * 与 {@link Scenario12BaselineTest} 的区别：后者逐轮、逐字段地证明引擎实现正确；
 * 本类是**验收口径**的对答案视图——每个考生最终去了哪里，预期与实际是否一致，
 * 给 A/E 走查时一眼能看出差异落在谁身上。</p>
 *
 * <p>「去向」口径：</p>
 * <ul>
 *   <li>被录取 → {@code 批X·计划P·志愿V}（批次 / 计划编号 / 志愿序号，均取自推演口径）；</li>
 *   <li>未录取 → {@code 未录取}；</li>
 *   <li>引擎不可用 → {@code 引擎未接入}。</li>
 * </ul>
 *
 * <p>考生集合以场景输入的学生为准（而不是只比对「预期里被录取的人」），
 * 这样才能抓到「预期未录、实际被录」的反向差异。</p>
 */
final class SceneComparator {

    static final String NOT_ADMITTED = "未录取";
    static final String ENGINE_NOT_READY = "引擎未接入";

    private SceneComparator() {
    }

    /** 一行 diff。{@code expected} / {@code actual} 为去向描述 */
    record DiffRow(long studentId, String expected, String actual, boolean mismatch) {
    }

    /** 一个场景的比对结果 */
    record CompareResult(String sceneId, List<DiffRow> rows, int mismatchCount) {
        boolean allMatch() {
            return mismatchCount == 0;
        }

        /** 固定三列 Markdown 表格；不一致行整体标红（HTML span）并加 ❌ 标记 */
        String toMarkdown() {
            StringBuilder sb = new StringBuilder();
            sb.append("| 考生号 | 预期去向 | 实际去向 |").append(System.lineSeparator());
            sb.append("|---|---|---|").append(System.lineSeparator());
            for (DiffRow row : rows) {
                String expectedCell = cell(row.expected());
                String actualCell = cell(row.actual());
                if (row.mismatch()) {
                    // 标红：HTML span 兼容 Markdown 渲染；控制台/纯文本下 ❌ 仍清晰可见
                    expectedCell = "<span style=\"color:#d00\">❌ " + expectedCell + "</span>";
                    actualCell = "<span style=\"color:#d00\">" + actualCell + " ❌</span>";
                }
                sb.append("| ").append(studentLabel(row.studentId())).append(" | ")
                        .append(expectedCell).append(" | ").append(actualCell).append(" |")
                        .append(System.lineSeparator());
            }
            sb.append(System.lineSeparator())
                    .append("不一致：").append(mismatchCount).append(" 处")
                    .append(mismatchCount == 0 ? "（全部一致）" : "（见标红行）")
                    .append(System.lineSeparator());
            return sb.toString();
        }

        private static String cell(String value) {
            return value == null ? "—" : value.replace("|", "\\|");
        }

        /** 与 E 的 CSV 口径一致：考生号显示为 S01 / S02 … */
        private static String studentLabel(long studentId) {
            return String.format("S%02d", studentId);
        }
    }

    // ------------------------------------------------------------------
    // 口径转换
    // ------------------------------------------------------------------

    /** 预期侧：从 E 的预期 CSV（投档行中的「录取」）得到每位考生去向；未录取填「未录取」 */
    static Map<Long, String> expectedOutcomes(EPretestLoader.Scene scene, EPretestLoader.Expected expected) {
        Map<Long, String> outcomes = emptyOutcomes(scene);
        for (EPretestLoader.TraceRow row : expected.trace()) {
            if ("录取".equals(row.action())) {
                outcomes.put(row.studentId(), destination(row.batch(), row.planId(), row.choiceRound()));
            }
        }
        return outcomes;
    }

    /** 实际侧：从内存替身的录取记录得到每位考生去向；未录取填「未录取」 */
    static Map<Long, String> actualOutcomes(EPretestLoader.Scene scene, InMemoryStateWriter writer) {
        Map<Long, String> outcomes = emptyOutcomes(scene);
        for (InMemoryStateWriter.AdmitRecord record : writer.admits()) {
            outcomes.put(record.studentId(),
                    destination(record.batch(), record.planId(), record.choiceOrder()));
        }
        return outcomes;
    }

    /** 引擎未接入时的降级结果：所有考生实际去向 = 「引擎未接入」，用于产出阻塞版 diff 报告 */
    static Map<Long, String> engineNotReadyOutcomes(EPretestLoader.Scene scene) {
        Map<Long, String> outcomes = new LinkedHashMap<>();
        scene.catalog().students().forEach(s -> outcomes.put(s.studentId(), ENGINE_NOT_READY));
        return outcomes;
    }

    static String destination(int batch, long planId, int choiceOrder) {
        return "批" + batch + "·计划" + planId + "·志愿" + choiceOrder;
    }

    private static Map<Long, String> emptyOutcomes(EPretestLoader.Scene scene) {
        Map<Long, String> outcomes = new LinkedHashMap<>();
        scene.catalog().students().stream()
                .sorted((a, b) -> Long.compare(a.studentId(), b.studentId()))
                .forEach(s -> outcomes.put(s.studentId(), NOT_ADMITTED));
        return outcomes;
    }

    // ------------------------------------------------------------------
    // 比对
    // ------------------------------------------------------------------

    /**
     * 比对两份去向表，固定输出三列 diff。
     *
     * <p>考生集合取两份 map 的并集（按考生号升序）；一侧缺失按「—」处理并视为不一致。</p>
     */
    static CompareResult compare(String sceneId, Map<Long, String> expected, Map<Long, String> actual) {
        TreeSet<Long> ids = new TreeSet<>();
        ids.addAll(expected.keySet());
        ids.addAll(actual.keySet());
        List<DiffRow> rows = new ArrayList<>();
        int mismatch = 0;
        for (Long id : ids) {
            String e = expected.getOrDefault(id, "—");
            String a = actual.getOrDefault(id, "—");
            boolean differ = !Objects.equals(e, a);
            if (differ) {
                mismatch++;
            }
            rows.add(new DiffRow(id, e, a, differ));
        }
        return new CompareResult(sceneId, rows, mismatch);
    }
}
