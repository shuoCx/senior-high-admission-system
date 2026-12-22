package com.gzhu.admission.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * E（测试①）小数据集与 12 场景输入的加载器。
 *
 * <p>数据格式与 {@link ScenarioCatalog} 同构（见 {@code docs/dataset/README.md}），
 * 只需处理三处对齐：</p>
 * <ol>
 *   <li>考生号是 {@code "S01"} 形态的字符串，转成 {@code long}（取数字部分）；</li>
 *   <li>二批「父计划」（{@code initialQuota=0} 且无 {@code juniorId}）只登记存在性，
 *       不产生余额行（{@link ScenarioCatalog.Builder#batch2Parent}）；</li>
 *   <li>{@code params.L/G1/delta} 取出后作为引擎参数传入（本目录只承载 L）。</li>
 * </ol>
 *
 * <p>预期结果 {@code docs/expected-results/scene-*.csv} 解析器也在这里：
 * CSV 含三类行——{@code 投档}（逐轮记录）、{@code 计划结算}（余额）、{@code 结转}/{@code 汇总}，
 * 本类把它们拆成三张表供逐条对答案。</p>
 */
final class EPretestLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private EPretestLoader() {
    }

    /** 引擎参数 */
    record Params(int g1, int delta, int l) {
    }

    /** 一个场景：编号 + 标题 + 目录 + 参数 */
    record Scene(String id, String title, ScenarioCatalog catalog, Params params) {
    }

    /** CSV 中的一条「投档」记录（逐轮） */
    record TraceRow(String scene, long studentId, int batch, int gradLevel, int choiceRound,
                    long schoolId, long planId, String juniorId, String action, Integer balanceAfter,
                    String reason) {
    }

    /** CSV 中的一条「计划结算」 */
    record Settlement(long planId, String juniorId, int batch, int remaining) {
    }

    /** CSV 中的一条「结转」 */
    record TransferRow(long toPlanId, long schoolId, int amount, Integer balanceAfter, String rawReason) {
    }

    /** 一个场景的预期结果 */
    record Expected(String sceneId, List<TraceRow> trace, List<Settlement> settlements, List<TransferRow> transfers) {
    }

    // ------------------------------------------------------------------
    // 数据集定位
    // ------------------------------------------------------------------

    /**
     * 定位 E 的数据目录。
     *
     * <p>优先取环境变量 {@code PRETEST_DATA_DIR}；否则依次尝试（测试工作目录为 {@code backend/}）：</p>
     * <ol>
     *   <li>{@code ../docs/dataset}——E 的 PR 合并进 main 后的正式位置；</li>
     *   <li>{@code ../../.pretest-e/docs/dataset}——本地检出的 E 数据快照（如 {@code pre-test-v1.1} tag）；</li>
     *   <li>{@code ../.pretest-e/docs/dataset}——在仓库根目录跑测试时的位置。</li>
     * </ol>
     *
     * <p>都没找到返回 null，调用方用 JUnit assumption 跳过，不把别人的目录当失败。</p>
     */
    static Path locateDatasetDir() {
        String fromEnv = System.getenv("PRETEST_DATA_DIR");
        if (fromEnv != null && !fromEnv.isBlank()) {
            Path p = Path.of(fromEnv).toAbsolutePath().normalize();
            return Files.isDirectory(p) ? p : null;
        }
        List<Path> candidates = List.of(
                Path.of("..", "docs", "dataset").toAbsolutePath().normalize(),
                Path.of("..", "..", ".pretest-e", "docs", "dataset").toAbsolutePath().normalize(),
                Path.of("..", ".pretest-e", "docs", "dataset").toAbsolutePath().normalize());
        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** 由数据目录推出预期结果目录（同级 docs/expected-results） */
    static Path expectedDirOf(Path datasetDir) {
        return datasetDir.getParent().resolve("expected-results");
    }

    // ------------------------------------------------------------------
    // 场景加载
    // ------------------------------------------------------------------

    static Scene loadScene(Path jsonFile) throws IOException {
        JsonNode root = MAPPER.readTree(Files.readString(jsonFile, StandardCharsets.UTF_8));
        JsonNode p = root.path("params");
        Params params = new Params(p.path("G1").asInt(), p.path("delta").asInt(), p.path("L").asInt());

        ScenarioCatalog.Builder builder = ScenarioCatalog.builder(params.l());
        for (JsonNode s : root.path("students")) {
            builder.student(studentId(s.path("studentId").asText()), s.path("name").asText(),
                    s.path("juniorId").asText(), s.path("score").asInt(), s.path("tieRank").asInt());
        }
        for (JsonNode plan : root.path("plans")) {
            long planId = plan.path("planId").asLong();
            int batch = plan.path("batch").asInt();
            long schoolId = plan.path("schoolId").asLong();
            String juniorId = plan.path("juniorId").isNull() ? null : plan.path("juniorId").asText();
            int quota = plan.path("initialQuota").asInt();
            Integer controlLine = plan.path("controlLine").isNull() ? null : plan.path("controlLine").asInt();
            String category = plan.path("category").asText("统招");
            if (batch == 2) {
                if (juniorId == null) {
                    builder.batch2Parent(planId, schoolId); // 父计划：只登记存在性
                } else {
                    builder.quotaRow(planId, schoolId, juniorId, quota, planId);
                }
            } else {
                builder.plan(planId, batch, category, controlLine, schoolId, quota);
            }
        }
        for (JsonNode q : root.path("qualifications")) {
            builder.qual(studentId(q.path("studentId").asText()), q.path("schoolId").asLong(),
                    q.path("examRank").asInt());
        }
        for (JsonNode c : root.path("choices")) {
            builder.choice(studentId(c.path("studentId").asText()), c.path("batch").asInt(),
                    c.path("order").asInt(), c.path("schoolId").asLong());
        }
        String id = root.path("datasetId").asText(jsonFile.getFileName().toString());
        return new Scene(id, root.path("title").asText(""), builder.build(), params);
    }

    /** 加载全部 12 个场景（sc-01 … sc-12） */
    static List<Scene> loadAllScenes(Path datasetDir) throws IOException {
        List<Scene> scenes = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            Path file = datasetDir.resolve("scenes").resolve(String.format("sc-%02d.json", i));
            if (!Files.exists(file)) {
                throw new IOException("缺少场景文件：" + file);
            }
            scenes.add(loadScene(file));
        }
        return scenes;
    }

    // ------------------------------------------------------------------
    // 预期结果 CSV 解析
    // ------------------------------------------------------------------

    static Expected loadExpected(Path csvFile) throws IOException {
        List<String> lines = Files.readAllLines(csvFile, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            throw new IOException("预期结果为空：" + csvFile);
        }
        String header = stripBom(lines.get(0));
        String[] columns = header.split(",", -1);
        Map<String, Integer> idx = new LinkedHashMap<>();
        for (int i = 0; i < columns.length; i++) {
            idx.put(columns[i].trim(), i);
        }
        String sceneId = csvFile.getFileName().toString().replace("scene-", "SC-").replace(".csv", "");
        List<TraceRow> trace = new ArrayList<>();
        List<Settlement> settlements = new ArrayList<>();
        List<TransferRow> transfers = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = stripBom(lines.get(i));
            if (line.isBlank()) {
                continue;
            }
            String[] cells = line.split(",", -1);
            String type = cell(cells, idx, "记录类型");
            sceneId = cell(cells, idx, "场景");
            switch (type) {
                case "投档" -> trace.add(new TraceRow(
                        sceneId,
                        studentId(cell(cells, idx, "考生号")),
                        (int) num(cell(cells, idx, "批次")),
                        (int) num(cell(cells, idx, "梯度")),
                        (int) num(cell(cells, idx, "志愿轮次")),
                        (long) num(cell(cells, idx, "目标高中")),
                        (long) num(cell(cells, idx, "计划编号")),
                        emptyToNull(cell(cells, idx, "名额行初中")),
                        cell(cells, idx, "动作"),
                        nullableNum(cell(cells, idx, "当时余额")),
                        emptyToNull(cell(cells, idx, "原因"))));
                case "计划结算" -> settlements.add(new Settlement(
                        (long) num(cell(cells, idx, "计划编号")),
                        emptyToNull(cell(cells, idx, "名额行初中")),
                        (int) num(cell(cells, idx, "批次")),
                        (int) num(cell(cells, idx, "当时余额"))));
                case "结转" -> {
                    // 原因列形如「来源 1201，金额 3，明细 J01 2、J02 1」，金额需从文本里取
                    String rawReason = cell(cells, idx, "原因");
                    transfers.add(new TransferRow(
                            (long) num(cell(cells, idx, "计划编号")),
                            (long) num(cell(cells, idx, "目标高中")),
                            parseAmount(rawReason),
                            nullableNum(cell(cells, idx, "当时余额")),
                            rawReason));
                }
                default -> {
                    // 「汇总」行不参与逐条比对，总数由不变量与录取集合断言覆盖
                }
            }
        }
        return new Expected(sceneId, trace, settlements, transfers);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** "S01" → 1；纯数字原样返回 */
    static long studentId(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("考生号为空");
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            throw new IllegalArgumentException("无法解析考生号：" + raw);
        }
        return Long.parseLong(digits);
    }

    private static String cell(String[] cells, Map<String, Integer> idx, String name) {
        Integer i = idx.get(name);
        if (i == null || i >= cells.length) {
            return "";
        }
        return cells[i].trim();
    }

    private static long num(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        return Long.parseLong(raw.trim());
    }

    private static Integer nullableNum(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return Integer.parseInt(raw.trim());
    }

    private static String emptyToNull(String raw) {
        return raw == null || raw.isBlank() ? null : raw;
    }

    private static String stripBom(String s) {
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    /** 从「来源 1201，金额 3，明细 …」里取结转金额 */
    private static int parseAmount(String rawReason) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("金额\\s*(\\d+)").matcher(rawReason);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
