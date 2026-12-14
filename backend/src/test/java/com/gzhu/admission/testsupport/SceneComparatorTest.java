package com.gzhu.admission.testsupport;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * W15 #40 自动对照流水线的自测：
 * 比较器能抓差异、CSV 导出可回读、12 场景参考运行结果全一致。
 */
@DisplayName("W15 自动对照流水线：SceneComparator / SceneCsvWriter / CLI")
class SceneComparatorTest {

    private static Path datasetDir() {
        Path dir = EPretestLoader.locateDatasetDir();
        Assumptions.assumeTrue(dir != null, "未找到 E 的 12 场景数据集（docs/dataset）");
        return dir;
    }

    // ------------------------------------------------------------------
    // 比较器
    // ------------------------------------------------------------------

    @Test
    @DisplayName("逐考生比较：相同的去向表 → 0 处不一致，Markdown 三列固定")
    void identicalOutcomesHaveNoDiff() {
        Map<Long, String> expected = new LinkedHashMap<>();
        expected.put(1L, SceneComparator.destination(3, 1301, 1));
        expected.put(2L, SceneComparator.NOT_ADMITTED);

        SceneComparator.CompareResult result = SceneComparator.compare("SC-T", expected, new LinkedHashMap<>(expected));

        assertTrue(result.allMatch());
        assertEquals(0, result.mismatchCount());
        String md = result.toMarkdown();
        assertTrue(md.startsWith("| 考生号 | 预期去向 | 实际去向 |"), md);
        assertTrue(md.contains("| S01 | 批3·计划1301·志愿1 | 批3·计划1301·志愿1 |"), md);
        assertTrue(md.contains("| S02 | 未录取 | 未录取 |"), md);
        assertTrue(md.contains("不一致：0 处"), md);
    }

    @Test
    @DisplayName("逐考生比较：去向不同 → 不一致数 +1，该行标红带 ❌，固定三列不变")
    void changedDestinationIsFlagged() {
        Map<Long, String> expected = new LinkedHashMap<>();
        expected.put(1L, "批3·计划1301·志愿1");
        expected.put(2L, "批2·计划1201·志愿1");
        Map<Long, String> actual = new LinkedHashMap<>();
        actual.put(1L, "批3·计划1301·志愿1");
        actual.put(2L, "未录取");

        SceneComparator.CompareResult result = SceneComparator.compare("SC-T", expected, actual);

        assertEquals(1, result.mismatchCount());
        SceneComparator.DiffRow diff = result.rows().stream().filter(SceneComparator.DiffRow::mismatch).findFirst().orElseThrow();
        assertEquals(2L, diff.studentId());
        assertEquals("批2·计划1201·志愿1", diff.expected());
        assertEquals("未录取", diff.actual());
        String md = result.toMarkdown();
        assertTrue(md.contains("<span style=\"color:#d00\">❌ 批2·计划1201·志愿1</span>"), md);
        assertTrue(md.contains("<span style=\"color:#d00\">未录取 ❌</span>"), md);
        assertTrue(md.contains("不一致：1 处"), md);
        assertEquals(5, md.split("\n")[0].split("\\|", -1).length, "表头仍是三列（两侧竖线拆出 5 段）");
        assertFalse(md.contains("不一致：0 处"));
    }

    @Test
    @DisplayName("考生集合取并集：一侧缺失的考生也按不一致报出")
    void missingStudentOnOneSideCounts() {
        Map<Long, String> expected = new LinkedHashMap<>();
        expected.put(1L, "未录取");
        expected.put(2L, "未录取");
        Map<Long, String> actual = new LinkedHashMap<>();
        actual.put(1L, "未录取");

        SceneComparator.CompareResult result = SceneComparator.compare("SC-T", expected, actual);

        assertEquals(1, result.mismatchCount());
        assertTrue(result.toMarkdown().contains(
                        "| S02 | <span style=\"color:#d00\">❌ 未录取</span> | <span style=\"color:#d00\">— ❌</span> |"),
                result.toMarkdown());
    }

    // ------------------------------------------------------------------
    // CSV 导出
    // ------------------------------------------------------------------

