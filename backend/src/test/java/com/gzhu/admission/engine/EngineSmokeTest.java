package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import com.gzhu.admission.statewriter.cmd.PlanBalanceInit;
import com.gzhu.admission.statewriter.cmd.RunSummary;
import com.gzhu.admission.statewriter.cmd.SkipCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferCmd;
import com.gzhu.admission.statewriter.StateWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 引擎冒烟测试（JUnit，B 的 W15 引擎 v0.1 主循环）。
 *
 * <p>原 {@code src/main/.../EngineSmokeTest.java} 只有 {@code System.out.println}、
 * 没有断言、不检查任何结果——已删除并移到这里改为 JUnit 用例（#69 评审意见 9）。</p>
 *
 * <p>覆盖：10 名考生 / 3 所高中，一批自招（有剩余→结转①）、二批名额分配（有剩余→结转②）、
 * 三批统招（含一批/二批转入）。断言：录取人数、名额守恒（初始+转入−已录=剩余）、
 * 结转条数与金额、StateWriter 六方法均被调用。</p>
 */
class EngineSmokeTest {

    // ------------------------------------------------------------------
    // 夹具
    // ------------------------------------------------------------------

    private static StudentDTO student(long id, String name, String juniorId, int score, int tieRank) {
        StudentDTO s = new StudentDTO();
        s.setStudentId(id);
        s.setName(name);
        s.setJuniorId(juniorId);
        s.setTotalScore(score);
        s.setTieRank(tieRank);
        return s;
    }

    private static PlanDTO plan(long planId, String schoolId, int batch, int category,
                                int initialQuota, Integer controlLine) {
        PlanDTO p = new PlanDTO();
        p.setPlanId(planId);
        p.setYear(2026);
        p.setHighSchoolId(schoolId);
        p.setBatch(batch);
        p.setCategory(category);
        p.setInitialQuota(initialQuota);
        p.setControlLine(controlLine);
        return p;
    }

    private static ChoiceDTO choice(long studentId, int batch, int order, String schoolId) {
        ChoiceDTO c = new ChoiceDTO();
        c.setYear(2026);
        c.setStudentId(studentId);
        c.setBatch(batch);
        c.setChoiceOrder(order);
        c.setTargetSchoolId(schoolId);
        return c;
    }

    private static QualificationDTO qual(long id, long studentId, String schoolId, int examRank) {
        QualificationDTO q = new QualificationDTO();
        q.setId(id);
        q.setStudentId(studentId);
        q.setHighSchoolId(schoolId);
        q.setQualified(1);
        q.setExamRank(examRank);
        return q;
    }

    private static QuotaAllocationDTO quota(long rowPlanId, String juniorId, int quota) {
        QuotaAllocationDTO q = new QuotaAllocationDTO();
        q.setPlanId(rowPlanId);
        q.setJuniorId(juniorId);
        q.setAllocatedQuota(quota);
        return q;
    }

    /** 记录型 writer：用于断言六方法是否都被调用，不依赖 F 的 InMemoryStateWriter */
    private static final class RecordingWriter implements StateWriter {
        int initCalls;
        int admitCalls;
        int skipCalls;
        int transferCalls;
        int transferBatchCalls;
        int finishCalls;
        final Map<String, Integer> balances = new LinkedHashMap<>();
        final List<String> skipReasons = new ArrayList<>();
        final List<String> lastAdmittedInfos = new ArrayList<>();
        final Map<String, Integer> transferredIn = new HashMap<>();

        private static String key(Long planId, String juniorId) {
            return planId + "|" + (juniorId == null ? "" : juniorId);
        }

        @Override
        public void initBalances(Long runId, List<PlanBalanceInit> inits) {
            initCalls++;
            for (PlanBalanceInit i : inits) {
                balances.put(key(i.getPlanId(), i.getJuniorId()), i.getInitialQuota());
            }
        }

        @Override
        public void admit(AdmitCmd cmd) {
            admitCalls++;
            String k = key(cmd.getPlanId(), cmd.getJuniorId());
            balances.put(k, balances.get(k) - 1);
        }

        @Override
        public void skip(SkipCmd cmd) {
            skipCalls++;
            skipReasons.add(cmd.getReason());
            lastAdmittedInfos.add(cmd.getLastAdmittedInfo());
        }

        @Override
        public void transfer(TransferCmd cmd) {
            transferCalls++;
            addTransferredIn(cmd.getToPlanId(), cmd.getAmount());
        }

        @Override
        public void transferBatch(TransferBatchCmd cmd) {
            transferBatchCalls++;
            addTransferredIn(cmd.getToPlanId(), cmd.getAmount());
        }

        private void addTransferredIn(Long toPlanId, Integer amount) {
            String k = key(toPlanId, null);
            balances.put(k, balances.get(k) + amount);
            transferredIn.merge(k, amount, Integer::sum);
        }

