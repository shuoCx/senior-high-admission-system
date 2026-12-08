package com.gzhu.admission.testsupport;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次测试运行的组装：场景目录 + 内存替身 + 被测引擎。
 *
 * <p>把「预置余额 → 跑引擎 → 拿状态做断言」三步收在一处，测试方法只需
 * {@code TestRun run = TestRun.of(catalog, engine);} 然后对 {@link #writer()} 断言。</p>
 */
public final class TestRun {

    private final long runId;
    private final ScenarioCatalog catalog;
    private final InMemoryStateWriter writer;
    private final EngineUnderTest engine;

    private TestRun(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer, EngineUnderTest engine) {
        this.runId = runId;
        this.catalog = catalog;
        this.writer = writer;
        this.engine = engine;
    }

    /** 用内存替身（预置余额）跑一次，运行号从 1 开始 */
    public static TestRun of(ScenarioCatalog catalog, EngineUnderTest engine) {
        return of(1L, catalog, engine);
    }

    /** 指定运行号（对照实验的两次运行要不同 runId，R-J04） */
    public static TestRun of(long runId, ScenarioCatalog catalog, EngineUnderTest engine) {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        engine.run(runId, catalog, writer);
        return new TestRun(runId, catalog, writer, engine);
    }

    public long runId() {
        return runId;
    }

    public ScenarioCatalog catalog() {
        return catalog;
    }

    public InMemoryStateWriter writer() {
        return writer;
    }

    public EngineUnderTest engine() {
        return engine;
    }

    /** 不变量检查组 */
    public SystemInvariants invariants() {
        return new SystemInvariants(catalog, writer);
    }

    /** 便捷判定：某考生录取去向（学校名 = schoolId；未录取返回 null） */
    public InMemoryStateWriter.AdmitRecord admissionOf(long studentId) {
        return writer.admissionOf(studentId);
    }

    public boolean isAdmitted(long studentId) {
        return writer.isAdmitted(studentId);
    }

    /**
     * 便捷判定：某计划的已录取考生数（余额行口径）。
     *
     * <p>二批名额行用 {@code juniorId} 精确定位；其余批次传 null。</p>
     */
    public int admittedCountOf(long planId, String juniorId) {
        InMemoryStateWriter.BalanceRow row = writer.balance(planId, juniorId);
        if (row == null) {
            throw new IllegalArgumentException("没有该余额行：planId=" + planId + ", juniorId=" + juniorId);
        }
        return row.admittedCount();
    }

    /** 便捷判定：某计划剩余名额 */
    public int remainingOf(long planId, String juniorId) {
        InMemoryStateWriter.BalanceRow row = writer.balance(planId, juniorId);
        if (row == null) {
            throw new IllegalArgumentException("没有该余额行：planId=" + planId + ", juniorId=" + juniorId);
        }
        return row.remaining();
    }

    // ------------------------------------------------------------------
    // 轮次执行顺序断言（R-E02 梯度优先 / R-E03 同梯度志愿优先）
    // ------------------------------------------------------------------

    /** 一条投档日志的轮次坐标 */
    public record RoundKey(int batch, int gradLevel, int choiceRound) {
    }

    /** 实际执行顺序（按日志 seq 去重后的轮次序列，去重保留首次出现顺序） */
    public List<RoundKey> executedRounds() {
        Map<RoundKey, Boolean> seen = new LinkedHashMap<>();
        for (InMemoryStateWriter.LogRow log : writer.logs()) {
            seen.putIfAbsent(new RoundKey(nvl(log.batch()), log.gradLevel(), log.choiceRound()), Boolean.TRUE);
        }
        return new ArrayList<>(seen.keySet());
    }

    /**
     * R-E02 / R-E03 执行顺序校验：同一批次内，轮次必须先按梯度升序、再按志愿序号升序执行。
     *
     * <p>返回违规描述列表，空列表即通过。B 的引擎若「先按志愿扫人再按分数排」，
     * 这条检查会立刻抓到（R-E05 禁止的错误实现）。</p>
     */
    public List<String> checkRoundOrder() {
        List<String> violations = new ArrayList<>();
        Map<Integer, List<RoundKey>> byBatch = new LinkedHashMap<>();
        for (RoundKey key : executedRounds()) {
            if (key.gradLevel() == 0) {
                continue; // 第一批不走梯度（R-F04），单列
            }
            byBatch.computeIfAbsent(key.batch(), k -> new ArrayList<>()).add(key);
        }
        byBatch.forEach((batch, rounds) -> {
            List<RoundKey> sorted = new ArrayList<>(rounds);
            sorted.sort(Comparator.comparing(RoundKey::gradLevel).thenComparing(RoundKey::choiceRound));
            if (!sorted.equals(rounds)) {
                violations.add("[R-E02/R-E03] 第 " + batch + " 批轮次执行顺序错误：实际=" + rounds + "，期望按梯度升序再按志愿序号升序");
            }
        });
        return violations;
    }

    private static int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    @Override
    public String toString() {
        return "TestRun{" + writer + "}";
    }
}
