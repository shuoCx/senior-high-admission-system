package com.gzhu.admission.testsupport;

import com.gzhu.admission.statewriter.StateWriteException;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * InMemoryStateWriter 自测：确认测试替身严格实现 StateWriter 契约（S1~S6）。
 *
 * <p>替身本身不可信的话，后面所有引擎断言都不可信——所以先把替身测一遍。
 * 每个用例对应契约里的一条硬条款，失败消息直接引用条款编号，便于回溯。</p>
 */
@DisplayName("StateWriter 内存替身契约自测")
class InMemoryStateWriterTest {

    /** 最小场景：1 所初中、1 所高中、三批统招 2 个名额、2 名考生 */
    private static ScenarioCatalog minimalCatalog() {
        return ScenarioCatalog.builder(492)
                .student(1, "甲", "J1", 700, 1)
                .student(2, "乙", "J1", 650, 2)
                .plan(301, 3, "统招", null, 101, 2)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 101)
                .build();
    }

    private static AdmitCmd admitCmd(long runId, long studentId, long planId, int batch, int choiceOrder, long admitSeq) {
        AdmitCmd cmd = new AdmitCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(studentId);
        cmd.setPlanId(planId);
        cmd.setBatch(batch);
        cmd.setChoiceOrder(choiceOrder);
        cmd.setAdmitSeq(admitSeq);
        cmd.setGradLevel(batch == 1 ? 0 : 1);
        cmd.setChoiceRound(choiceOrder);
        return cmd;
    }

    @Test
    @DisplayName("initBalances 预置余额：每计划一行、remaining=initialQuota")
    void initBalancesSeedsRows() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        assertEquals(1, writer.balances().size());
        InMemoryStateWriter.BalanceRow row = writer.balance(301, null);
        assertEquals(2, row.initialQuota());
        assertEquals(2, row.remaining());
        assertEquals(0, row.admittedCount());
        assertEquals(0, row.transferredIn());
    }

    @Test
    @DisplayName("S1 admit：余额-1、已录+1、同时产生录取记录与日志")
    void admitWritesAllThree() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        AdmitCmd cmd = admitCmd(1L, 1L, 301L, 3, 1, 1);
        cmd.setBalanceAfter(1);
        writer.admit(cmd);

        InMemoryStateWriter.BalanceRow row = writer.balance(301, null);
        assertEquals(1, row.admittedCount());
        assertEquals(1, row.remaining());
        assertEquals(1, writer.admits().size());
        assertEquals(1, writer.logs().size());
        assertTrue(writer.logs().get(0).isAdmit());
        assertEquals(1, writer.logs().get(0).balanceAfter(), "日志须记录当时余额（决策 4）");
    }

    @Test
    @DisplayName("S1 失败语义：余额为 0 时 admit 抛 StateWriteException（R-L02）")
    void admitRejectsWhenQuotaExhausted() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        writer.admit(admitCmd(1L, 1L, 301L, 3, 1, 1));
        writer.admit(admitCmd(1L, 2L, 301L, 3, 1, 2));
        assertEquals(0, writer.balance(301, null).remaining());

        StateWriteException ex = assertThrows(StateWriteException.class,
                () -> writer.admit(admitCmd(1L, 3L, 301L, 3, 1, 3)));
        assertTrue(ex.getMessage().contains("余额不足"), ex.getMessage());
        assertEquals(2, writer.admits().size(), "失败不得产生录取记录");
    }

    @Test
    @DisplayName("S1 失败语义：同一考生重复录取抛异常（R-L01）")
    void admitRejectsDuplicateStudent() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        writer.admit(admitCmd(1L, 1L, 301L, 3, 1, 1));

        StateWriteException ex = assertThrows(StateWriteException.class,
                () -> writer.admit(admitCmd(1L, 1L, 301L, 3, 1, 2)));
        assertTrue(ex.getMessage().contains("R-L01"), ex.getMessage());
        assertEquals(1, writer.admits().size());
    }

    @Test
    @DisplayName("S2 skip：只写日志，不改余额、不产生录取记录")
    void skipOnlyWritesLog() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        SkipCmd cmd = new SkipCmd();
        cmd.setRunId(1L);
        cmd.setStudentId(2L);
        cmd.setPlanId(301L);
        cmd.setBatch(3);
        cmd.setGradLevel(2);
        cmd.setChoiceRound(1);
        cmd.setReason("名额已满");
        cmd.setBalanceAfter(0);
        writer.skip(cmd);

        assertEquals(0, writer.admits().size());
        assertEquals(1, writer.logs().size());
        assertTrue(writer.logs().get(0).isSkip());
        assertEquals("名额已满", writer.logs().get(0).reason());
        assertEquals(2, writer.balance(301, null).remaining(), "skip 不得改余额");
    }

    @Test
    @DisplayName("S3 transfer 幂等：同一来源重复结转只加额一次（R-H08）")
    void transferIsIdempotent() {
        long runId = 1L;
        // 手动模式：来源计划（一批 5 个名额）→ 去向计划（三批 2 个名额）
        InMemoryStateWriter manual = InMemoryStateWriter.empty();
        PlanBalanceInit from = new PlanBalanceInit();
        from.setPlanId(101L);
        from.setInitialQuota(5);
        PlanBalanceInit to = new PlanBalanceInit();
        to.setPlanId(301L);
        to.setInitialQuota(2);
        manual.initBalances(runId, List.of(from, to));

        TransferCmd cmd = new TransferCmd();
        cmd.setRunId(runId);
        cmd.setFromPlanId(101L);
        cmd.setToPlanId(301L);
        cmd.setAmount(3);
        manual.transfer(cmd);
        manual.transfer(cmd); // 重复执行应被安全忽略

        assertEquals(5, manual.balance(301L, null).remaining(), "只加一次：2 + 3 = 5");
        assertEquals(1, manual.transfers().size(), "重复结转不得产生第二条流水");
    }

    @Test
    @DisplayName("S3 transferBatch 按初中明细结转：去向余额累加、明细留证")
    void transferBatchAccumulatesWithDetails() {
        InMemoryStateWriter manual = InMemoryStateWriter.empty();
        PlanBalanceInit quotaJ1 = new PlanBalanceInit();
        quotaJ1.setPlanId(201L);
        quotaJ1.setJuniorId("J1");
        quotaJ1.setInitialQuota(2);
        PlanBalanceInit quotaJ2 = new PlanBalanceInit();
        quotaJ2.setPlanId(201L);
        quotaJ2.setJuniorId("J2");
        quotaJ2.setInitialQuota(1);
        PlanBalanceInit target = new PlanBalanceInit();
        target.setPlanId(301L);
        target.setInitialQuota(4);
        manual.initBalances(1L, List.of(quotaJ1, quotaJ2, target));

        TransferBatchDetail d1 = new TransferBatchDetail();
        d1.setJuniorId("J1");
        d1.setAmount(2);
        TransferBatchDetail d2 = new TransferBatchDetail();
        d2.setJuniorId("J2");
        d2.setAmount(1);

        TransferBatchCmd cmd = new TransferBatchCmd();
        cmd.setRunId(1L);
        cmd.setFromPlanId(201L);
        cmd.setToPlanId(301L);
        cmd.setAmount(3);
        cmd.setDetails(List.of(d1, d2));
        manual.transferBatch(cmd);

        assertEquals(3, manual.balance(301L, null).transferredIn());
        assertEquals(7, manual.balance(301L, null).remaining(), "4 + 3 = 7");
        assertEquals(2, manual.transfers().get(0).details().size());
    }

    @Test
    @DisplayName("S6 finish：先做 R-L05 汇总复核，通过后封版，任何写入被拒")
    void finishSealsTheRun() {
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(minimalCatalog());
        writer.admit(admitCmd(1L, 1L, 301L, 3, 1, 1));

        RunSummary mismatched = new RunSummary();
        mismatched.setAdmittedCount(99L);
        assertThrows(StateWriteException.class, () -> writer.finish(1L, mismatched));

        RunSummary summary = new RunSummary();
        summary.setAdmittedCount(1L);
        writer.finish(1L, summary);
        assertTrue(writer.isFinished());

        assertThrows(StateWriteException.class,
                () -> writer.admit(admitCmd(1L, 2L, 301L, 3, 1, 2)), "S6：finish 后该 run 只读");
        assertThrows(StateWriteException.class,
                () -> writer.skip(new SkipCmd()), "S6：finish 后 skip 也被拒");
    }

    @Test
    @DisplayName("未 initBalances 就 admit 抛异常（运行开始必须先初始化余额，R-J01）")
    void admitRequiresInitBalances() {
        InMemoryStateWriter writer = InMemoryStateWriter.empty();
        assertThrows(StateWriteException.class,
                () -> writer.admit(admitCmd(1L, 1L, 301L, 3, 1, 1)));
        assertNull(writer.balance(301L, null));
        assertFalse(writer.isFinished());
    }
}
