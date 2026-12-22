package com.gzhu.admission.testsupport;

import com.gzhu.admission.statewriter.StateWriteException;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * StateWriter 的内存测试替身（F 编写维护，契约 api-contract.md 第一部分 §1 指定）。
 *
 * <p>用途：JUnit 直测 B 的纯内存引擎，绕过 MySQL——不需要建库、不需要 Spring 容器，
 * 单场景毫秒级跑完，是「12 场景自动对照」的基础设施。</p>
 *
 * <p>语义对齐关系（与 C 的 {@code StateWriterImpl} 一一对照，差异仅在存储介质）：
 * <ul>
 *   <li>S1 admit 三写合一：余额扣减 + 录取记录 + 日志同时生效；
 *       余额不足、重复录取、名额行不存在 → 抛 {@link StateWriteException}。</li>
 *   <li>S2 skip 只写日志：不改余额、不产生录取记录。</li>
 *   <li>S3 transfer / transferBatch 幂等：同一 (runId, fromPlanId) 只生效一次，
 *       重复调用安全忽略（不加额、不中止，R-H08）。</li>
 *   <li>S4 skip 日志缓冲：内存实现里日志随调用即时可见，但保留 finish 语义
 *       （finish 之后日志完整可查，便于断言）。</li>
 *   <li>S5 失败语义：只抛 StateWriteException，不降级不重试。</li>
 *   <li>S6 finish 只读封版：finish 做 R-L05 汇总复核，之后任何写入被拒绝。</li>
 * </ul></p>
 *
 * <p>余额模型与数据库保持一致：remaining = initialQuota + transferredIn − transferredOut − admittedCount。
 * 一批自招计划、二批名额行（高中×初中）、三批统招计划各自一行；
 * 结转时<b>去向</b>计划 transferredIn/remaining 累加，<b>来源</b>计划 transferredOut 累加、
 * remaining 归零（二批按各初中明细逐行处理），与落库侧 StateWriterImpl.doTransfer 对齐。</p>
 *
 * <p>用法：
 * <pre>{@code
 * ScenarioCatalog catalog = ScenarioCatalog.builder(492)...build();
 * InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);   // 运行开始前已 initBalances
 * engine.run(1L, catalog, writer);
 * SystemInvariants invariants = new SystemInvariants(catalog, writer);
 * invariants.assertAll();
 * }</pre></p>
 */
public final class InMemoryStateWriter implements StateWriter {

    /** 余额行快照（对应 run_plan_balance 一行） */
    public record BalanceRow(long planId, String juniorId, int initialQuota,
                             int transferredIn, int transferredOut, int admittedCount, int remaining) {
        /** 有效名额 = 初始 + 转入（R-H06） */
        public int effectiveQuota() {
            return initialQuota + transferredIn;
        }
    }

    /** 录取记录（对应 admission_result 一行） */
    public record AdmitRecord(long runId, long studentId, long planId, String juniorId /* 二批初中，其余 null */,
                              int batch, int choiceOrder, long admitSeq, int gradLevel, int choiceRound) {
    }

    /** 投档日志（对应 admission_log 一行；action：1=录取 2=跳过） */
    public record LogRow(long seq, long runId, long studentId, long planId, Integer batch,
                         int gradLevel, int choiceRound, int action, String reason, Integer balanceAfter) {
        public boolean isAdmit() {
            return action == 1;
        }

        public boolean isSkip() {
            return action == 2;
        }
    }

    /** 结转流水（对应 transfer_log 一行；details 为二批按初中明细） */
    public record TransferRecord(long runId, long fromPlanId, long toPlanId, int amount,
                                 List<TransferBatchDetail> details) {
        public TransferRecord {
            details = details == null ? List.of() : List.copyOf(details);
        }
    }

    private enum Phase { NEW, READY, FINISHED }

    private final Map<String, BalanceRow> balances = new LinkedHashMap<>();
    private final List<AdmitRecord> admits = new ArrayList<>();
    private final List<LogRow> logs = new ArrayList<>();
    private final List<TransferRecord> transfers = new ArrayList<>();
    /** 已结转过 (runId, fromPlanId)，用于 S3 幂等（模拟 UNIQUE(run_id, from_plan_id)） */
    private final Set<String> transferredKeys = new LinkedHashSet<>();

    private Phase phase = Phase.NEW;
    private long logSeq;
    private RunSummary summary;

