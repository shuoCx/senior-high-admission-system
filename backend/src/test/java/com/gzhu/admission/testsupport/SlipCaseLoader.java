package com.gzhu.admission.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * H（测试③）滑档案例数据集的加载器：把 {@code docs/test/slip-cases/data/*.json}
 * 转成 {@link ScenarioCatalog}，把 {@code expected/run-*.json} 转成可对答案的预期。
 *
 * <p>为什么需要它：H 的数据集是**机器可读的完整四批场景**（32 考生 / 2 初中 / 4 高中 / 8 计划，
 * 含一批自招、二批名额分配、三批与四批统招），并附带四个运行（baseline / A1 / B1 / B2）
 * 的预期录取顺序与计划余额。它正好可以当作 F 测试基建的**真实数据端到端校验**：
 * 用同一套 {@link SystemInvariants} 检查 H 的预期数据是否自洽，再用 {@link FakeEngine}
 * 复算并逐条比对答案。</p>
 *
 * <p>数据口径与项目一致：字段名沿用 H 的 JSON（snake_case），
 * 映射关系见 {@code docs/test/slip-cases/README.md} 与 {@code docs/database/database-design.md}。
 * 二批在源数据里是「计划（plan）+ 按初中切分的名额（quota_allocations）」两段，
 * 加载时合并成 {@link ScenarioCatalog} 的「二批逻辑计划 + 名额行」。</p>
 */
final class SlipCaseLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SlipCaseLoader() {
    }

    /** 一次运行的参数（与 rrule 无关，取自数据集 meta.params） */
    record Params(int g1, int delta, int l) {
    }

    /** 加载后的场景：目录 + 参数 */
    record Scenario(ScenarioCatalog catalog, Params params) {
    }

    /** 预期运行结果：录取顺序（按 admitSeq）+ 计划余额 */
    record Expected(List<ExpectedAdmit> admissions, Map<String, ExpectedBalance> balances,
                    Map<Long, PlanStat> planStats) {
    }

    /** 预期录取记录；key = (studentId, batch, planId, choiceOrder) */
    record ExpectedAdmit(long studentId, int batch, long planId, int choiceOrder, long admitSeq) {
        String key() {
            return studentId + "|" + batch + "|" + planId + "|" + choiceOrder;
        }
    }

    /** 预期余额行；key = planId + "|" + (juniorId == null ? "" : juniorId) */
    record ExpectedBalance(long planId, String juniorId, int initialQuota, int transferredIn, int remaining) {
    }

    /** 预期计划统计（R-K06 五字段口径） */
    record PlanStat(int admittedCount, Integer minScore, Long lastStudentId, Integer lastScore,
                    Integer lastChoiceOrder) {
    }

    // ------------------------------------------------------------------
    // 加载
    // ------------------------------------------------------------------

    static Scenario loadScenario(Path dataFile) throws IOException {
        JsonNode root = MAPPER.readTree(Files.readString(dataFile));
        JsonNode p = root.path("meta").path("params");
        Params params = new Params(p.path("g1").asInt(), p.path("delta").asInt(), p.path("l").asInt());

        ScenarioCatalog.Builder builder = ScenarioCatalog.builder(params.l());
        for (JsonNode s : root.path("students")) {
            builder.student(s.path("student_id").asLong(), s.path("name").asText(),
                    s.path("junior_id").asText(), s.path("total_score").asInt(), s.path("tie_rank").asInt());
        }
        for (JsonNode plan : root.path("plans")) {
            int batch = plan.path("batch").asInt();
            long planId = plan.path("plan_id").asLong();
            long schoolId = parseSchoolId(plan.path("high_school_id").asText());
            int quota = plan.path("initial_quota").asInt();
            Integer controlLine = plan.path("control_line").isNull() ? null : plan.path("control_line").asInt();
            if (batch == 2) {
                // 二批计划本身不接收录取；余额按下面的 quota_allocations 切成名额行
                builder.batch2Parent(planId, schoolId);
            } else {
                builder.plan(planId, batch, categoryName(batch), controlLine, schoolId, quota);
            }
        }
        for (JsonNode q : root.path("quota_allocations")) {
            long parentPlanId = q.path("plan_id").asLong();
            // 与源数据口径保持一致：名额行沿用二批计划编号，初中维度由 juniorId 区分（余额 key = planId|juniorId）
            builder.quotaRow(parentPlanId, schoolOf(root, parentPlanId), q.path("junior_id").asText(),
                    q.path("allocated_quota").asInt(), parentPlanId);
        }
        for (JsonNode qual : root.path("qualifications")) {
            if (qual.path("qualified").asInt() == 1) {
                builder.qual(qual.path("student_id").asLong(),
                        parseSchoolId(qual.path("high_school_id").asText()), qual.path("exam_rank").asInt());
            }
        }
        for (JsonNode app : root.path("applications")) {
            builder.choice(app.path("student_id").asLong(), app.path("batch").asInt(),
                    app.path("choice_order").asInt(), parseSchoolId(app.path("target_school_id").asText()));
        }
        return new Scenario(builder.build(), params);
    }

    static Expected loadExpected(Path expectedFile) throws IOException {
        JsonNode root = MAPPER.readTree(Files.readString(expectedFile));
        List<ExpectedAdmit> admissions = new ArrayList<>();
        for (JsonNode a : root.path("admissionOrder")) {
            admissions.add(new ExpectedAdmit(a.path("studentId").asLong(), a.path("batch").asInt(),
                    a.path("planId").asLong(), a.path("choiceOrder").asInt(), a.path("admitSeq").asLong()));
        }
        Map<String, ExpectedBalance> balances = new LinkedHashMap<>();
        for (JsonNode b : root.path("balances")) {
            long planId = b.path("plan_id").asLong();
            String juniorId = b.path("junior_id").isNull() ? null : b.path("junior_id").asText();
            balances.put(balanceKey(planId, juniorId),
                    new ExpectedBalance(planId, juniorId, b.path("initial_quota").asInt(),
                            b.path("transferred_in").asInt(), b.path("remaining").asInt()));
        }
        Map<Long, PlanStat> planStats = new LinkedHashMap<>();
        JsonNode stats = root.path("planStats").path(0);
        stats.fields().forEachRemaining(e -> {
            JsonNode v = e.getValue();
            planStats.put(Long.parseLong(e.getKey()), new PlanStat(
                    v.path("admittedCount").asInt(),
                    v.path("minScore").isNull() ? null : v.path("minScore").asInt(),
                    null,
                    v.path("lastScore").isNull() ? null : v.path("lastScore").asInt(),
                    v.path("lastChoiceOrder").isNull() ? null : v.path("lastChoiceOrder").asInt()));
        });
        return new Expected(admissions, balances, planStats);
    }

    // ------------------------------------------------------------------
    // 与内存替身实际状态对齐
    // ------------------------------------------------------------------

    /** 把实际录取记录转成与 {@link ExpectedAdmit} 同构的 key 集合 */
    static List<String> actualAdmissionKeys(InMemoryStateWriter writer) {
        List<String> keys = new ArrayList<>();
        for (InMemoryStateWriter.AdmitRecord a : writer.admits()) {
            keys.add(a.studentId() + "|" + a.batch() + "|" + a.planId() + "|" + a.choiceOrder());
        }
        return keys;
    }

    /** 实际余额 → 与 {@link ExpectedBalance} 同构的映射 */
    static Map<String, InMemoryStateWriter.BalanceRow> actualBalances(InMemoryStateWriter writer) {
        Map<String, InMemoryStateWriter.BalanceRow> map = new LinkedHashMap<>();
        for (InMemoryStateWriter.BalanceRow row : writer.balances()) {
            map.put(balanceKey(row.planId(), row.juniorId()), row);
        }
        return map;
    }

    static String balanceKey(long planId, String juniorId) {
        return planId + "|" + (juniorId == null ? "" : juniorId);
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /** "H101" → 101；也接受纯数字 */
    static long parseSchoolId(String raw) {
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            throw new IllegalArgumentException("无法解析高中编号：" + raw);
        }
        return Long.parseLong(digits);
    }

    private static long schoolOf(JsonNode root, long planId) {
        for (JsonNode plan : root.path("plans")) {
            if (plan.path("plan_id").asLong() == planId) {
                return parseSchoolId(plan.path("high_school_id").asText());
            }
        }
        throw new IllegalArgumentException("找不到计划：" + planId);
    }

    private static String categoryName(int batch) {
        return switch (batch) {
            case 1 -> "自招";
            case 2 -> "名额分配";
            default -> "统招";
        };
    }
}
