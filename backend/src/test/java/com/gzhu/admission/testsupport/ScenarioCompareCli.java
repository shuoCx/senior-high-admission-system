package com.gzhu.admission.testsupport;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 12 场景自动对照流水线入口（F · W15 #40）。
 *
 * <p>流程：读场景配置（{@code docs/dataset/scenes/sc-*.json}）→ 调引擎 → 导出实际结果 CSV
 * （{@code target/compare-report/actual/scene-*.csv}）→ 与 E 的预期 CSV 逐考生对答案
 * → 输出固定三列 diff 报告 {@code compare-report.md}。</p>
 *
 * <p>引擎选择（{@code --engine}）：</p>
 * <ul>
 *   <li>{@code reference}（可简写 {@code fake}）：用 F 的参考实现 {@link FakeEngine}
 *       做流水线自检——能验证「数据 + 预期 + 比较器」三者自洽，<b>不能替代 B 的引擎验收</b>；</li>
 *   <li>{@code auto}（默认）：若存在 B 的实现
 *       {@code com.gzhu.admission.testsupport.RealEngineAdapter}（{@link EngineUnderTest}），
 *       自动使用；否则进入<b>降级模式</b>：实际去向列全部写「引擎未接入」，报告照常产出。</li>
 * </ul>
 *
 * <p>退出码：0 = 全部一致；1 = 存在不一致；2 = 数据缺失 / 引擎未接入（阻塞，非口径失败）。</p>
 *
 * <p>用法（在 {@code backend/} 下）：</p>
 * <pre>
 * mvn -q -DskipTests test-compile exec:java -Dexec.classpathScope=test \
 *   -Dexec.mainClass=com.gzhu.admission.testsupport.ScenarioCompareCli \
 *   -Dexec.args="--engine reference --out target/compare-report"
 * </pre>
 * 或直接运行 {@code scripts/run-compare.ps1} / {@code run-compare.bat}。
 */
public final class ScenarioCompareCli {

    /** B 的引擎适配器类名（B 只需实现 EngineUnderTest 并在测试源码里提供这个类） */
    static final String REAL_ADAPTER_CLASS = "com.gzhu.admission.testsupport.RealEngineAdapter";

    /** 降级标注（引擎未接入） */
    static final String ENGINE_NOT_READY = SceneComparator.ENGINE_NOT_READY;

    private ScenarioCompareCli() {
    }

    @FunctionalInterface
    interface EngineFactory {
        EngineUnderTest create(EPretestLoader.Scene scene);
    }

    public static void main(String[] args) {
        int code;
        try {
            code = run(args);
        } catch (Exception e) {
            System.err.println("[run-compare] 执行失败：" + e.getMessage());
            e.printStackTrace();
            code = 2;
        }
        System.exit(code);
    }

    /** 可被测试直接调用的入口；返回退出码（0/1/2） */
    static int run(String[] args) throws IOException {
        Map<String, String> opts = parseArgs(args);
        String engineMode = opts.getOrDefault("--engine", "auto").toLowerCase();
        if (!engineMode.equals("auto") && !engineMode.equals("reference") && !engineMode.equals("fake")) {
            throw new IllegalArgumentException("--engine 只支持 auto | reference | fake：" + engineMode);
        }
        Path outDir = Path.of(opts.getOrDefault("--out", "target/compare-report"))
                .toAbsolutePath().normalize();
        Path dataDir = opts.containsKey("--data")
                ? Path.of(opts.get("--data")).toAbsolutePath().normalize()
                : EPretestLoader.locateDatasetDir();
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            System.err.println("[run-compare] 找不到 E 的 12 场景数据集（docs/dataset）；"
                    + "请先合并 E 的 PR 或设置 PRETEST_DATA_DIR / --data。");
            writeStatus(outDir, 2);
            return 2;
        }

