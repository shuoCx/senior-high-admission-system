package com.gzhu.admission.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #57 · 滑档重跑对照实验（H · 测试③）的可执行驱动。
 *
 * <p>做的事：同一份 E 小数据集两份输入（原始 / 仅改 1 名滑档考生志愿表），
 * 用 B 的 {@code AdmissionEngine}（经 F 的 {@link RealEngineAdapter} 适配）+
 * {@link InMemoryStateWriter} 各跑一次完整 run（runId 分开），
 * 逐考生 diff + 计划 diff，并按契约 §7.3 的 compare 响应结构落成 JSON 存档。</p>
 *
 * <p>为什么不是 HTTP 调 {@code GET /api/runs/{id}/compare}：main（7173338）上
 * {@code RunController} 只有 GET 列表/详情，{@code POST /api/runs} 与 compare 端点尚未实现
 * （G 的后续任务）。本驱动直接驱动同一条引擎链路，输出与契约 §7.3 同构的响应 JSON；
 * 接口合入后可用同一输入回归对拍。</p>
 *
 * <p>运行（在 {@code backend/} 下；输出写回仓库 {@code docs/experiments/} 的 runs/ 与 compare-*.json）：</p>
 * <pre>
 * mvn -B test -Dtest=SlipRerunExperimentTest
 * </pre>
 */