    private InMemoryStateWriter() {
    }

    /**
     * 预置模式：按场景目录自动 initBalances（引擎直接可跑，最常用）。
     *
     * <p>只预置 initialQuota &gt; 0 的计划行；二批名额行按 (planId, juniorId) 各自独立一行。</p>
     */
    public static InMemoryStateWriter seeded(ScenarioCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog 不能为空");
        InMemoryStateWriter writer = new InMemoryStateWriter();
        writer.initFromCatalog(catalog);
        return writer;
    }

    /** 手动模式：不预置余额，由测试自己调 initBalances（用于测契约边界） */
    public static InMemoryStateWriter empty() {
        return new InMemoryStateWriter();
    }

    private void initFromCatalog(ScenarioCatalog catalog) {
        List<PlanBalanceInit> inits = new ArrayList<>();
        for (ScenarioCatalog.PlanRule plan : catalog.balanceSeededPlans()) {
            PlanBalanceInit init = new PlanBalanceInit();
            init.setPlanId(plan.planId());
            init.setJuniorId(plan.juniorId());
            init.setInitialQuota(plan.initialQuota());
            inits.add(init);
        }
        initBalances(1L, inits);
    }

    // ------------------------------------------------------------------
    // S1 / initBalances
    // ------------------------------------------------------------------

    @Override
    public void initBalances(Long runId, List<PlanBalanceInit> inits) {
        requireRunning("initBalances");
        if (phase == Phase.READY) {
            throw new StateWriteException("initBalances 重复调用：余额已初始化并封版（R-J01 快照）");
        }
        if (inits == null || inits.isEmpty()) {
            throw new StateWriteException("initBalances 失败：余额初始化列表为空 runId=" + runId);
        }
        for (PlanBalanceInit init : inits) {
            if (init == null || init.getPlanId() == null) {
                throw new StateWriteException("initBalances 失败：计划编号为空");
            }
            if (init.getInitialQuota() == null || init.getInitialQuota() < 0) {
                throw new StateWriteException("initBalances 失败：初始名额非法 planId=" + init.getPlanId());
            }
            BalanceRow row = new BalanceRow(init.getPlanId(), init.getJuniorId(),
                    init.getInitialQuota(), 0, 0, 0, init.getInitialQuota());
            if (balances.putIfAbsent(key(init.getPlanId(), init.getJuniorId()), row) != null) {
                throw new StateWriteException("initBalances 失败：余额行重复 planId=" + init.getPlanId()
                        + ", juniorId=" + init.getJuniorId());
            }
        }
        phase = Phase.READY;
    }

    // ------------------------------------------------------------------
    // S1 admit 三写合一
    // ------------------------------------------------------------------

    @Override
    public void admit(AdmitCmd cmd) {
        requireRunning("admit");
        requireReady("admit");
        Objects.requireNonNull(cmd, "AdmitCmd 不能为空");
        if (cmd.getStudentId() == null || cmd.getPlanId() == null || cmd.getBatch() == null
                || cmd.getChoiceOrder() == null || cmd.getAdmitSeq() == null) {
            throw new StateWriteException("admit 失败：命令缺少必需字段（studentId/planId/batch/choiceOrder/admitSeq）");
        }
        String junior = cmd.getJuniorId();
        String balanceKey = key(cmd.getPlanId(), junior);
        BalanceRow row = balances.get(balanceKey);
        if (row == null) {
            throw new StateWriteException("admit 失败：余额行不存在 planId=" + cmd.getPlanId()
                    + ", juniorId=" + junior);
        }
        if (row.remaining() <= 0) {
            throw new StateWriteException("admit 失败：余额不足 planId=" + cmd.getPlanId()
                    + ", juniorId=" + junior + "（R-L02 防超额）");
        }
        // R-L01：每名考生每次模拟最多录取一次（DB 由 UNIQUE(run_id, student_id) 兜底）
        for (AdmitRecord existed : admits) {
            if (existed.studentId() == cmd.getStudentId()) {
                throw new StateWriteException("admit 失败：考生重复录取 studentId="
                        + cmd.getStudentId() + "（R-L01 一票否决红线）");
            }
        }
        // 三写合一：余额、录取记录、日志一起生效
        balances.put(balanceKey, new BalanceRow(row.planId(), row.juniorId(), row.initialQuota(),
                row.transferredIn(), row.transferredOut(), row.admittedCount() + 1, row.remaining() - 1));
        admits.add(new AdmitRecord(cmd.getRunId(), cmd.getStudentId(), cmd.getPlanId(),
                junior, cmd.getBatch(), cmd.getChoiceOrder(),
                cmd.getAdmitSeq(), nvl(cmd.getGradLevel()), nvl(cmd.getChoiceRound())));
        logs.add(new LogRow(++logSeq, cmd.getRunId(), cmd.getStudentId(), cmd.getPlanId(),
                cmd.getBatch(), nvl(cmd.getGradLevel()), nvl(cmd.getChoiceRound()),
                1, null, cmd.getBalanceAfter()));
    }