        boolean useReference = engineMode.equals("reference") || engineMode.equals("fake");
        boolean useReal = !useReference && realAdapterAvailable();
        EngineFactory factory;
        String engineLabel;
        if (useReference) {
            factory = scene -> new FakeEngine(scene.params().g1(), scene.params().delta());
            engineLabel = "reference（F 的 FakeEngine，仅用于流水线自检，不是 B 的引擎验收）";
        } else if (useReal) {
            factory = scene -> newRealAdapter();
            engineLabel = "real（" + REAL_ADAPTER_CLASS + "）";
        } else {
            factory = null;
            engineLabel = "未接入（" + REAL_ADAPTER_CLASS + " 不存在，等待 B 提供引擎适配器）";
        }

        Path expectedDir = EPretestLoader.expectedDirOf(dataDir);
        Path actualDir = outDir.resolve("actual");
        Files.createDirectories(actualDir);

        List<EPretestLoader.Scene> scenes = EPretestLoader.loadAllScenes(dataDir);
        List<SceneComparator.CompareResult> results = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        for (EPretestLoader.Scene scene : scenes) {
            Path expectedFile = expectedDir.resolve(expectedCsvName(scene.id()));
            if (!Files.exists(expectedFile)) {
                notes.add(scene.id() + "：缺少预期 CSV " + expectedFile);
                Map<Long, String> expectedOutcomes = new LinkedHashMap<>();
                results.add(SceneComparator.compare(scene.id(), expectedOutcomes,
                        SceneComparator.engineNotReadyOutcomes(scene)));
                continue;
            }
            EPretestLoader.Expected expected = EPretestLoader.loadExpected(expectedFile);
            Map<Long, String> expectedOutcomes = SceneComparator.expectedOutcomes(scene, expected);
            Map<Long, String> actualOutcomes;
            if (factory == null) {
                actualOutcomes = SceneComparator.engineNotReadyOutcomes(scene);
            } else {
                try {
                    TestRun run = TestRun.of(scene.catalog(), factory.create(scene));
                    try {
                        run.invariants().assertAll();
                    } catch (AssertionError invariantFailure) {
                        notes.add(scene.id() + "：五条系统不变量未通过——" + invariantFailure.getMessage());
                    }
                    SceneCsvWriter.write(scene, run.writer(), actualDir.resolve(expectedCsvName(scene.id())));
                    actualOutcomes = SceneComparator.actualOutcomes(scene, run.writer());
                } catch (RuntimeException engineFailure) {
                    notes.add(scene.id() + "：引擎执行异常——" + engineFailure);
                    actualOutcomes = new LinkedHashMap<>();
                    for (ScenarioCatalog.StudentRule s : scene.catalog().students()) {
                        actualOutcomes.put(s.studentId(), "引擎异常：" + engineFailure.getClass().getSimpleName());
                    }
                }
            }
            results.add(SceneComparator.compare(scene.id(), expectedOutcomes, actualOutcomes));
        }

        int totalMismatch = results.stream().mapToInt(SceneComparator.CompareResult::mismatchCount).sum();
        long mismatchScenes = results.stream().filter(r -> !r.allMatch()).count();
        Path reportFile = outDir.resolve("compare-report.md");
        writeReport(reportFile, engineLabel, dataDir, expectedDir, totalMismatch, mismatchScenes, scenes, results, notes);

