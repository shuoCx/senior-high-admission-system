package com.gzhu.admission.statewriter.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gzhu.admission.entity.AdmissionLog;
import com.gzhu.admission.entity.AdmissionResult;
import com.gzhu.admission.entity.RunPlanBalance;
import com.gzhu.admission.entity.SimulationRun;
import com.gzhu.admission.entity.TransferDetail;
import com.gzhu.admission.entity.TransferLog;
import com.gzhu.admission.mapper.AdmissionLogMapper;
import com.gzhu.admission.mapper.AdmissionResultMapper;
import com.gzhu.admission.mapper.RunPlanBalanceMapper;
import com.gzhu.admission.mapper.SimulationRunMapper;
import com.gzhu.admission.mapper.TransferDetailMapper;
import com.gzhu.admission.mapper.TransferLogMapper;
import com.gzhu.admission.statewriter.StateWriter;
import com.gzhu.admission.statewriter.StateWriteException;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * StateWriter 契约实现（C：落库与数据一致性）。
 *
 * <p>实现要点与契约条款对照：
 * <ul>
 *   <li><b>S1 三写合一</b>：{@link #admit} 标注 {@code @Transactional}，
 *       余额更新 + AdmissionResult + AdmissionLog 同事务，任一失败整体回滚。</li>
 *   <li><b>S2 skip 只写日志</b>：{@link #skip} 不碰余额与结果。</li>
 *   <li><b>S3 结转幂等</b>：transfer 先插 transfer_log，命中
 *       UNIQUE(run_id, from_plan_id) 重复键时<b>安全忽略</b>（不加额、不中止），
 *       DB 层兜底 R-H08。</li>
 *   <li><b>S4 批量缓冲</b>：skip 日志入内存缓冲，满 {@value #LOG_BATCH_SIZE} 行或
 *       finish 时批量落库（JDBC BATCH + rewriteBatchedStatements）；
 *       admit 的结果与日志不缓冲，随事务实时落库。</li>
 *   <li><b>S5 失败语义</b>：只抛 {@link StateWriteException}，引擎立即中止，宁停勿错。</li>
 *   <li><b>S6 finish 只读封版</b>：finish 做一致性复核（R-L04/R-L02/R-L05）后
 *       状态迁移「完成」，此后任何写入被 {@link #assertRunWritable} 拒绝。</li>
 * </ul></p>
 *
 * <p>实现说明：
 * <ul>
 *   <li>日志 seq 由本实现按 run 递增分配（契约命令对象未携带 seq；
 *       引擎侧每 run 从 1 开始计数，二者口径一致）。</li>
 *   <li>run 状态使用内存缓存，避免 15 万考生场景下每次 admit/skip 附加
 *       一次状态查询；引擎在异常后立即中止（S5），缓存陈旧不会造成误写。</li>
 *   <li>日志批量落库使用独立 BATCH 连接提交：若 finish 复核失败，已提交
 *       日志保留作审计证据，run 由调度层置失败。</li>
 * </ul></p>
 */
@Slf4j
@Repository
public class StateWriterImpl implements StateWriter {

    /** 契约 S4：日志批量缓冲大小（1000 行/批） */
    private static final int LOG_BATCH_SIZE = 1000;

    /** simulation_run.status：1=进行中 2=完成 3=失败 */
    private static final int STATUS_RUNNING = 1;
    private static final int STATUS_FINISHED = 2;

    /** admission_log.action：1=录取 2=跳过 */
    private static final int ACTION_ADMIT = 1;
    private static final int ACTION_SKIP = 2;

    private final SimulationRunMapper runMapper;
    private final RunPlanBalanceMapper balanceMapper;
    private final AdmissionResultMapper resultMapper;
    private final AdmissionLogMapper logMapper;
    private final TransferLogMapper transferLogMapper;
    private final TransferDetailMapper transferDetailMapper;
    private final SqlSessionFactory sqlSessionFactory;

    /** run 状态缓存（runId → status），初始化时加载，finish 时更新 */
    private final Map<Long, Integer> runStatusCache = new ConcurrentHashMap<>();

    /** run 内日志序号计数器（AdmissionLog.seq，run 隔离） */
    private final Map<Long, AtomicLong> logSeqMap = new ConcurrentHashMap<>();

    /** skip 日志缓冲（契约 S4；引擎单线程顺序调用，写访问经 synchronized 保护） */
    private final List<AdmissionLog> skipBuffer = new ArrayList<>();

    public StateWriterImpl(SimulationRunMapper runMapper,
                           RunPlanBalanceMapper balanceMapper,
                           AdmissionResultMapper resultMapper,
                           AdmissionLogMapper logMapper,
                           TransferLogMapper transferLogMapper,
                           TransferDetailMapper transferDetailMapper,
                           SqlSessionFactory sqlSessionFactory) {
        this.runMapper = runMapper;
        this.balanceMapper = balanceMapper;
        this.resultMapper = resultMapper;
        this.logMapper = logMapper;
        this.transferLogMapper = transferLogMapper;
        this.transferDetailMapper = transferDetailMapper;
        this.sqlSessionFactory = sqlSessionFactory;
    }

    /**
     * 清空运行时内存态：run 状态缓存、run 内日志序号计数器、未刷出的 skip 日志缓冲。
     * 演示库重置后调用，使内存态与被清空的数据库保持一致（否则复用的 runId 会命中
     * 旧缓存里的「已完成」状态，被 S6 只读封版拒绝）。
     */
    @Override
    public void resetRuntimeState() {
        runStatusCache.clear();
        logSeqMap.clear();
        skipBuffer.clear();
        log.info("运行时内存态已清空（run 状态缓存 / 日志序号 / skip 缓冲）");
    }

    // ------------------------------------------------------------------
    // initBalances：运行开始，一次性初始化全部余额行（R-J01 快照）
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void initBalances(Long runId, List<PlanBalanceInit> inits) {
        assertRunWritable(runId);
        if (inits == null || inits.isEmpty()) {
            throw new StateWriteException("initBalances 失败：余额初始化列表为空 runId=" + runId);
        }
        for (PlanBalanceInit init : inits) {
            RunPlanBalance row = new RunPlanBalance();
            row.setRunId(runId);
            row.setPlanId(init.getPlanId());
            row.setJuniorId(init.getJuniorId());
            row.setInitialQuota(init.getInitialQuota());
            row.setTransferredIn(0);
            row.setTransferredOut(0);
            row.setAdmittedCount(0);
            row.setRemaining(init.getInitialQuota());
            try {
                balanceMapper.insert(row);
            } catch (DuplicateKeyException e) {
                throw new StateWriteException("initBalances 失败：余额行重复"
                        + " (runId=" + runId + ", planId=" + init.getPlanId()
                        + ", juniorId=" + init.getJuniorId() + ")，UNIQUE(run_id, plan_id, uk_junior) 拦截", e);
            }
        }
        log.info("余额初始化完成：runId={}, 行数={}", runId, inits.size());
    }

    // ------------------------------------------------------------------
    // admit：契约 S1 三写合一（余额 + 结果 + 日志，同事务）
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void admit(AdmitCmd cmd) {
        assertRunWritable(cmd.getRunId());

        // 1. 余额更新：单条 UPDATE 同时改 admitted_count 与 remaining，
        //    保持 CHECK(remaining = initial + transferred_in - admitted) 恒等式；
        //    WHERE remaining > 0 原子防超额（R-L02），影响行数为 0 即余额不足或行缺失
        LambdaUpdateWrapper<RunPlanBalance> uw = new LambdaUpdateWrapper<>();
        uw.eq(RunPlanBalance::getRunId, cmd.getRunId())
          .eq(RunPlanBalance::getPlanId, cmd.getPlanId())
          .eq(cmd.getJuniorId() != null, RunPlanBalance::getJuniorId, cmd.getJuniorId())
          .isNull(cmd.getJuniorId() == null, RunPlanBalance::getJuniorId)
          .gt(RunPlanBalance::getRemaining, 0)
          .setSql("admitted_count = admitted_count + {0}, remaining = remaining - {1}", 1, 1);
        int updated = balanceMapper.update(null, uw);
        if (updated == 0) {
            throw new StateWriteException("录取落库失败：余额不足或余额行不存在"
                    + " (runId=" + cmd.getRunId() + ", planId=" + cmd.getPlanId()
                    + ", juniorId=" + cmd.getJuniorId() + ")，R-L02 防超额拦截");
        }

        // 2. 录取结果：UNIQUE(run_id, student_id) 数据库层兜底 R-L01 一票否决红线
        AdmissionResult result = new AdmissionResult();
        result.setRunId(cmd.getRunId());
        result.setStudentId(cmd.getStudentId());
        result.setPlanId(cmd.getPlanId());
        result.setBatch(cmd.getBatch());
        result.setChoiceOrder(cmd.getChoiceOrder());
        result.setAdmitSeq(cmd.getAdmitSeq());
        try {
            resultMapper.insert(result);
        } catch (DuplicateKeyException e) {
            throw new StateWriteException("录取落库失败：考生重复录取（R-L01 一票否决红线）"
                    + " runId=" + cmd.getRunId() + ", studentId=" + cmd.getStudentId(), e);
        }

        // 3. 投档日志（action=1）：随 admit 同事务实时落库，不缓冲（契约 S4）
        logMapper.insert(buildLog(cmd.getRunId(), cmd.getStudentId(), cmd.getPlanId(), cmd.getJuniorId(),
                cmd.getBatch(), cmd.getGradLevel(), cmd.getChoiceRound(),
                ACTION_ADMIT, null, cmd.getBalanceAfter(), null));
    }

    // ------------------------------------------------------------------
    // skip：契约 S2 只写日志；S4 允许批量缓冲，finish 前 flush
    // ------------------------------------------------------------------

    @Override
    public void skip(SkipCmd cmd) {
        assertRunWritable(cmd.getRunId());
        AdmissionLog logRow = buildLog(cmd.getRunId(), cmd.getStudentId(), cmd.getPlanId(), cmd.getJuniorId(),
                cmd.getBatch(), cmd.getGradLevel(), cmd.getChoiceRound(),
                ACTION_SKIP, cmd.getReason(), cmd.getBalanceAfter(), cmd.getLastAdmittedInfo());
        boolean shouldFlush;
        synchronized (skipBuffer) {
            skipBuffer.add(logRow);
            shouldFlush = skipBuffer.size() >= LOG_BATCH_SIZE;
        }
        if (shouldFlush) {
            flushSkipBuffer();
        }
    }

    // ------------------------------------------------------------------
    // transfer / transferBatch：契约 S3 幂等（R-H08），R-H02/H03/H06
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void transfer(TransferCmd cmd) {
        doTransfer(cmd.getRunId(), cmd.getFromPlanId(), cmd.getToPlanId(), cmd.getAmount(), null);
    }

    @Override
    @Transactional
    public void transferBatch(TransferBatchCmd cmd) {
        doTransfer(cmd.getRunId(), cmd.getFromPlanId(), cmd.getToPlanId(), cmd.getAmount(), cmd.getDetails());
    }

    private void doTransfer(Long runId, Long fromPlanId, Long toPlanId, Integer amount,
                            List<TransferBatchDetail> details) {
        assertRunWritable(runId);

        // 1. 结转流水：UNIQUE(run_id, from_plan_id) 数据库层兜底 R-H08 幂等；
        //    重复结转命中唯一键 → 安全忽略（不加额、不中止运行）
        TransferLog transferLog = new TransferLog();
        transferLog.setRunId(runId);
        transferLog.setFromPlanId(fromPlanId);
        transferLog.setToPlanId(toPlanId);
        transferLog.setAmount(amount);
        try {
            transferLogMapper.insert(transferLog);
        } catch (DuplicateKeyException e) {
            log.warn("结转幂等命中：runId={}, fromPlanId={} 已结转过，本次调用忽略（R-H08）", runId, fromPlanId);
            return;
        }

        // 2. 结转明细（仅二批，按初中）：汇总证据链（R-H03）
        if (details != null && !details.isEmpty()) {
            for (TransferBatchDetail d : details) {
                TransferDetail row = new TransferDetail();
                row.setTransferId(transferLog.getTransferId());
                row.setPlanId(d.getPlanId());
                row.setJuniorId(d.getJuniorId());
                row.setAmount(d.getAmount());
                transferDetailMapper.insert(row);
            }
        }

        // 3. to 计划余额累加（R-H06：有效计划数＝初始＋转入）：
        //    单条 UPDATE 同时改 transferred_in 与 remaining，保持 CHECK 恒等式
        LambdaUpdateWrapper<RunPlanBalance> uw = new LambdaUpdateWrapper<>();
        uw.eq(RunPlanBalance::getRunId, runId)
          .eq(RunPlanBalance::getPlanId, toPlanId)
          .isNull(RunPlanBalance::getJuniorId)
          .setSql("transferred_in = transferred_in + {0}, remaining = remaining + {1}", amount, amount);
        int updated = balanceMapper.update(null, uw);
        if (updated == 0) {
            throw new StateWriteException("结转落库失败：三批统招余额行不存在"
                    + " (runId=" + runId + ", toPlanId=" + toPlanId + ")");
        }

        // 4. from 计划余额转出（R-L04 守恒式含转出项）：
        //    来源行 transferred_out += amount、remaining -= amount，
        //    使「初始＋转入−转出＝已录取＋剩余」在结转后依然成立。
        //    一批结转（details 为空）：来源是普通计划行，junior_id 为 NULL，更新整行；
        //    二批结转（details 非空）：来源是父计划，但余额行按「高中×初中」拆分，
        //    故逐条明细按 junior_id 精确定位对应初中行（R-H03）。
        if (details != null && !details.isEmpty()) {
            for (TransferBatchDetail d : details) {
                // 明细带名额行编号时按名额行精确定位；为空时回退父计划号
                Long rowPlanId = d.getPlanId() != null ? d.getPlanId() : fromPlanId;
                LambdaUpdateWrapper<RunPlanBalance> fromUw = new LambdaUpdateWrapper<>();
                fromUw.eq(RunPlanBalance::getRunId, runId)
                      .eq(RunPlanBalance::getPlanId, rowPlanId)
                      .eq(RunPlanBalance::getJuniorId, d.getJuniorId())
                      .setSql("transferred_out = transferred_out + {0}, remaining = remaining - {1}",
                              d.getAmount(), d.getAmount());
                int fromUpdated = balanceMapper.update(null, fromUw);
                if (fromUpdated == 0) {
                    throw new StateWriteException("结转落库失败：二批来源余额行不存在"
                            + " (runId=" + runId + ", rowPlanId=" + rowPlanId
                            + ", fromPlanId=" + fromPlanId
                            + ", juniorId=" + d.getJuniorId() + ")");
                }
            }
        } else {
            LambdaUpdateWrapper<RunPlanBalance> fromUw = new LambdaUpdateWrapper<>();
            fromUw.eq(RunPlanBalance::getRunId, runId)
                  .eq(RunPlanBalance::getPlanId, fromPlanId)
                  .isNull(RunPlanBalance::getJuniorId)
                  .setSql("transferred_out = transferred_out + {0}, remaining = remaining - {1}",
                          amount, amount);
            int fromUpdated = balanceMapper.update(null, fromUw);
            if (fromUpdated == 0) {
                throw new StateWriteException("结转落库失败：来源余额行不存在"
                        + " (runId=" + runId + ", fromPlanId=" + fromPlanId + ")");
            }
        }
        log.info("结转落库：runId={}, fromPlanId={}, toPlanId={}, amount={}", runId, fromPlanId, toPlanId, amount);
    }

    // ------------------------------------------------------------------
    // finish：契约 S4 flush → 一致性复核（R-L04/L02/L05）→ 状态迁移（S6）
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public void finish(Long runId, RunSummary summary) {
        // 1. flush 全部缓冲日志（契约 S4：finish 前 flush 完毕）
        flushSkipBuffer();

        // 2. 数据一致性复核（收尾职责）：DB 层 CHECK 已兜底，此处应用层双保险
        List<RunPlanBalance> rows = balanceMapper.selectList(
                new LambdaQueryWrapper<RunPlanBalance>().eq(RunPlanBalance::getRunId, runId));
        if (rows.isEmpty()) {
            throw new StateWriteException("一致性复核失败：run 无余额行 runId=" + runId);
        }
        for (RunPlanBalance row : rows) {
            int admitted = nvl(row.getAdmittedCount());
            int transferred = nvl(row.getTransferredIn());
            int transferredOut = nvl(row.getTransferredOut());
            // R-L04：初始名额＋转入−转出＝已录取人数＋剩余人数（转出项不可缺，
            // 否则一/二批结转后来源余额不归零，复核因公式缺项而无法发现）
            int expectedRemaining = row.getInitialQuota() + transferred - transferredOut - admitted;
            if (row.getRemaining() == null || row.getRemaining() != expectedRemaining) {
                throw new StateWriteException("R-L04 名额守恒被破坏：planId=" + row.getPlanId()
                        + ", juniorId=" + row.getJuniorId()
                        + ", 初始=" + row.getInitialQuota()
                        + ", 转入=" + transferred + ", 转出=" + transferredOut
                        + ", 已录=" + admitted
                        + ", remaining=" + row.getRemaining() + ", 期望=" + expectedRemaining);
            }
            if (admitted > row.getInitialQuota() + transferred) {
                throw new StateWriteException("R-L02 超额录取：planId=" + row.getPlanId()
                        + ", juniorId=" + row.getJuniorId()
                        + ", admitted=" + admitted + ", 有效名额=" + (row.getInitialQuota() + transferred));
            }
        }

        // 3. R-L05：汇总统计与明细一致（引擎内存汇总 vs DB 已录数合计）
        if (summary != null && summary.getAdmittedCount() != null) {
            long sumAdmitted = rows.stream().mapToInt(r -> nvl(r.getAdmittedCount())).sum();
            if (sumAdmitted != summary.getAdmittedCount()) {
                throw new StateWriteException("R-L05 汇总不一致：DB 已录合计=" + sumAdmitted
                        + ", 引擎汇总=" + summary.getAdmittedCount());
            }
        }

        // 4. 状态迁移「完成」（契约 S6）：仅允许从「进行中」迁移，天然拒绝重复 finish
        LambdaUpdateWrapper<SimulationRun> runUw = new LambdaUpdateWrapper<>();
        runUw.eq(SimulationRun::getRunId, runId)
             .eq(SimulationRun::getStatus, STATUS_RUNNING)
             .set(SimulationRun::getStatus, STATUS_FINISHED);
        int updated = runMapper.update(null, runUw);
        if (updated == 0) {
            throw new StateWriteException("finish 失败：运行不存在或状态非「进行中」"
                    + "（重复 finish 拒绝）runId=" + runId);
        }

        // 5. 内存态收尾：此后该 run 输入只读（assertRunWritable 拦截后续写入）
        runStatusCache.put(runId, STATUS_FINISHED);
        logSeqMap.remove(runId);
        log.info("运行完成：runId={}，一致性复核通过（R-L04/L02/L05）", runId);
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    /**
     * run 可写性校验（契约 S6：finish 后该 run 输入只读）。
     * 状态走内存缓存；运行不存在或状态非「进行中」一律拒绝。
     */
    private void assertRunWritable(Long runId) {
        if (runId == null) {
            throw new StateWriteException("runId 不能为空");
        }
        Integer status = runStatusCache.computeIfAbsent(runId, id -> {
            SimulationRun run = runMapper.selectById(id);
            if (run == null) {
                throw new StateWriteException("运行不存在 runId=" + id);
            }
            return run.getStatus();
        });
        if (status == null || status != STATUS_RUNNING) {
            throw new StateWriteException("运行不可写（契约 S6 只读封版）：runId=" + runId + ", status=" + status);
        }
    }

    /** 构造日志行：seq 由本实现按 run 递增分配 */
    private AdmissionLog buildLog(Long runId, Long studentId, Long planId, String juniorId,
                                  Integer batch, Integer gradLevel, Integer choiceRound,
                                  int action, String reason, Integer balanceAfter, String lastAdmittedInfo) {
        AdmissionLog row = new AdmissionLog();
        row.setRunId(runId);
        row.setSeq(nextSeq(runId));
        row.setBatch(batch);
        row.setGradLevel(gradLevel);
        row.setChoiceRound(choiceRound);
        row.setPlanId(planId);
        row.setJuniorId(juniorId);
        row.setStudentId(studentId);
        row.setAction(action);
        row.setReason(reason);
        row.setBalanceAfter(balanceAfter);
        row.setLastAdmittedInfo(lastAdmittedInfo);
        return row;
    }

    private long nextSeq(Long runId) {
        return logSeqMap.computeIfAbsent(runId, k -> new AtomicLong(0)).incrementAndGet();
    }

    /** 取空缓冲并返回快照 */
    private List<AdmissionLog> drainBuffer() {
        synchronized (skipBuffer) {
            if (skipBuffer.isEmpty()) {
                return Collections.emptyList();
            }
            List<AdmissionLog> batch = new ArrayList<>(skipBuffer);
            skipBuffer.clear();
            return batch;
        }
    }

    /**
     * 批量落库缓冲中的 skip 日志（契约 S4：1000 行/批）。
     *
     * <p>使用独立 BATCH 连接（ExecutorType.BATCH + rewriteBatchedStatements）：
     * 单次 commit 原子生效；与 Spring 事务解耦，避免同一事务内
     * ExecutorType 混用冲突。若 finish 复核失败，已提交日志保留作审计证据。</p>
     */
    private void flushSkipBuffer() {
        List<AdmissionLog> batch = drainBuffer();
        if (batch.isEmpty()) {
            return;
        }
        try (SqlSession session = sqlSessionFactory.openSession(ExecutorType.BATCH, false)) {
            AdmissionLogMapper batchLogMapper = session.getMapper(AdmissionLogMapper.class);
            for (AdmissionLog row : batch) {
                batchLogMapper.insert(row);
            }
            session.commit();
        }
        log.info("skip 日志批量落库：{} 行", batch.size());
    }

    private static int nvl(Integer value) {
        return value == null ? 0 : value;
    }
}
