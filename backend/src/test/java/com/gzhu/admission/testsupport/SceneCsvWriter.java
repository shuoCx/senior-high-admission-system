package com.gzhu.admission.testsupport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把一次引擎运行的结果（{@link InMemoryStateWriter} 的状态）导出成与 E 的预期同格式的 CSV。
 *
 * <p>列与 {@code docs/expected-results/scene-*.csv} 逐列一致：
 * {@code 场景,记录类型,考生号,姓名,初中,总分,同分序号,批次,梯度,志愿轮次,目标高中,计划编号,名额行初中,动作,当时余额,原因}。
 * 行类型也一致：{@code 投档}（逐轮日志）、{@code 计划结算}（余额行）、{@code 结转}（流水）、{@code 汇总}。</p>
 *
 * <p>用途：流水线把「引擎实际输出」落盘成 CSV，和 E 的预期 CSV 做两个输入源的机械比对；
 * 而不是让引擎直接打印一段「看起来对」的摘要。导出逻辑只读状态，不修改任何东西。</p>
 */
final class SceneCsvWriter {

    static final String HEADER = "场景,记录类型,考生号,姓名,初中,总分,同分序号,批次,梯度,志愿轮次,"
            + "目标高中,计划编号,名额行初中,动作,当时余额,原因";

    private SceneCsvWriter() {
    }

    /** 写出实际结果 CSV（UTF-8 带 BOM，与 E 的预期文件一致，Excel 打开不乱码） */
    static void write(EPretestLoader.Scene scene, InMemoryStateWriter writer, Path outFile) throws IOException {
        if (outFile.getParent() != null) {
            Files.createDirectories(outFile.getParent());
        }
        List<String[]> rows = toRows(scene, writer);
        StringBuilder sb = new StringBuilder("\uFEFF").append(HEADER).append("\r\n");
        for (String[] row : rows) {
            sb.append(String.join(",", escapeAll(row))).append("\r\n");
        }
        Files.writeString(outFile, sb.toString(), StandardCharsets.UTF_8);
    }