        System.out.println("[run-compare] 引擎：" + engineLabel);
        System.out.println("[run-compare] 场景：" + scenes.size()
                + "，不一致：" + totalMismatch + " 处（" + mismatchScenes + " 个场景）");
        System.out.println("[run-compare] 报告：" + reportFile);
        if (!notes.isEmpty()) {
            notes.forEach(n -> System.out.println("[run-compare] 备注：" + n));
        }
        if (factory == null) {
            System.out.println("[run-compare] 降级模式：引擎未接入，实际去向列全部为「" + ENGINE_NOT_READY + "」");
            writeStatus(outDir, 2);
            return 2;
        }
        int exitCode = totalMismatch == 0 ? 0 : 1;
        writeStatus(outDir, exitCode);
        return exitCode;
    }

    /**
     * 记录退出码到 {@code <out>/exit-code.txt}。
     *
     * <p>为什么需要：{@code mvn exec:java} 在本 JVM 内运行，{@code System.exit(n)} 会被
     * Maven 吞成统一的构建失败码 1，无法区分「口径不一致 (1)」和「引擎未接入 (2)」。
     * 外层脚本读取该文件还原真实退出码；直接调用 {@link #run(String[])} 的测试仍用返回值。</p>
     */
    private static void writeStatus(Path outDir, int code) {
        try {
            Files.createDirectories(outDir);
            Files.writeString(outDir.resolve("exit-code.txt"), String.valueOf(code), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // 状态文件只是脚本传码用，写失败不影响报告本身
        }
    }

    // ------------------------------------------------------------------
    // 报告
    // ------------------------------------------------------------------

    private static void writeReport(Path reportFile, String engineLabel, Path dataDir, Path expectedDir,
                                    int totalMismatch, long mismatchScenes, List<EPretestLoader.Scene> scenes,
                                    List<SceneComparator.CompareResult> results, List<String> notes)
            throws IOException {
        Files.createDirectories(reportFile.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("# 12 场景逐考生对照报告").append("\n\n");
        sb.append("- 生成时间：").append(LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).append("\n");
        sb.append("- 引擎：").append(engineLabel).append("\n");
        sb.append("- 场景输入：").append(dataDir).append("\n");
        sb.append("- 预期结果：").append(expectedDir).append("\n");
        sb.append("- 对照口径：固定三列 `考生号 | 预期去向 | 实际去向`；不一致行标红（HTML span）并带 ❌\n");
        sb.append("- 总不一致：**").append(totalMismatch).append("** 处（")
                .append(mismatchScenes).append(" 个场景）\n\n");

        for (int i = 0; i < scenes.size(); i++) {
            EPretestLoader.Scene scene = scenes.get(i);
            SceneComparator.CompareResult result = results.get(i);
            sb.append("## ").append(scene.id());
            if (scene.title() != null && !scene.title().isBlank()) {
                sb.append(" ").append(scene.title());
            }
            sb.append("\n\n");
            if (!result.allMatch()) {
                sb.append("> ⚠️ 本场景不一致 ").append(result.mismatchCount()).append(" 处\n\n");
            }
            sb.append(result.toMarkdown()).append("\n");
        }
        if (!notes.isEmpty()) {
            sb.append("## 备注\n\n");
            for (String note : notes) {
                sb.append("- ").append(note).append("\n");
            }
            sb.append("\n");
        }
        Files.writeString(reportFile, sb.toString(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // 参数与适配器加载
    // ------------------------------------------------------------------

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> opts = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                throw new IllegalArgumentException("无法识别的参数：" + arg);
            }
            int eq = arg.indexOf('=');
            if (eq > 0) {
                opts.put(arg.substring(0, eq), arg.substring(eq + 1));
            } else {
                if (i + 1 >= args.length) {
                    throw new IllegalArgumentException("参数缺少取值：" + arg);
                }
                opts.put(arg, args[++i]);
            }
        }
        return opts;
    }

    private static boolean realAdapterAvailable() {
        try {
            Class.forName(REAL_ADAPTER_CLASS);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static EngineUnderTest newRealAdapter() {
        try {
            Class<?> clazz = Class.forName(REAL_ADAPTER_CLASS);
            Constructor<?> constructor = clazz.getDeclaredConstructor();
            constructor.setAccessible(true);
            return (EngineUnderTest) constructor.newInstance();
        } catch (Exception e) {
            throw new IllegalStateException("无法实例化 " + REAL_ADAPTER_CLASS
                    + "（需要一个无参构造器并实现 EngineUnderTest）", e);
        }
    }

    private static String expectedCsvName(String sceneId) {
        String n = sceneId.replaceAll("\\D", "");
        if (n.length() == 1) {
            n = "0" + n;
        }
        return "scene-" + n + ".csv";
    }
}