    // ------------------------------------------------------------------
    // S2 skip 只写日志
    // ------------------------------------------------------------------

    @Override
    public void skip(SkipCmd cmd) {
        requireRunning("skip");
        requireReady("skip");
        Objects.requireNonNull(cmd, "SkipCmd 不能为空");
        if (cmd.getStudentId() == null || cmd.getPlanId() == null) {
            throw new StateWriteException("skip 失败：命令缺少 studentId/planId");
        }
        logs.add(new LogRow(++logSeq, cmd.getRunId(), cmd.getStudentId(), cmd.getPlanId(),
                cmd.getBatch(), nvl(cmd.getGradLevel()), nvl(cmd.getChoiceRound()),
                2, cmd.getReason(), cmd.getBalanceAfter()));
    }

    // ------------------------------------------------------------------
    // S3 transfer / transferBatch 幂等
    // ------------------------------------------------------------------

    @Override
    public void transfer(TransferCmd cmd) {
        requireRunning("transfer");
        requireReady("transfer");
        Objects.requireNonNull(cmd, "TransferCmd 不能为空");
        doTransfer(cmd.getRunId(), cmd.getFromPlanId(), cmd.getToPlanId(), cmd.getAmount(), List.of());
    }

    @Override
    public void transferBatch(TransferBatchCmd cmd) {
        requireRunning("transferBatch");
        requireReady("transferBatch");
        Objects.requireNonNull(cmd, "TransferBatchCmd 不能为空");
        doTransfer(cmd.getRunId(), cmd.getFromPlanId(), cmd.getToPlanId(), cmd.getAmount(), cmd.getDetails());
    }

    private void doTransfer(long runId, long fromPlanId, long toPlanId, Integer amount,
                            List<TransferBatchDetail> details) {
        if (amount == null || amount < 0) {
            throw new StateWriteException("结转失败：结转名额非法 fromPlanId=" + fromPlanId + ", amount=" + amount);
        }
        // S3 / R-H08：同一 (runId, fromPlanId) 只成功一次，重复调用安全忽略
        if (!transferredKeys.add(runId + ":" + fromPlanId)) {
            return;
        }
        String toKey = key(toPlanId, null);
        BalanceRow toRow = balances.get(toKey);
        if (toRow == null) {
            throw new StateWriteException("结转失败：去向计划余额行不存在 toPlanId=" + toPlanId);
        }
        balances.put(toKey, new BalanceRow(toRow.planId(), toRow.juniorId(), toRow.initialQuota(),
                toRow.transferredIn() + amount, toRow.transferredOut(), toRow.admittedCount(),
                toRow.remaining() + amount));

        // R-L04：来源侧转出——名额已移交去向计划，来源余额归零并记 transferred_out，
        // 使「初始＋转入−转出＝已录取＋剩余」在结转后依然成立。
        // 二批（details 非空）来源是父计划但余额行按初中拆分，逐明细定位；
        // 一批（details 为空）来源是普通计划行，junior_id 为 null。
        if (details != null && !details.isEmpty()) {
            for (TransferBatchDetail d : details) {
                long rowPlanId = d.getPlanId() != null ? d.getPlanId() : fromPlanId;
                String fromKey = key(rowPlanId, d.getJuniorId());
                BalanceRow fromRow = balances.get(fromKey);
                if (fromRow == null) {
                    throw new StateWriteException("结转失败：二批来源余额行不存在 rowPlanId=" + rowPlanId
                            + ", fromPlanId=" + fromPlanId + ", juniorId=" + d.getJuniorId());
                }
                balances.put(fromKey, new BalanceRow(fromRow.planId(), fromRow.juniorId(),
                        fromRow.initialQuota(), fromRow.transferredIn(),
                        fromRow.transferredOut() + d.getAmount(), fromRow.admittedCount(),
                        fromRow.remaining() - d.getAmount()));
            }
        } else {
            String fromKey = key(fromPlanId, null);
            BalanceRow fromRow = balances.get(fromKey);
            if (fromRow == null) {
                throw new StateWriteException("结转失败：来源余额行不存在 fromPlanId=" + fromPlanId);
            }
            balances.put(fromKey, new BalanceRow(fromRow.planId(), fromRow.juniorId(),
                    fromRow.initialQuota(), fromRow.transferredIn(),
                    fromRow.transferredOut() + amount, fromRow.admittedCount(),
                    fromRow.remaining() - amount));
        }
        transfers.add(new TransferRecord(runId, fromPlanId, toPlanId, amount, details));
    }

