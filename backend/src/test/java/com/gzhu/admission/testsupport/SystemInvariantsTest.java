package com.gzhu.admission.testsupport;

import com.gzhu.admission.statewriter.cmd.AdmitCmd;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 五条系统不变量 + 轮次顺序的验收测试（F · 测试②的核心基座）。
 *
 * <p>本类分两半，缺一不可：</p>
 * <ol>
 *   <li><b>正向全流程</b>：用 {@link FakeEngine} 跑一个覆盖一/二/三批与两次结转的
 *       场景，五条不变量必须全部通过——证明基座能跑通；</li>
 *   <li><b>反向抓错</b>：手工构造违规状态，确认每条检查都能<b>真的报错</b>。
 *       只有能抓错的断言才配当验收标准（否则「全绿」毫无意义）。</li>
 * </ol>
 *
 * <p>替换成 B 的真实引擎时，只需把 {@code new FakeEngine(...)} 换成 B 的
 * {@code EngineUnderTest} 适配器，正向用例即可原样复用。</p>
 */
@DisplayName("五条系统不变量与投档顺序")
class SystemInvariantsTest {

    /** 覆盖一/二/三批 + 两次结转 + 名额隔离的基准场景 */
    private static ScenarioCatalog mixedCatalog() {
        return ScenarioCatalog.builder(492)
                .student(1, "甲", "J1", 715, 1)
                .student(2, "乙", "J1", 690, 2)
                .student(3, "丙", "J1", 520, 3)
                .student(4, "丁", "J2", 680, 4)
                .student(5, "戊", "J2", 500, 5)
                .student(6, "己", "J2", 460, 6)
                // 高中 101：一批自招 2 个、二批名额（J1 2 个 / J2 1 个）、三批统招 3 个
                .plan(1101, 1, "自招", 700, 101, 2)
                .plan(1201, 2, "名额分配", null, 101, 0)
                .quotaRow(1201_01, 101, "J1", 2, 1201)
                .quotaRow(1201_02, 101, "J2", 1, 1201)
                .plan(1301, 3, "统招", null, 101, 3)
                // 高中 102：一批自招 1 个、三批统招 2 个
                .plan(1102, 1, "自招", 700, 102, 1)
                .plan(1302, 3, "统招", null, 102, 2)
                .qual(1, 101, 1)
                .choice(1, 1, 1, 101)
                .choice(2, 1, 1, 101)
                .choice(3, 1, 1, 101)
                .choice(1, 3, 1, 102)
                .choice(2, 2, 1, 101)
                .choice(3, 2, 1, 101)
                .choice(4, 2, 1, 101)
                .choice(5, 2, 1, 101)
                .choice(2, 3, 1, 102)
                .choice(4, 3, 1, 101)
                .choice(5, 3, 1, 101)
                .choice(6, 3, 1, 101)
                .build();
    }

    private static TestRun runMixed() {
        return TestRun.of(mixedCatalog(), FakeEngine.withDefaultGradients(492));
    }

    // ------------------------------------------------------------------
    // 正向：基座跑通
    // ------------------------------------------------------------------

    @Test
    @DisplayName("正向全流程：一/二/三批 + 两次结转后，五条不变量全部通过")
    void fullFlowPassesAllInvariants() {
        TestRun run = runMixed();
        run.invariants().assertAll();
        assertEquals(5, run.writer().admits().size(), "5 名达线考生应被录取；考生 6（460 < L）不参与");
        assertEquals(null, run.admissionOf(6), "考生 6 低于 L=492，不得被任何批次录取（R-B06）");
        assertTrue(run.writer().isFinished(), "引擎结束时必须调用 finish（契约 S6）");

        String report = run.invariants().report();
        assertTrue(report.contains("R-L01"), "报告应逐条列出五条不变量：" + report);
    }