    @Test
    @DisplayName("SC-01 实际结果导出 CSV 后，可被同一个加载器读回，且去向与预期一致")
    void exportedCsvRoundTripMatchesExpected(@TempDir Path tempDir) throws Exception {
        Path dir = datasetDir();
        EPretestLoader.Scene scene = EPretestLoader.loadAllScenes(dir).get(0);
        TestRun run = TestRun.of(scene.catalog(), new FakeEngine(scene.params().g1(), scene.params().delta()));

        Path actualFile = tempDir.resolve("scene-01.csv");
        SceneCsvWriter.write(scene, run.writer(), actualFile);

        EPretestLoader.Expected actual = EPretestLoader.loadExpected(actualFile);
        EPretestLoader.Expected expected = EPretestLoader.loadExpected(
                EPretestLoader.expectedDirOf(dir).resolve("scene-01.csv"));

        assertEquals(expected.trace().size(), actual.trace().size(), "导出的投档行数应与预期一致");
        for (int i = 0; i < expected.trace().size(); i++) {
            EPretestLoader.TraceRow w = expected.trace().get(i);
            EPretestLoader.TraceRow g = actual.trace().get(i);
            assertEquals(w.studentId(), g.studentId());
            assertEquals(w.batch(), g.batch());
            assertEquals(w.gradLevel(), g.gradLevel());
            assertEquals(w.choiceRound(), g.choiceRound());
            assertEquals(w.planId(), g.planId());
            assertEquals(w.schoolId(), g.schoolId());
            assertEquals(w.action(), g.action());
            assertEquals(w.balanceAfter(), g.balanceAfter());
        }
        assertEquals(expected.settlements().size(), actual.settlements().size());
        assertTrue(Files.exists(actualFile));
    }

    // ------------------------------------------------------------------
    // 流水线 CLI（全 12 场景，参考实现）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("流水线：--engine reference 跑 12 场景，报告产出且不一致数为 0")
    void cliReferenceRunProducesCleanReport(@TempDir Path tempDir) throws Exception {
        Path dir = datasetDir();
        Path out = tempDir.resolve("compare");
        int code = ScenarioCompareCli.run(new String[]{
                "--engine", "reference", "--data", dir.toString(), "--out", out.toString()
        });

        assertEquals(0, code, "参考实现应全部一致");
        Path report = out.resolve("compare-report.md");
        assertTrue(Files.exists(report), "必须产出 compare-report.md");
        String text = Files.readString(report);
        assertTrue(text.contains("总不一致：**0** 处（0 个场景）"), text);
        assertTrue(text.contains("## SC-01"));
        assertTrue(text.contains("| 考生号 | 预期去向 | 实际去向 |"));
        assertTrue(text.contains("不一致：0 处（全部一致）"));
        // 12 个场景的实际 CSV 都落盘
        for (int i = 1; i <= 12; i++) {
            assertTrue(Files.exists(out.resolve("actual").resolve(String.format("scene-%02d.csv", i))),
                    "缺少实际输出 scene-" + i);
        }
    }

    @Test
    @DisplayName("流水线：某场景被改坏（人工构造不一致）时返回 1 且报告含标红行")
    void cliReportsMismatch(@TempDir Path tempDir) throws Exception {
        Path dir = datasetDir();
        // 复制数据集到临时目录并改掉 SC-01 的预期：把某学生分数改高导致预期与实际不一致
        Path fakeDocs = tempDir.resolve("docs");
        Path fakeDataset = fakeDocs.resolve("dataset");
        Path fakeExpected = fakeDocs.resolve("expected-results");
        copyDirectory(dir, fakeDataset);
        copyDirectory(EPretestLoader.expectedDirOf(dir), fakeExpected);
        // 把 SC-01 预期 CSV 中第一条「录取」行改成另一名未录取考生 -> 预期去向变化
        Path csv = fakeExpected.resolve("scene-01.csv");
        String content = Files.readString(csv);
        // 把预期里「S03 录取」改成「S01 录取」（制造预期与实际不一致）
        content = content.replace("SC-01,投档,S03,", "SC-01,投档,S01,");
        Files.writeString(csv, content);

        Path out = tempDir.resolve("compare");
        int code = ScenarioCompareCli.run(new String[]{
                "--engine", "reference", "--data", fakeDataset.toString(), "--out", out.toString()
        });

        assertEquals(1, code, "修改预期后应报出不一致");
        String report = Files.readString(out.resolve("compare-report.md"));
        assertTrue(report.contains("不一致：**"), report);
        assertTrue(report.contains("❌"), "不一致行必须带标红标记");
        assertTrue(report.contains("color:#d00"), "不一致行必须标红");
    }

    private static void copyDirectory(Path from, Path to) throws Exception {
        try (var stream = Files.walk(from)) {
            for (Path p : stream.toList()) {
                Path target = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target);
                }
            }
        }
    }

    // 备注：降级模式（--engine auto 且无 RealEngineAdapter）由 CLI 返回 2，
    // 属阻塞信号而非口径失败；B 的引擎接入后自动切换，无需改测试。
    @Test
    @DisplayName("降级口径：引擎未接入时所有考生实际去向统一标注")
    void engineNotReadyOutcomes() throws Exception {
        Path dir = datasetDir();
        EPretestLoader.Scene scene = EPretestLoader.loadAllScenes(dir).get(0);
        Map<Long, String> outcomes = SceneComparator.engineNotReadyOutcomes(scene);
        assertEquals(scene.catalog().students().size(), outcomes.size());
        assertTrue(outcomes.values().stream().allMatch(v -> v.equals(SceneComparator.ENGINE_NOT_READY)));
    }
}