@DisplayName("Issue #57 滑档重跑对照实验：同数据仅改 1 人志愿，两次完整 run + diff")
class SlipRerunExperimentTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ------------------------------------------------------------------
    // 实验定义
    // ------------------------------------------------------------------

    /**
     * 一条实验：base = E 原始数据；variant = 仅改主角志愿表的变体；explanations = 差异说明。
     */
    private record Experiment(String key, String title, String baseRel, String variantRel,
                              long runIdBefore, long runIdAfter,
                              String runNoBefore, String runNoAfter,
                              Map<String, String> changeNotes) {
    }

    @Test
    @DisplayName("主实验 SC-02：刘子谦 700 两志愿落空 → 志愿保守化 → 录取 101 且挤掉张一诺 690")
    void sc02SlipRerun() throws Exception {
        Path repo = repoRoot();
        Path docs = repo.resolve("docs");
        Experiment exp = new Experiment(
                "sc-02",
                "主实验：SC-02 同梯度志愿优先（刘子谦 700，三批 ①103 ②101 → ①101 ②103）",
                "docs/dataset/scenes/sc-02.json",
                "docs/experiments/data/sc-02-variant-conservative.json",
                1L, 2L,
                "SLIP-SC02-BEFORE", "SLIP-SC02-AFTER",
                new LinkedHashMap<>(Map.of(
                        "S02", "主角：志愿表由三批 ①103 ②101 改为 ①101 ②103（更保守，101 前置）；"
                                + "原两志愿均「名额已满」未录取，调整后三批 101 第 1 志愿录取（R-E03/E04）",
                        "S01", "波及（被挤掉）：调整后刘子谦（700）在三批·梯度 2·第 1 志愿轮次与张一诺（690）"
                                + "同报 101；按 R-E04 总分降序刘子谦先录，101 名额 1 用尽（R-L02），"
                                + "张一诺记「名额已满」由录取变为未录取")));

        ObjectNode runBefore = runAndWriteRun(repo, exp, true);
        ObjectNode runAfter = runAndWriteRun(repo, exp, false);
        ObjectNode compare = buildCompare(exp, runBefore, runAfter);
        writeJson(repo.resolve("docs/experiments/compare-sc-02-slip-rerun.json"), compare);

        // ---- 对主实验结果的硬断言（不只看 JSON 文本）----
        assertRunAdmission(runBefore, "S02", false, null, null, null);
        assertRunAdmission(runBefore, "S01", true, 3, 1301L, 1);
        assertRunAdmission(runBefore, "S03", true, 3, 1303L, 1);

        assertRunAdmission(runAfter, "S02", true, 3, 1301L, 1);
        assertRunAdmission(runAfter, "S01", false, null, null, null);
        assertRunAdmission(runAfter, "S03", true, 3, 1303L, 1); // 黄嘉懿不受波及

        JsonNode data = compare.path("data");
        assertEquals(2, data.path("diffStudents").size(), "diff 考生数应为 2（主角 + 被挤掉者）");
        // 按数据集考生顺序输出：S01 张一诺（被挤掉）、S02 刘子谦（主角）
        assertEquals("S01", data.path("diffStudents").get(0).path("studentId").asText());
        assertEquals("S02", data.path("diffStudents").get(1).path("studentId").asText());
        assertEquals(1, data.path("unchangedCount").asInt(), "未变化考生应为 1（黄嘉懿）");
        assertEquals(1, data.path("planDiff").size(), "计划层差异应只涉及 1301 的录取归属变化");
        assertEquals(1301L, data.path("planDiff").get(0).path("planId").asLong());
        assertEquals("[\"S01\"]", data.path("planDiff").get(0).path("runA").path("admittedStudentIds").toString());
        assertEquals("[\"S02\"]", data.path("planDiff").get(0).path("runB").path("admittedStudentIds").toString());

        // R-J03：同快照重复运行结果一致（重跑一次基线与原 runA 的录取集合/日志逐条一致）
        EPretestLoader.Scene base = EPretestLoader.loadScene(repo.resolve(exp.baseRel()));
        TestRun again = TestRun.of(99L, base.catalog(), new RealEngineAdapter());
        again.invariants().assertAll();
        IPList(base, runBefore, again, "SC-02 基线重跑");
    }

    @Test
    @DisplayName("边界对照 DS-00：唯一落空者 S19 470 < L=492（R-B06），改志愿仍无法避免，0 人波及")
    void ds00BelowLineControl() throws Exception {
        Path repo = repoRoot();
        Experiment exp = new Experiment(
                "ds-00",
                "边界对照：DS-00 全流程小数据集（S19 梁彦博 470，四批 104 → 补齐 2~4 批全部可报志愿）",
                "docs/dataset/ds-00.json",
                "docs/experiments/data/ds-00-variant-conservative.json",
                3L, 4L,
                "SLIP-DS00-BEFORE", "SLIP-DS00-AFTER",
                Map.of());

        ObjectNode runBefore = runAndWriteRun(repo, exp, true);
        ObjectNode runAfter = runAndWriteRun(repo, exp, false);
        ObjectNode compare = buildCompare(exp, runBefore, runAfter);
        writeJson(repo.resolve("docs/experiments/compare-ds-00-slip-rerun.json"), compare);

        // 两种输入下：录取 18 / 未录取 1（S19），且无任何考生去向变化
        assertEquals(18, runBefore.path("summary").path("admittedCount").asInt());
        assertEquals(18, runAfter.path("summary").path("admittedCount").asInt());
        assertRunAdmission(runBefore, "S19", false, null, null, null);
        assertRunAdmission(runAfter, "S19", false, null, null, null);

        JsonNode data = compare.path("data");
        assertEquals(0, data.path("diffStudents").size(), "DS-00 对照不应出现任何考生去向变化");
        assertEquals(19, data.path("unchangedCount").asInt());
        assertEquals(0, data.path("planDiff").size());

        // S19 在两次运行中都没有任何投档日志（R-B06 + FAQ-04：低于 L 不进候选池、不写 skip 日志）
        assertTrue(studentNode(runBefore, "S19").path("trace").isEmpty(), "低于 L 不应有投档日志");
        assertTrue(studentNode(runAfter, "S19").path("trace").isEmpty(), "补齐志愿后仍低于 L，不应有投档日志");
    }

    // ------------------------------------------------------------------
    // 单次 run：真实引擎 + 内存 StateWriter
    // ------------------------------------------------------------------

    private static ObjectNode runAndWriteRun(Path repo, Experiment exp, boolean before) throws Exception {
        Path jsonPath = repo.resolve(before ? exp.baseRel() : exp.variantRel());
        EPretestLoader.Scene scene = EPretestLoader.loadScene(jsonPath);
        TestRun run = TestRun.of(before ? exp.runIdBefore() : exp.runIdAfter(),
                scene.catalog(), new RealEngineAdapter());
        new SystemInvariants(scene.catalog(), run.writer()).assertAll();

        ObjectNode root = buildRunJson(repo, exp, scene, run, before);
        Path out = repo.resolve("docs/experiments/runs")
                .resolve(exp.key() + (before ? "-run-before.json" : "-run-after.json"));
        writeJson(out, root);
        return root;
    }

    private static ObjectNode buildRunJson(Path repo, Experiment exp, EPretestLoader.Scene scene,
                                           TestRun run, boolean before) throws Exception {
        Path sourceJson = repo.resolve(before ? exp.baseRel() : exp.variantRel());
        JsonNode raw = MAPPER.readTree(Files.readString(sourceJson, StandardCharsets.UTF_8));
        Map<Long, String> origId = new LinkedHashMap<>();
        for (JsonNode s : raw.path("students")) {
            origId.put(EPretestLoader.studentId(s.path("studentId").asText()), s.path("studentId").asText());
        }
        Map<Long, String> schoolNames = new LinkedHashMap<>();
        for (JsonNode h : raw.path("highSchools")) {
            schoolNames.put(h.path("schoolId").asLong(), h.path("name").asText());
        }
        Map<Long, ScenarioCatalog.PlanRule> planMeta = new LinkedHashMap<>();
        for (ScenarioCatalog.PlanRule p : scene.catalog().plans()) {
            planMeta.putIfAbsent(p.planId(), p);
        }
        InMemoryStateWriter writer = run.writer();

        ObjectNode root = MAPPER.createObjectNode();
        root.put("runId", run.runId());
        root.put("runNo", before ? exp.runNoBefore() : exp.runNoAfter());
        root.put("label", before ? "滑档前" : "滑档后");
        root.put("dataset", scene.id());
        root.put("dataFile", before ? exp.baseRel() : exp.variantRel());
        ObjectNode params = root.putObject("params");
        params.put("g1", scene.params().g1());
        params.put("delta", scene.params().delta());
        params.put("l", scene.params().l());

        ObjectNode summary = root.putObject("summary");
        int total = scene.catalog().students().size();
        long admittedCount = writer.admits().size();
        summary.put("studentCount", total);
        summary.put("admittedCount", admittedCount);
        summary.put("unadmittedCount", total - admittedCount);
        summary.put("transferCount", writer.transfers().size());

        ObjectNode invNode = root.putObject("invariants");
        invNode.put("passed", true);
        invNode.put("report", new SystemInvariants(scene.catalog(), writer).report());

        // 考生明细（按原始考生号顺序）
        ArrayNode studentsArr = root.putArray("students");
        for (ScenarioCatalog.StudentRule s : scene.catalog().students()) {
            long sid = s.studentId();
            ObjectNode st = studentsArr.addObject();
            st.put("studentId", origId.get(sid));
            st.put("name", s.name());
            st.put("juniorId", s.juniorId());
            st.put("score", s.score());
            st.put("tieRank", s.tieRank());

            InMemoryStateWriter.AdmitRecord rec = writer.admissionOf(sid);
            st.put("admitted", rec != null);
            if (rec != null) {
                ScenarioCatalog.PlanRule pm = planMeta.get(rec.planId());
                ObjectNode adm = st.putObject("admission");
                adm.put("planId", rec.planId());
                adm.put("schoolId", pm == null ? -1 : pm.schoolId());
                adm.put("schoolName", pm == null ? "" : schoolNames.getOrDefault(pm.schoolId(), ""));
                adm.put("category", pm == null ? "" : pm.category());
                adm.put("batch", rec.batch());
                adm.put("gradLevel", rec.gradLevel());
                adm.put("choiceOrder", rec.choiceOrder());
                adm.put("admitSeq", rec.admitSeq());
                if (rec.juniorId() != null) {
                    adm.put("juniorId", rec.juniorId());
                } else {
                    adm.putNull("juniorId");
                }
            } else {
                st.putNull("admission");
            }
            // 未录取原因：取最后一次跳过日志的 reason；无日志（低于 L）按 R-B06 / FAQ-04 写明
            if (rec == null) {
                String reason = null;
                for (InMemoryStateWriter.LogRow l : writer.logs()) {
                    if (l.studentId() == sid && l.isSkip()) {
                        reason = l.reason();
                    }
                }
                if (reason == null) {
                    st.put("unadmittedReason", "低于最低控制线 L（R-B06，不参与投档）");
                } else {
                    st.put("unadmittedReason", reason);
                }
            } else {
                st.putNull("unadmittedReason");
            }

            ArrayNode trace = st.putArray("trace");
            for (InMemoryStateWriter.LogRow l : writer.logs()) {
                if (l.studentId() != sid) continue;
                ScenarioCatalog.PlanRule pm = planMeta.get(l.planId());
                ObjectNode t = trace.addObject();
                t.put("seq", l.seq());
                t.put("batch", l.batch() == null ? 0 : l.batch());
                t.put("gradLevel", l.gradLevel());
                t.put("choiceOrder", l.choiceRound());
                t.put("planId", l.planId());
                t.put("schoolId", pm == null ? -1 : pm.schoolId());
                t.put("schoolName", pm == null ? "" : schoolNames.getOrDefault(pm.schoolId(), ""));
                t.put("action", l.isAdmit() ? "录取" : "跳过");
                if (l.reason() == null) {
                    t.putNull("reason");
                } else {
                    t.put("reason", l.reason());
                }
                if (l.balanceAfter() == null) {
                    t.putNull("balanceAfter");
                } else {
                    t.put("balanceAfter", l.balanceAfter());
                }
            }
        }

        // 计划余额行
        ArrayNode plansArr = root.putArray("plans");
        for (InMemoryStateWriter.BalanceRow b : writer.balances()) {
            ScenarioCatalog.PlanRule pm = planMeta.get(b.planId());
            ObjectNode p = plansArr.addObject();
            p.put("planId", b.planId());
            if (b.juniorId() == null) {
                p.putNull("juniorId");
            } else {
                p.put("juniorId", b.juniorId());
            }
            p.put("batch", pm == null ? 0 : pm.batch());
            p.put("category", pm == null ? "" : pm.category());
            p.put("schoolId", pm == null ? -1 : pm.schoolId());
            p.put("schoolName", pm == null ? "" : schoolNames.getOrDefault(pm.schoolId(), ""));
            p.put("initialQuota", b.initialQuota());
            p.put("transferredIn", b.transferredIn());
            p.put("transferredOut", b.transferredOut());
            p.put("admittedCount", b.admittedCount());
            p.put("remaining", b.remaining());
            ArrayNode admittedIds = p.putArray("admittedStudentIds");
            for (InMemoryStateWriter.AdmitRecord a : writer.admits()) {
                if (a.planId() == b.planId() && Objects.equals(a.juniorId(), b.juniorId())) {
                    admittedIds.add(origId.get(a.studentId()));
                }
            }
        }

        // 结转流水
        ArrayNode transfersArr = root.putArray("transfers");
        for (InMemoryStateWriter.TransferRecord tr : writer.transfers()) {
            ObjectNode t = transfersArr.addObject();
            t.put("fromPlanId", tr.fromPlanId());
            t.put("toPlanId", tr.toPlanId());
            t.put("amount", tr.amount());
            ArrayNode ds = t.putArray("details");
            tr.details().forEach(d -> {
                ObjectNode dn = ds.addObject();
                if (d.getPlanId() != null) {
                    dn.put("planId", d.getPlanId());
                }
                dn.put("juniorId", d.getJuniorId());
                dn.put("amount", d.getAmount());
            });
        }
        return root;
    }

    // ------------------------------------------------------------------
    // compare：按契约 §7.3 的响应结构（code/message/data），由两次 run 实际输出求 diff
    // ------------------------------------------------------------------

    private static ObjectNode buildCompare(Experiment exp, ObjectNode runBefore, ObjectNode runAfter) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("code", 0);
        root.put("message", "ok");
        ObjectNode data = root.putObject("data");
        data.set("runA", runMeta(runBefore));
        data.set("runB", runMeta(runAfter));

        ArrayNode diff = data.putArray("diffStudents");
        Map<String, JsonNode> afterBySid = new LinkedHashMap<>();
        for (JsonNode s : runAfter.path("students")) {
            afterBySid.put(s.path("studentId").asText(), s);
        }
        int unchanged = 0;
        List<String> order = new ArrayList<>();
        for (JsonNode a : runBefore.path("students")) {
            String sid = a.path("studentId").asText();
            order.add(sid);
            JsonNode b = afterBySid.get(sid);
            String outA = outcomeText(a);
            String outB = outcomeText(b);
            boolean same = outA.equals(outB) && sameAdmission(a.path("admission"), b.path("admission"));
            if (same) {
                unchanged++;
                continue;
            }
            ObjectNode d = diff.addObject();
            d.put("studentId", sid);
            d.put("name", a.path("name").asText());
            d.put("runA结果", outA);
            d.put("runB结果", outB);
            d.put("变化说明", exp.changeNotes().getOrDefault(sid,
                    "录取去向变化：" + outA + " → " + outB));
        }
        data.put("unchangedCount", unchanged);

        // 计划层面差异：人数/余额或录取归属有变化才列出
        ArrayNode planDiff = data.putArray("planDiff");
        Map<String, JsonNode> afterPlans = new LinkedHashMap<>();
        for (JsonNode p : runAfter.path("plans")) {
            afterPlans.put(p.path("planId").asLong() + "|" + p.path("juniorId").asText(""), p);
        }
        for (JsonNode pa : runBefore.path("plans")) {
            String key = pa.path("planId").asLong() + "|" + pa.path("juniorId").asText("");
            JsonNode pb = afterPlans.get(key);
            if (pb == null || samePlan(pa, pb)) continue;
            ObjectNode d = planDiff.addObject();
            d.put("planId", pa.path("planId").asLong());
            if (pa.path("juniorId").isNull()) {
                d.putNull("juniorId");
            } else {
                d.put("juniorId", pa.path("juniorId").asText());
            }
            d.set("runA", planSide(pa));
            d.set("runB", planSide(pb));
        }
        return root;
    }

    private static ObjectNode runMeta(ObjectNode run) {
        ObjectNode m = MAPPER.createObjectNode();
        m.put("runId", run.path("runId").asLong());
        m.put("runNo", run.path("runNo").asText());
        m.put("label", run.path("label").asText());
        m.put("datasetId", run.path("dataset").asText());
        m.set("params", run.path("params").deepCopy());
        m.put("dataVersion", run.path("dataFile").asText() + " @ main-7173338");
        return m;
    }

    /** 可读的录取去向文本：如「三批·101 广州市第一中学·第1志愿录取」/「未录取」 */
    private static String outcomeText(JsonNode student) {
        if (!student.path("admitted").asBoolean()) {
            return "未录取";
        }
        JsonNode adm = student.path("admission");
        String batch = switch (adm.path("batch").asInt()) {
            case 1 -> "一批";
            case 2 -> "二批";
            case 3 -> "三批";
            case 4 -> "四批";
            default -> "批次" + adm.path("batch").asInt();
        };
        return batch + "·" + adm.path("schoolId").asLong() + " " + adm.path("schoolName").asText()
                + "·第" + adm.path("choiceOrder").asInt() + "志愿录取"
                + "（计划 " + adm.path("planId").asLong() + (adm.path("juniorId").isNull()
                ? "" : "，名额行 " + adm.path("juniorId").asText()) + "）";
    }

    private static boolean sameAdmission(JsonNode a, JsonNode b) {
        if (a.isNull() || b.isNull()) return a.isNull() && b.isNull();
        return a.path("planId").asLong() == b.path("planId").asLong()
                && a.path("batch").asInt() == b.path("batch").asInt()
                && a.path("choiceOrder").asInt() == b.path("choiceOrder").asInt()
                && a.path("schoolId").asLong() == b.path("schoolId").asLong();
    }

    private static boolean samePlan(JsonNode a, JsonNode b) {
        return a.path("admittedCount").asInt() == b.path("admittedCount").asInt()
                && a.path("remaining").asInt() == b.path("remaining").asInt()
                && a.path("transferredIn").asInt() == b.path("transferredIn").asInt()
                && a.path("transferredOut").asInt() == b.path("transferredOut").asInt()
                && a.path("admittedStudentIds").equals(b.path("admittedStudentIds"));
    }

    private static ObjectNode planSide(JsonNode p) {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("admittedCount", p.path("admittedCount").asInt());
        n.put("remaining", p.path("remaining").asInt());
        n.set("admittedStudentIds", p.path("admittedStudentIds").deepCopy());
        return n;
    }

    // ------------------------------------------------------------------
    // 断言/工具
    // ------------------------------------------------------------------

    private static void assertRunAdmission(ObjectNode run, String sid, boolean admitted,
                                           Integer batch, Long planId, Integer choiceOrder) {
        JsonNode st = studentNode(run, sid);
        assertEquals(admitted, st.path("admitted").asBoolean(), sid + " 录取状态");
        if (admitted) {
            JsonNode adm = st.path("admission");
            assertEquals(batch.intValue(), adm.path("batch").asInt(), sid + " 批次");
            assertEquals(planId.longValue(), adm.path("planId").asLong(), sid + " 计划");
            assertEquals(choiceOrder.intValue(), adm.path("choiceOrder").asInt(), sid + " 志愿序号");
        } else {
            assertTrue(st.path("admission").isNull(), sid + " 未录取时 admission 应为 null");
        }
    }

    private static JsonNode studentNode(ObjectNode run, String sid) {
        for (JsonNode s : run.path("students")) {
            if (sid.equals(s.path("studentId").asText())) return s;
        }
        throw new AssertionError("run " + run.path("runId").asText() + " 中没有考生 " + sid);
    }

    /** R-J03 复核：重跑结果与原 runA 的录取记录（考生/计划/批/志愿/序号）逐条一致 */
    private static void IPList(EPretestLoader.Scene base, ObjectNode runBefore, TestRun again, String label) {
        List<String> want = new ArrayList<>();
        for (JsonNode s : runBefore.path("students")) {
            if (s.path("admitted").asBoolean()) {
                JsonNode a = s.path("admission");
                want.add(s.path("studentId").asText() + "|" + a.path("planId").asLong()
                        + "|" + a.path("batch").asInt() + "|" + a.path("choiceOrder").asInt());
            }
        }
        List<String> got = new ArrayList<>();
        for (InMemoryStateWriter.AdmitRecord r : again.writer().admits()) {
            got.add("S" + String.format("%02d", r.studentId()) + "|" + r.planId()
                    + "|" + r.batch() + "|" + r.choiceOrder());
        }
        want.sort(String::compareTo);
        got.sort(String::compareTo);
        assertEquals(want, got, label + " 录取集合不一致（R-J03）");
        assertEquals(runBefore.path("students").size(), base.catalog().students().size());
        assertFalse(again.writer().logs().isEmpty(), label + " 应有投档日志");
    }

    private static Path repoRoot() {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path candidate = cwd.resolve("..").normalize();
        if (Files.isDirectory(candidate.resolve("docs/dataset"))) {
            return candidate;
        }
        throw new IllegalStateException("请在 backend/ 目录下运行本测试；当前目录=" + cwd);
    }

    private static void writeJson(Path file, ObjectNode node) throws Exception {
        Files.createDirectories(file.getParent());
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), node);
    }
}