    @Test
    @DisplayName("正向全流程：一批严格大于控制线、二批按初中隔离、三批结转后仍有余额")
    void fullFlowRespectsKeyRules() {
        TestRun run = runMixed();
        // R-F02：一批严格大于控制线，690 低于 700 不录，落在二批
        InMemoryStateWriter.AdmitRecord s2 = run.admissionOf(2);
        assertEquals(2, s2.batch(), "乙（690）一批落选后应被二批录取");
        // R-G01/G03：二批按初中名额行录取
        InMemoryStateWriter.AdmitRecord s3 = run.admissionOf(3);
        assertEquals(120101L, s3.planId(), "丙（J1）二批应录到 J1 的名额行");
        InMemoryStateWriter.AdmitRecord s4 = run.admissionOf(4);
        assertEquals(120102L, s4.planId(), "丁（J2）二批应录到 J2 的名额行");
        // 名额隔离：J1 的名额行只录 J1 考生
        assertEquals(2, run.admittedCountOf(120101L, "J1"));
        assertEquals(1, run.admittedCountOf(120102L, "J2"));
        // R-H02/H03/H06：三批转入 = 一批剩余 1 + 二批剩余 1（J1 2 个名额录满、J2 1 个录满后仍有 1 个余额）
        assertEquals(1, run.writer().balance(1301L, null).transferredIn());
        assertEquals(2, run.writer().transfers().size(), "应有两次结转（一→三、二→三各一次）");
        // 二批 J2 名额已满，500 分的戊落到三批（不是二批）
        assertEquals(3, run.admissionOf(5).batch(), "戊（500）二批无 J2 名额后应在三批录取");
    }

    @Test
    @DisplayName("R-E02/E03：轮次按梯度升序、志愿序号升序执行")
    void roundOrderIsGradientThenChoice() {
        TestRun run = runMixed();
        List<String> violations = run.checkRoundOrder();
        assertTrue(violations.isEmpty(), String.join(System.lineSeparator(), violations));
    }

    // ------------------------------------------------------------------
    // 反向：每条不变量都必须能抓到对应违规
    // ------------------------------------------------------------------

    @Test
    @DisplayName("R-L01 抓错：同一考生两条录取记录必须被判违规")
    void catchesDuplicateAdmission() throws Exception {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        writer.admit(admitCmd(1L, 1L, 1301L, 3, 1, 1));
        writer.admit(admitCmd(1L, 2L, 1302L, 3, 1, 2));
        SystemInvariants invariants = new SystemInvariants(catalog, writer);
        assertTrue(invariants.checkNoDuplicateAdmission().isEmpty(), "不同考生不应被判重复");

        // 模拟「落库层面出现重复录取」的历史脏数据：向内存替身的记录列表再塞一条同考生记录。
        // 这里用反射直接改内部状态，刻意绕过 S1 的前置校验——要验证的正是检查器能否抓到
        // 数据库里已经存在的重复，而不是信任写入方。
        java.lang.reflect.Field admitsField = InMemoryStateWriter.class.getDeclaredField("admits");
        admitsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.List<InMemoryStateWriter.AdmitRecord> admits =
                (java.util.List<InMemoryStateWriter.AdmitRecord>) admitsField.get(writer);
        admits.add(new InMemoryStateWriter.AdmitRecord(1L, 1L, 1302L, null, 3, 1, 3L, 1, 1));

        List<String> violations = invariants.checkNoDuplicateAdmission();
        assertTrue(violations.stream().anyMatch(v -> v.contains("studentId=1")),
                "同一考生两条录取记录必须被抓到：" + violations);
    }