        @Override
        public void finish(Long runId, RunSummary summary) {
            finishCalls++;
        }

        @Override
        public void resetRuntimeState() {
            // 记录型 writer 无运行时缓存，无需清理
        }
    }

    private static RunContext sampleContext(RecordingWriter writer) {
        List<StudentDTO> students = Arrays.asList(
                student(1L, "S1", "J1", 710, 1),
                student(2L, "S2", "J1", 680, 2),
                student(3L, "S3", "J2", 660, 3),
                student(4L, "S4", "J1", 690, 4),
                student(5L, "S5", "J1", 670, 5),
                student(6L, "S6", "J2", 650, 6),
                student(7L, "S7", "J1", 720, 7),
                student(8L, "S8", "J2", 690, 8),
                student(9L, "S9", "J1", 660, 9),
                student(10L, "S10", "J2", 520, 10),
                student(11L, "S11", "J2", 510, 11)); // 与 S10 同争 H3，名额已满 → 未录取

        // 一批：H1 自招，4 个名额，控制线 650 → 3 人达线，剩 1 个结转给三批
        PlanDTO p1 = plan(101L, "H1", 1, 1, 4, 650);
        List<QualificationDTO> quals = Arrays.asList(
                qual(1L, 1L, "H1", 2),
                qual(2L, 2L, "H1", 1),
                qual(3L, 3L, "H1", 3));

        // 二批：H1 名额分配，J1 2 个、J2 2 个；J2 只用掉 1 个 → 剩 1 个结转给三批
        PlanDTO p2 = plan(102L, "H1", 2, 2, 0, null);
        p2.setQuotaAllocations(Arrays.asList(
                quota(1201L, "J1", 2),
                quota(1202L, "J2", 2)));

        // 三批：H1/H2/H3 统招各 1 个初始名额
        PlanDTO p3 = plan(103L, "H1", 3, 3, 1, null);
        PlanDTO p4 = plan(104L, "H2", 3, 3, 1, null);
        PlanDTO p5 = plan(105L, "H3", 3, 3, 1, null);

        List<ChoiceDTO> choices = Arrays.asList(
                // 第一批
                choice(1L, 1, 1, "H1"), choice(2L, 1, 1, "H1"), choice(3L, 1, 1, "H1"),
                // 第二批
                choice(4L, 2, 1, "H1"), choice(5L, 2, 1, "H1"), choice(6L, 2, 1, "H1"),
                // 第三批
                choice(7L, 3, 1, "H1"), choice(8L, 3, 1, "H1"), choice(8L, 3, 2, "H2"),
                choice(9L, 3, 1, "H2"), choice(10L, 3, 1, "H3"), choice(11L, 3, 1, "H3"));

        RunContext ctx = new RunContext();
        ctx.setRunId(1L);
        ctx.setStudents(students);
        ctx.setPlans(Arrays.asList(p1, p2, p3, p4, p5));
        ctx.setChoices(choices);
        ctx.setQualifications(quals);
        ctx.setStateWriter(writer);
        ctx.setG1(700);
        ctx.setDelta(40);
        ctx.setMinLine(500);
        return ctx;
    }

    // ------------------------------------------------------------------
    // 用例
    // ------------------------------------------------------------------

    @Test
    @DisplayName("主循环跑通：10 考生 → 录取 8，StateWriter 六方法均被调用，一批/二批各结转一次")
    void mainLoopRunsAndCallsAllSixStateWriterMethods() {
        RecordingWriter writer = new RecordingWriter();
        RunContext ctx = sampleContext(writer);

        RunResult result = new AdmissionEngine().execute(ctx);

        assertNotNull(result);
        assertEquals(1L, result.getRunId());
        // 录取：一批 3（S2,S1,S3）+ 二批 3（S4,S5,S6）+ 三批 4（H1/S7、H2/S8 与 S9、H3/S10）
        // S11 落选（与 S10 同争 H3，H3 仅 1 个名额），共 11 人 → 录取 10 / 未录取 1
        assertEquals(10, result.getAdmittedCount(), "录取人数");
        assertEquals(1, result.getUnadmittedCount(), "未录取人数");

        // StateWriter 六个方法：initBalances / admit / skip / transfer / transferBatch / finish 全部被调用
        assertEquals(1, writer.initCalls, "initBalances 调一次");
        assertEquals(10, writer.admitCalls, "admit 次数 = 录取人数");
        assertTrue(writer.skipCalls >= 1, "至少有一次 skip（名额已满）");
        assertEquals(1, writer.transferCalls, "一批结转一次（H1 自招剩 1 → 三批）");
        assertEquals(1, writer.transferBatchCalls, "二批结转一次（H1 名额分配 J2 剩 1 → 三批）");
        assertEquals(1, writer.finishCalls, "finish 必须调用（契约 S6）");
    }