    /** 转成行（每行 16 列），便于测试直接断言 */
    static List<String[]> toRows(EPretestLoader.Scene scene, InMemoryStateWriter writer) {
        List<String[]> rows = new ArrayList<>();
        String sceneId = scene.id();

        // 1) 投档行：按 E 的口径排序（批次 → 梯度 → 志愿轮次 → 计划编号 → 日志序号）
        List<InMemoryStateWriter.LogRow> logs = new ArrayList<>(writer.logs());
        logs.sort(Comparator
                .comparingInt((InMemoryStateWriter.LogRow l) -> l.batch() == null ? 0 : l.batch())
                .thenComparingInt(InMemoryStateWriter.LogRow::gradLevel)
                .thenComparingInt(InMemoryStateWriter.LogRow::choiceRound)
                .thenComparingLong(InMemoryStateWriter.LogRow::planId)
                .thenComparingLong(InMemoryStateWriter.LogRow::seq));
        for (InMemoryStateWriter.LogRow log : logs) {
            ScenarioCatalog.StudentRule student = scene.catalog().student(log.studentId());
            // 日志行不携带 juniorId：二批按考生所属初中定位名额行，其余批次为空
            String logJuniorId = log.batch() != null && log.batch() == 2 ? student.juniorId() : null;
            ScenarioCatalog.PlanRule plan = findPlan(scene.catalog(), log.planId(), logJuniorId);
            rows.add(new String[]{
                    sceneId, "投档", studentId(student.studentId()), student.name(), student.juniorId(),
                    String.valueOf(student.score()), String.valueOf(student.tieRank()),
                    String.valueOf(log.batch() == null ? 0 : log.batch()),
                    log.gradLevel() == 0 ? "" : String.valueOf(log.gradLevel()),
                    String.valueOf(log.choiceRound()),
                    String.valueOf(plan == null ? -1 : plan.schoolId()),
                    String.valueOf(log.planId()),
                    logJuniorId == null ? "" : logJuniorId,
                    log.isAdmit() ? "录取" : "跳过",
                    log.balanceAfter() == null ? "" : String.valueOf(log.balanceAfter()),
                    log.reason() == null ? "" : log.reason()
            });
        }

        // 2) 计划结算行
        List<InMemoryStateWriter.BalanceRow> balances = new ArrayList<>(writer.balances());
        balances.sort(Comparator.comparingLong(InMemoryStateWriter.BalanceRow::planId)
                .thenComparing(b -> b.juniorId() == null ? "" : b.juniorId()));
        for (InMemoryStateWriter.BalanceRow balance : balances) {
            ScenarioCatalog.PlanRule plan = findPlan(scene.catalog(), balance.planId(), balance.juniorId());
            if (plan == null) {
                continue;
            }
            rows.add(new String[]{
                    sceneId, "计划结算", "", "", "", "", "",
                    String.valueOf(plan.batch()), "", "",
                    String.valueOf(plan.schoolId()), String.valueOf(balance.planId()),
                    balance.juniorId() == null ? "" : balance.juniorId(),
                    "余额", String.valueOf(balance.remaining()),
                    "初始 " + balance.initialQuota() + " 转入 " + balance.transferredIn()
                            + " 转出 " + balance.transferredOut()
                            + " 已录 " + balance.admittedCount()
            });
        }

        // 3) 结转行（R-H02/H03/H07）
        Map<Long, Integer> cumulativeIn = new LinkedHashMap<>();
        for (InMemoryStateWriter.TransferRecord transfer : writer.transfers()) {
            ScenarioCatalog.PlanRule toPlan = findPlan(scene.catalog(), transfer.toPlanId(), null);
            if (toPlan == null) {
                continue;
            }
            InMemoryStateWriter.BalanceRow toBalance = writer.balance(transfer.toPlanId(), null);
            int cumulative = cumulativeIn.merge(transfer.toPlanId(), transfer.amount(), Integer::sum);
            // 结转发生时目标计划尚未开始本批次投档，故当时余额 = 初始名额 + 截至当时的累计转入
            int balanceAfter = (toBalance == null ? 0 : toBalance.initialQuota()) + cumulative;
            String detail = transfer.details().isEmpty()
                    ? "无（一批整体结转，不按初中拆分）"
                    : transfer.details().stream()
                    .map(d -> d.getJuniorId() + " " + d.getAmount())
                    .reduce((a, b) -> a + "、" + b).orElse("");
            rows.add(new String[]{
                    sceneId, "结转", "", "", "", "", "",
                    String.valueOf(toPlan.batch()), "", "",
                    String.valueOf(toPlan.schoolId()), String.valueOf(transfer.toPlanId()), "",
                    "结转", String.valueOf(balanceAfter),
                    "来源 " + transfer.fromPlanId() + "，金额 " + transfer.amount() + "，明细 " + detail
            });
        }

        // 4) 汇总行
        int total = scene.catalog().students().size();
        int admitted = writer.admits().size();
        rows.add(new String[]{
                sceneId, "汇总", "", "", "", "", "", "", "", "", "", "", "",
                "录取人数", String.valueOf(admitted),
                "考生 " + total + " 人 / 未录取 " + (total - admitted) + " 人 / 结转 "
                        + writer.transfers().size() + " 条"
        });
        return rows;
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    /** 二批同一 planId 下按 juniorId 区分名额行；其余批次 juniorId 为空 */
    static ScenarioCatalog.PlanRule findPlan(ScenarioCatalog catalog, long planId, String juniorId) {
        if (juniorId != null) {
            return catalog.quotaRow(planId, juniorId);
        }
        return catalog.plans().stream()
                .filter(p -> p.planId() == planId && p.juniorId() == null)
                .findFirst().orElse(null);
    }

    private static String studentId(long id) {
        return "S" + (id < 10 ? "0" : "") + id;
    }

    private static String[] escapeAll(String[] row) {
        String[] escaped = new String[row.length];
        for (int i = 0; i < row.length; i++) {
            escaped[i] = escape(row[i]);
        }
        return escaped;
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