    @Test
    @DisplayName("R-L02 抓错：余额行超额（已录 > 有效名额）必须被判违规")
    void catchesOverQuota() throws Exception {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        writer.admit(admitCmd(1L, 1L, 1302L, 3, 1, 1));
        writer.admit(admitCmd(1L, 2L, 1302L, 3, 1, 2));
        SystemInvariants invariants = new SystemInvariants(catalog, writer);
        assertTrue(invariants.checkNoOverQuota().isEmpty(), "两次录取未超额，不应被判违规");
        assertThrows(com.gzhu.admission.statewriter.StateWriteException.class,
                () -> writer.admit(admitCmd(1L, 3L, 1302L, 3, 1, 3)),
                "R-L02：余额为 0 后必须由 S1 拦住，不允许落库超额");

        // 模拟落库层面已被写坏：把余额行改成「已录 5 > 有效名额 2」，检查器必须抓到
        java.lang.reflect.Field balancesField = InMemoryStateWriter.class.getDeclaredField("balances");
        balancesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<String, InMemoryStateWriter.BalanceRow> balances =
                (java.util.Map<String, InMemoryStateWriter.BalanceRow>) balancesField.get(writer);
        balances.put("1302|", new InMemoryStateWriter.BalanceRow(1302L, null, 2, 0, 5, 0));

        List<String> violations = invariants.checkNoOverQuota();
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-L02") && v.contains("1302")),
                "已录 > 有效名额必须被 R-L02 抓到：" + violations);
    }

    @Test
    @DisplayName("R-L03 抓错：分数低于 L 却录取必须被判违规")
    void catchesAdmissionBelowBaseline() {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        // 考生 6（460 < L=492）被三批录取（引擎若漏了池过滤就会这样）
        writer.admit(admitCmd(1L, 6L, 1301L, 3, 1, 1));

        List<String> violations = new SystemInvariants(catalog, writer).checkAdmissionsValid();
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-B06") && v.contains("studentId=6")),
                "低于 L 的录取必须被 R-L03 抓到：" + violations);
    }

    @Test
    @DisplayName("R-L03 抓错：一批无资格/未达控制线录取必须被判违规")
    void catchesInvalidBatchOneAdmission() {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        // 考生 2（690 ≤ 700 控制线，且不在自招资格名单）被一批录取
        writer.admit(admitCmd(1L, 2L, 1101L, 1, 1, 1));

        List<String> violations = new SystemInvariants(catalog, writer).checkAdmissionsValid();
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-F02")), "控制线违规必须被抓到：" + violations);
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-F01")), "资格名单违规必须被抓到：" + violations);
    }

    @Test
    @DisplayName("R-L03 抓错：二批跨初中挤占名额必须被判违规")
    void catchesCrossJuniorQuotaUse() {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        // 考生 2（J1）被录到 J2 的名额行
        AdmitCmd cmd = admitCmd(1L, 2L, 1201_02L, 2, 1, 1);
        cmd.setJuniorId("J2");
        writer.admit(cmd);

        List<String> violations = new SystemInvariants(catalog, writer).checkAdmissionsValid();
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-G01/G02") || v.contains("R-G02")),
                "二批跨初中挤占必须被抓到：" + violations);
    }

    @Test
    @DisplayName("R-L04 抓错：结转金额与余额更新不一致必须被判违规")
    void catchesQuotaConservationBreak() throws Exception {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);

        // 正常结转：守恒成立
        com.gzhu.admission.statewriter.cmd.TransferCmd ok = new com.gzhu.admission.statewriter.cmd.TransferCmd();
        ok.setRunId(1L);
        ok.setFromPlanId(1101L);
        ok.setToPlanId(1301L);
        ok.setAmount(1);
        writer.transfer(ok);
        SystemInvariants invariants = new SystemInvariants(catalog, writer);
        assertTrue(invariants.checkQuotaConservation().isEmpty(), "正常结转不应被判违规");

        // 模拟落库层把金额写错：往流水里追加一条「声称转 3」的记录，但余额没有相应增加
        java.lang.reflect.Field transfersField = InMemoryStateWriter.class.getDeclaredField("transfers");
        transfersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<InMemoryStateWriter.TransferRecord> transfers =
                (List<InMemoryStateWriter.TransferRecord>) transfersField.get(writer);
        transfers.add(new InMemoryStateWriter.TransferRecord(1L, 1201L, 1301L, 3, List.of()));

        List<String> violations = new SystemInvariants(catalog, writer).checkQuotaConservation();
        assertTrue(violations.stream().anyMatch(v -> v.contains("R-L04") && v.contains("1301")),
                "流水与余额不一致必须被 R-L04 抓到：" + violations);
    }

    @Test
    @DisplayName("R-L05 抓错：汇总数与明细不一致必须被判违规")
    void catchesSummaryMismatch() {
        ScenarioCatalog catalog = mixedCatalog();
        InMemoryStateWriter writer = InMemoryStateWriter.seeded(catalog);
        writer.admit(admitCmd(1L, 1L, 1301L, 3, 1, 1));
        SystemInvariants invariants = new SystemInvariants(catalog, writer);
        // 未调用 finish 时 summary 为 null：只校验「明细 vs 记录数」，此时应通过
        assertTrue(invariants.checkSummaryConsistent().isEmpty());

        // 用错误汇总 finish 会被替身 S6 复核拦住
        com.gzhu.admission.statewriter.cmd.RunSummary bad = new com.gzhu.admission.statewriter.cmd.RunSummary();
        bad.setAdmittedCount(9L);
        org.junit.jupiter.api.Assertions.assertThrows(
                com.gzhu.admission.statewriter.StateWriteException.class,
                () -> writer.finish(1L, bad),
                "R-L05：汇总与明细不一致时 finish 必须拒绝");
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static AdmitCmd admitCmd(long runId, long studentId, long planId, int batch, int choiceOrder, long admitSeq) {
        AdmitCmd cmd = new AdmitCmd();
        cmd.setRunId(runId);
        cmd.setStudentId(studentId);
        cmd.setPlanId(planId);
        cmd.setBatch(batch);
        cmd.setChoiceOrder(choiceOrder);
        cmd.setAdmitSeq(admitSeq);
        cmd.setGradLevel(1);
        cmd.setChoiceRound(choiceOrder);
        return cmd;
    }
}