    @Test
    @DisplayName("结转：一批剩 1、二批（J2）剩 1 → 三批 H1 从 1 涨到 3；名额守恒逐行成立")
    void transfersRaiseBatch3QuotaAndConservationHolds() {
        RecordingWriter writer = new RecordingWriter();
        new AdmissionEngine().execute(sampleContext(writer));

        // 一批 101：初始 4、录 3、剩 1；二批 1201(J1)：初始 2 录 2 剩 0；1202(J2)：初始 2 录 1 剩 1
        assertEquals(1, writer.balances.get("101|"), "一批自招剩 1（随后结转给三批）");
        assertEquals(0, writer.balances.get("1201|J1"), "J1 名额行用完");
        assertEquals(1, writer.balances.get("1202|J2"), "J2 名额行剩 1（随后结转给三批）");

        // 三批 H1（103）：初始 1 + 一批转入 1 + 二批转入 1 = 有效名额 3；录 2（S7、S8）→ 剩 1
        assertEquals(2, writer.transferredIn.get("103|"), "三批 H1 共转入 2（1 来自一批 + 1 来自二批）");
        assertEquals(1, writer.balances.get("103|"), "三批 H1 有效名额 3 − 录 2 = 剩 1");
        assertEquals(0, writer.balances.get("104|"), "三批 H2 录 1 人（S9）→ 剩 0");
        assertEquals(0, writer.balances.get("105|"), "三批 H3 录 1 人（S10）→ 剩 0");

        // 守恒（R-L04）：初始 + 转入 − 转出 − 已录取 = 剩余
        // 说明：RecordingWriter 是「调用录制器」，不模拟来源侧转出，故此处按无转出口径核算；
        //       真实的来源侧归零与 transferred_out 由 SystemInvariants / InMemoryStateWriter 覆盖。
        // 三批 H1：1 + 2 − 0 − 2 = 1 ✓；二批 J2：2 + 0 − 0 − 1 = 1 ✓
        assertEquals(1 + 2 - 0 - 2, writer.balances.get("103|"));
        assertEquals(2 + 0 - 0 - 1, writer.balances.get("1202|J2"));
    }

    @Test
    @DisplayName("第一批：未过控制线/不在资格名单写 skip 日志；名额已满原因带考核排名；末位信息格式")
    void batch1SkipReasonsAndLastAdmittedInfo() {
        List<StudentDTO> students = Arrays.asList(
                student(1L, "A", "J1", 700, 1),   // 恰好等于控制线 700 → 未达控制线（严格大于）
                student(2L, "B", "J1", 720, 1),   // 达线但不在资格名单 → 不在自招资格名单
                student(3L, "C", "J1", 710, 1),   // 资格排名 2
                student(4L, "D", "J1", 705, 1));  // 资格排名 1

        PlanDTO p1 = plan(1101L, "H1", 1, 1, 1, 700); // 只有 1 个名额
        List<QualificationDTO> quals = Arrays.asList(
                qual(1L, 1L, "H1", 3),   // A 在资格名单但等于控制线 700 → 未达控制线
                qual(2L, 3L, "H1", 2),   // C 排名 2
                qual(3L, 4L, "H1", 1));  // D 排名 1

        List<ChoiceDTO> choices = Arrays.asList(
                choice(1L, 1, 1, "H1"), choice(2L, 1, 1, "H1"),
                choice(3L, 1, 1, "H1"), choice(4L, 1, 1, "H1"));

        RecordingWriter writer = new RecordingWriter();
        RunContext ctx = new RunContext();
        ctx.setRunId(1L);
        ctx.setStudents(students);
        ctx.setPlans(List.of(p1));
        ctx.setChoices(choices);
        ctx.setQualifications(quals);
        ctx.setStateWriter(writer);
        ctx.setG1(712);
        ctx.setDelta(40);
        ctx.setMinLine(492);

        RunResult result = new AdmissionEngine().execute(ctx);

        // 录取 1 人（D，考核排名 1）；C（排名 2）名额已满
        assertEquals(1, result.getAdmittedCount());
        assertTrue(writer.skipReasons.stream().anyMatch(r -> r.startsWith("未达计划控制线")),
                "等于控制线 700 的考生应记未达计划控制线，实际：" + writer.skipReasons);
        assertTrue(writer.skipReasons.contains("不在自招资格名单"),
                "不在资格名单的考生应记 skip 日志，实际：" + writer.skipReasons);
        assertTrue(writer.skipReasons.contains("名额已满（考核排名 2）"),
                "第一批名额已满原因应带考核排名，实际：" + writer.skipReasons);
        // 名额已满的 skip 带末位信息（格式「分数分/志愿N/同分序M」）；筛选阶段的 skip 不带
        assertTrue(writer.lastAdmittedInfos.contains("705分/志愿1/同分序1"),
                "名额已满的 skip 应带末位信息，实际：" + writer.lastAdmittedInfos);
    }
}