    // ------------------------------------------------------------------
    // S6 finish 汇总复核 + 只读封版
    // ------------------------------------------------------------------

    @Override
    public void finish(Long runId, RunSummary runSummary) {
        requireRunning("finish");
        requireReady("finish");
        if (runSummary != null && runSummary.getAdmittedCount() != null
                && runSummary.getAdmittedCount() != admits.size()) {
            throw new StateWriteException("R-L05 汇总不一致：录取记录数=" + admits.size()
                    + ", 引擎汇总=" + runSummary.getAdmittedCount());
        }
        this.summary = runSummary;
        this.phase = Phase.FINISHED;
    }

    /**
     * 清空运行时内存态（演示库重置的等价语义）：余额、录取、日志、结转流水全部复位。
     */
    @Override
    public void resetRuntimeState() {
        balances.clear();
        admits.clear();
        logs.clear();
        transfers.clear();
        transferredKeys.clear();
        this.phase = Phase.NEW;
        this.logSeq = 0L;
        this.summary = null;
    }

    // ------------------------------------------------------------------
    // 只读访问器（供 SystemInvariants 与测试断言使用）
    // ------------------------------------------------------------------

    public boolean isFinished() {
        return phase == Phase.FINISHED;
    }

    public RunSummary summary() {
        return summary;
    }

    public Collection<BalanceRow> balances() {
        return List.copyOf(balances.values());
    }

    public BalanceRow balance(long planId, String juniorId) {
        return balances.get(key(planId, juniorId));
    }

    /** 录取记录（按发生顺序） */
    public List<AdmitRecord> admits() {
        return List.copyOf(admits);
    }

    /** 投档日志（按发生顺序，seq 从 1 递增） */
    public List<LogRow> logs() {
        return List.copyOf(logs);
    }

    public List<TransferRecord> transfers() {
        return List.copyOf(transfers);
    }

    /** 某考生是否被录取（R-L01 断言辅助） */
    public boolean isAdmitted(long studentId) {
        return admits.stream().anyMatch(a -> a.studentId() == studentId);
    }

    /** 某考生被录取的记录；未录取返回 null */
    public AdmitRecord admissionOf(long studentId) {
        return admits.stream().filter(a -> a.studentId() == studentId).findFirst().orElse(null);
    }

    /** 某考生对某计划的跳过日志（落选解释证据，R-K） */
    public List<LogRow> skipsOf(long studentId, long planId) {
        return logs.stream().filter(l -> l.isSkip() && l.studentId() == studentId && l.planId() == planId)
                .toList();
    }

    /** 某轮次（批次、梯度、志愿序号）的日志，按发生顺序 */
    public List<LogRow> logsOfRound(int batch, int gradLevel, int choiceRound) {
        return logs.stream()
                .filter(l -> nvl(l.batch()) == batch && l.gradLevel() == gradLevel && l.choiceRound() == choiceRound)
                .toList();
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private static String key(long planId, String juniorId) {
        return planId + "|" + (juniorId == null ? "" : juniorId);
    }

    private void requireRunning(String action) {
        if (phase == Phase.FINISHED) {
            throw new StateWriteException(action + " 失败：运行已完成，该 run 输入只读（契约 S6）");
        }
    }

    private void requireReady(String action) {
        if (phase != Phase.READY) {
            throw new StateWriteException(action + " 失败：尚未 initBalances");
        }
    }

    private static int nvl(Integer value) {
        return value == null ? 0 : value;
    }

    @Override
    public String toString() {
        return "InMemoryStateWriter{" + phase + ", 录取=" + admits.size()
                + ", 日志=" + logs.size() + ", 结转=" + transfers.size() + "}";
    }
}
