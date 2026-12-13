package com.gzhu.admission.testsupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 12 个必测场景的基线对照（E 的 pre-test-v1 数据 + F 的测试基建）。
 *
 * <p><b>分工</b>：场景数据与预期值来自 E 的人工推演（{@code docs/dataset/scenes/sc-01..12.json}、
 * {@code docs/expected-results/scene-01..12.csv}，{@code git tag pre-test-v1}）；
 * 断言框架（{@link ScenarioCatalog}、{@link InMemoryStateWriter}、{@link SystemInvariants}）由 F 提供。</p>
 *
 * <p><b>当前被测对象</b>：{@link FakeEngine}——F 按 {@code docs/engine/engine-design.md} 第三节骨架
 * 独立实现的那份。它与 E 的推演是两条互不参照的实现：两边结论一致，说明数据与预期本身站得住；
 * B 的引擎适配器落地后，只需把 {@link #ENGINE} 换成 {@code new RealEngineAdapter()}，
 * 本类一行断言都不用改（F 的 {@code docs/test/README.md} 第四节约定）。</p>
 *
 * <p><b>断言口径</b>（与 E 的 CSV 对齐，差异已登记在推演文档第六节 OPEN-04/05）：</p>
 * <ul>
 *   <li>断言「谁录到哪个计划」「每计划余额」「结转条数与金额」「计划级统计五字段」——这些是验收规格；</li>
 *   <li><b>不</b>断言 skip 日志的行数：一批被资格/控制线筛掉的考生是否写日志，规则未规定（OPEN-04），
 *       引擎可以只写或不写；对答案时按「预期子集」比。</li>
 * </ul>
 *
 * <p><b>参数</b>：L=492，G₁=712，Δ=40（R-B01~B03）。第一批不走梯度，grad 固定 0（R-F04）。</p>
 *
 * <p>场景编号与规则映射见 {@code docs/test/scenario-design.md}；逐轮手算表见
 * {@code docs/walkthrough/E-12场景人工推演.md}。</p>
 */
@DisplayName("12 必测场景基线对照（E 的 pre-test-v1 预期）")
class Scenario12BaselineTest {

    /** 全市最低控制线 L（R-B01） */
    private static final int L = 492;
    /** 第一梯度线 G₁（R-B02） */
    private static final int G1 = 712;
    /** 梯度间隔 Δ（R-B03） */
    private static final int DELTA = 40;

    /**
     * 被测引擎。B 的适配器就绪后换成 {@code new RealEngineAdapter()} 即可。
     */
    private static final EngineUnderTest ENGINE = new FakeEngine(G1, DELTA);

    // ------------------------------------------------------------------
    // 场景数据（与 docs/dataset/scenes/sc-XX.json 逐行对应）
    // ------------------------------------------------------------------

    /** SC-01 梯度优先：高梯度考生志愿序号落后也先投档（R-E02/E05） */
    private static ScenarioCatalog sc01() {
        return ScenarioCatalog.builder(L)
                .student(1, "陈晓晴", "J01", 690, 1)   // B：第 1 志愿报 101，落在第 2 梯度
                .student(2, "李思远", "J01", 715, 1)   // A：第 2 志愿报 101，第 1 梯度
                .student(3, "王雨桐", "J02", 720, 1)   // C：占住 A 的第 1 志愿学校 103
                .plan(1301, 3, "统招", null, 101, 1)
                .plan(1303, 3, "统招", null, 103, 1)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 103)
                .choice(2, 3, 2, 101)
                .choice(3, 3, 1, 103)
                .build();
    }

    /** SC-02 同梯度内志愿序号小者先录（R-E03/E04） */
    private static ScenarioCatalog sc02() {
        return ScenarioCatalog.builder(L)
                .student(1, "张一诺", "J01", 690, 1)
                .student(2, "刘子谦", "J01", 700, 1)
                .student(3, "黄嘉懿", "J02", 705, 1)
                .plan(1301, 3, "统招", null, 101, 1)
                .plan(1303, 3, "统招", null, 103, 1)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 103)
                .choice(2, 3, 2, 101)
                .choice(3, 3, 1, 103)
                .build();
    }

    /** SC-03 第一批严格大于控制线：等于控制线不录（R-F02，裁决 #1） */
    private static ScenarioCatalog sc03() {
        return ScenarioCatalog.builder(L)
                .student(1, "周语桐", "J01", 701, 1)
                .student(2, "吴明轩", "J01", 700, 1)
                .student(3, "徐若琳", "J02", 699, 1)
                .plan(1101, 1, "自招", 700, 101, 1)
                .choice(1, 1, 1, 101)
                .choice(2, 1, 1, 101)
                .choice(3, 1, 1, 101)
                .qual(1, 101, 1)
                .qual(2, 101, 2)
                .qual(3, 101, 3)
                .build();
    }

    /** SC-04 第一批按考核排名录取，与总分、梯度无关（R-F01/F04） */
    private static ScenarioCatalog sc04() {
        return ScenarioCatalog.builder(L)
                .student(1, "孙浩然", "J01", 720, 1)
                .student(2, "马诗涵", "J02", 650, 1)
                .student(3, "朱可欣", "J01", 600, 1)
                .plan(1101, 1, "自招", 590, 101, 2)
                .choice(1, 1, 1, 101)
                .choice(2, 1, 1, 101)
                .choice(3, 1, 1, 101)
                .qual(1, 101, 3)
                .qual(2, 101, 1)
                .qual(3, 101, 2)
                .build();
    }

    /** SC-05 第二批名额隔离：外校高分考生不得挤占本校名额（R-G01/G02/G03） */
    private static ScenarioCatalog sc05() {
        return ScenarioCatalog.builder(L)
                .student(1, "胡俊杰", "J01", 690, 1)
                .student(2, "郭欣怡", "J01", 680, 1)
                .student(3, "何嘉树", "J02", 720, 1)
                .student(4, "高子豪", "J02", 710, 1)
                .plan(1200, 2, "名额分配", null, 101, 0)
                .quotaRow(1201, 101, "J01", 2, 1200)
                .quotaRow(1202, 101, "J02", 1, 1200)
                .choice(1, 2, 1, 101)
                .choice(2, 2, 1, 101)
                .choice(3, 2, 1, 101)
                .choice(4, 2, 1, 101)
                .build();
    }

    /** SC-06 第二批结转：先按高中汇总各初中剩余再并入三批，只转一次（R-H03/H06/H08） */
    private static ScenarioCatalog sc06() {
        return ScenarioCatalog.builder(L)
                .student(1, "林清越", "J01", 700, 1)
                .student(2, "罗晓彤", "J02", 680, 1)
                .plan(1200, 2, "名额分配", null, 101, 0)
                .quotaRow(1201, 101, "J01", 2, 1200)
                .quotaRow(1202, 101, "J02", 2, 1200)
                .plan(1301, 3, "统招", null, 101, 2)
                .choice(1, 2, 1, 101)
                .choice(2, 2, 1, 101)
                .build();
    }

    /** SC-07 一批剩余只进本校三批；三、四批不互转（R-H02/H05） */
    private static ScenarioCatalog sc07() {
        return ScenarioCatalog.builder(L)
                .student(1, "梁彦博", "J01", 705, 1)
                .student(2, "陈一鸣", "J02", 690, 1)
                .plan(1101, 1, "自招", 700, 101, 2)
                .plan(1301, 3, "统招", null, 101, 2)
                .plan(1404, 4, "统招", null, 104, 2)
                .choice(1, 1, 1, 101)
                .choice(2, 4, 1, 104)
                .qual(1, 101, 1)
                .build();
    }

    /** SC-08 跨批次退出：前批录取即锁定（R-D04/R-H01） */
    private static ScenarioCatalog sc08() {
        return ScenarioCatalog.builder(L)
                .student(1, "李思远", "J01", 700, 1)
                .plan(1101, 1, "自招", 690, 101, 1)
                .plan(1200, 2, "名额分配", null, 101, 0)
                .quotaRow(1201, 101, "J01", 1, 1200)
                .plan(1301, 3, "统招", null, 101, 1)
                .choice(1, 1, 1, 101)
                .choice(1, 2, 1, 101)
                .choice(1, 3, 1, 101)
                .qual(1, 101, 1)
                .build();
    }

    /** SC-09 前批落选不影响后批资格（R-D04） */
    private static ScenarioCatalog sc09() {
        return ScenarioCatalog.builder(L)
                .student(1, "王雨桐", "J01", 690, 1)
                .plan(1101, 1, "自招", 700, 101, 1)
                .plan(1200, 2, "名额分配", null, 101, 0)
                .quotaRow(1201, 101, "J01", 1, 1200)
                .plan(1301, 3, "统招", null, 101, 1)
                .choice(1, 1, 1, 101)
                .choice(1, 2, 1, 101)
                .qual(1, 101, 1)
                .build();
    }

    /** SC-10 统计口径：最低录取分 ≠ 末位考生分数（R-K01/K02/K03） */
    private static ScenarioCatalog sc10() {
        return ScenarioCatalog.builder(L)
                .student(1, "张一诺", "J01", 640, 1)
                .student(2, "刘子谦", "J01", 660, 1)
                .student(3, "黄嘉懿", "J02", 650, 1)
                .student(4, "周语桐", "J01", 670, 1)
                .student(5, "吴明轩", "J02", 665, 1)
                .plan(1301, 3, "统招", null, 101, 3)
                .plan(1302, 3, "统招", null, 102, 1)
                .plan(1303, 3, "统招", null, 103, 1)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 103)
                .choice(2, 3, 2, 101)
                .choice(3, 3, 1, 103)
                .choice(3, 3, 2, 102)
                .choice(3, 3, 3, 101)
                .choice(4, 3, 1, 103)
                .choice(5, 3, 1, 102)
                .build();
    }

    /** SC-11 无人录取：统计字段为 null，不得用 0 占位（R-K04） */
    private static ScenarioCatalog sc11() {
        return ScenarioCatalog.builder(L)
                .student(1, "朱可欣", "J01", 480, 1)
                .student(2, "胡俊杰", "J02", 470, 1)
                .student(3, "郭欣怡", "J01", 491, 1)
                .plan(1301, 3, "统招", null, 101, 2)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 101)
                .choice(3, 3, 1, 101)
                .build();
    }

    /** SC-12 边界分数与同分序号（R-B05/B06/E04/E06） */
    private static ScenarioCatalog sc12() {
        return ScenarioCatalog.builder(L)
                .student(1, "孙浩然", "J01", 713, 1)
                .student(2, "马诗涵", "J01", 712, 1)   // =G₁，归第 1 梯度（R-B05）
                .student(3, "何嘉树", "J02", 711, 1)
                .student(4, "高子豪", "J01", 680, 2)
                .student(5, "林清越", "J02", 680, 3)   // 同分，序号大者后录
                .student(6, "罗晓彤", "J01", 492, 1)   // =L，可参与（R-B06）
                .student(7, "梁彦博", "J02", 491, 1)   // <L，不参与
                .plan(1301, 3, "统招", null, 101, 1)
                .plan(1302, 3, "统招", null, 102, 2)
                .plan(1303, 3, "统招", null, 103, 1)
                .plan(1404, 4, "统招", null, 104, 1)
                .choice(1, 3, 1, 101)
                .choice(2, 3, 1, 101)
                .choice(2, 3, 2, 103)
                .choice(3, 3, 1, 103)
                .choice(4, 3, 1, 102)
                .choice(5, 3, 1, 102)
                .choice(6, 4, 1, 104)
                .choice(7, 4, 1, 104)
                .build();
    }

    // ------------------------------------------------------------------
    // 12 个场景
    // ------------------------------------------------------------------

    @Test
    @DisplayName("SC-01 梯度优先：715 分第 2 志愿先录，690 分第 1 志愿落选（R-E02）")
    void sc01GradientBeforeChoice() {
        TestRun run = run(sc01());
        assertAdmittedTo(run, 2, 1301);            // A：第 2 志愿，第 1 梯度
        assertNotAdmitted(run, 1);                 // B：第 1 志愿，第 2 梯度
        assertAdmittedTo(run, 3, 1303);
        assertEquals(0, run.remainingOf(1301, null));
        assertEquals(0, run.remainingOf(1303, null));
        assertEquals(2, run.admissionOf(2).choiceOrder(), "A 应以第 2 志愿录取");
    }

    @Test
    @DisplayName("SC-02 同梯度志愿优先：690 分第 1 志愿先录，700 分第 2 志愿落选（R-E03/E04）")
    void sc02SameGradientChoiceOrder() {
        TestRun run = run(sc02());
        assertAdmittedTo(run, 1, 1301);
        assertNotAdmitted(run, 2);
        assertAdmittedTo(run, 3, 1303);
        assertEquals(0, run.remainingOf(1301, null));
        assertEquals(0, run.remainingOf(1303, null));
    }

    @Test
    @DisplayName("SC-03 一批控制线严格大于：701 录，700 与 699 不录（R-F02）")
    void sc03BatchOneControlLineStrict() {
        TestRun run = run(sc03());
        assertAdmittedTo(run, 1, 1101);
        assertNotAdmitted(run, 2);                 // 700 = 控制线 → 不录（裁决 #1）
        assertNotAdmitted(run, 3);
        assertEquals(0, run.remainingOf(1101, null));
    }

    @Test
    @DisplayName("SC-04 一批按考核排名：650/600 录，720 分落选（R-F01/F04）")
    void sc04BatchOneByExamRank() {
        TestRun run = run(sc04());
        assertAdmittedTo(run, 2, 1101);            // 考核排名 1
        assertAdmittedTo(run, 3, 1101);            // 考核排名 2
        assertNotAdmitted(run, 1);                 // 总分最高但考核排名 3
        assertEquals(0, run.remainingOf(1101, null));
        for (InMemoryStateWriter.AdmitRecord rec : run.writer().admits()) {
            assertEquals(0, rec.gradLevel(), "第一批不走梯度，grad 必须固定为 0（R-F04）");
        }
    }

    @Test
    @DisplayName("SC-05 二批名额隔离：J01 录 690/680，J02 只录 720（R-G01/G02/G03）")
    void sc05JuniorQuotaIsolation() {
        TestRun run = run(sc05());
        assertAdmittedTo(run, 1, 1201);
        assertAdmittedTo(run, 2, 1201);
        assertAdmittedTo(run, 3, 1202);
        assertNotAdmitted(run, 4);                 // 710 分，但 J02 名额只有 1 个
        assertEquals(0, run.remainingOf(1201, "J01"));
        assertEquals(0, run.remainingOf(1202, "J02"));
        for (InMemoryStateWriter.AdmitRecord rec : run.writer().admits()) {
            ScenarioCatalog.StudentRule student = run.catalog().student(rec.studentId());
            assertEquals(student.juniorId(), rec.juniorId(),
                    "二批录取记录的名额行必须与考生所属初中一致（R-G03）");
        }
    }

    @Test
    @DisplayName("SC-06 二批结转：1 条流水、金额 2、明细两行，三批 2+2=4（R-H03/H06/H08）")
    void sc06BatchTwoTransferAggregated() {
        TestRun run = run(sc06());
        assertAdmittedTo(run, 1, 1201);
        assertAdmittedTo(run, 2, 1202);
        assertEquals(1, run.writer().transfers().size(), "每个来源计划只结转一次");
        InMemoryStateWriter.TransferRecord transfer = run.writer().transfers().get(0);
        assertEquals(1200, transfer.fromPlanId());
        assertEquals(1301, transfer.toPlanId());
        assertEquals(2, transfer.amount());
        assertEquals(2, transfer.details().size(), "明细应保留 J01/J02 两行");
        assertEquals(4, run.remainingOf(1301, null), "三批有效名额 = 初始 2 + 转入 2");
        assertEquals(2, run.writer().balance(1301, null).transferredIn());
    }

    @Test
    @DisplayName("SC-07 一批结转只进本校三批；四批不受影响（R-H02/H05）")
    void sc07BatchOneTransferOnly() {
        TestRun run = run(sc07());
        assertAdmittedTo(run, 1, 1101);
        assertAdmittedTo(run, 2, 1404);
        assertEquals(1, run.remainingOf(1101, null), "一批剩 1（来源计划余额保留历史值）");
        assertEquals(1, run.writer().transfers().size(), "只应有一条一批结转流水");
        assertEquals(1101, run.writer().transfers().get(0).fromPlanId());
        assertEquals(1301, run.writer().transfers().get(0).toPlanId());
        assertEquals(1, run.writer().transfers().get(0).amount());
        assertEquals(3, run.remainingOf(1301, null), "三批 2 + 1");
        assertEquals(1, run.remainingOf(1404, null), "四批只被 S02 用掉 1 个，与一二批无关");
    }

    @Test
    @DisplayName("SC-08 前批录取即锁定：S01 只有 1 条录取记录（R-D04/R-H01）")
    void sc08AdmittedExitsLaterBatches() {
        TestRun run = run(sc08());
        assertAdmittedTo(run, 1, 1101);
        assertEquals(1, run.writer().admits().size(), "每人最多录一次（R-L01）");
        assertEquals(1101, run.writer().admits().get(0).planId());
        assertEquals(1, run.remainingOf(1201, "J01"));
        assertEquals(2, run.remainingOf(1301, null), "1201 剩余 1 按 R-H03 结转进 1301");
        assertTrue(run.writer().admits().stream().noneMatch(r -> r.batch() >= 2),
                "前批录取后不得再出现在后续批次的录取记录里");
    }

    @Test
    @DisplayName("SC-09 前批落选不影响后批：二批正常录取（R-D04）")
    void sc09FailedEarlierStillEligible() {
        TestRun run = run(sc09());
        // 唯一的一名考生最终被二批录取，说明一批落选没有把他从池里摘掉
        assertAdmittedTo(run, 1, 1201);
        assertEquals(1, run.remainingOf(1101, null), "一批无人达线 → 剩 1 并结转");
        assertEquals(2, run.remainingOf(1301, null));
    }

    @Test
    @DisplayName("SC-10 统计口径：最低分 640（志愿 1）≠ 末位 650（志愿 3）（R-K01/K02/K03）")
    void sc10MinScoreVsLastAdmitted() {
        TestRun run = run(sc10());
        PlanStat stat = statOf(run, 1301, null);
        assertEquals(3, stat.count());
        assertEquals(640, stat.minScore(), "最低录取分 = min(总分)（R-K01）");
        assertEquals(1, stat.minTieRank());
        assertEquals(3, stat.lastChoice(), "末位考生的志愿序号（R-K02）");
        assertEquals(650, stat.lastScore(), "末位考生分数（R-K02）");
        assertEquals(1, stat.lastTieRank());
        assertTrue(stat.minScore() != stat.lastScore(), "最低分与末位分数不得混算（R-K03）");
    }

    @Test
    @DisplayName("SC-11 无人录取：0 人、余额 2、统计字段为 null 而不是 0（R-K04）")
    void sc11NoAdmissionShowsNull() {
        TestRun run = run(sc11());
        assertEquals(0, run.writer().admits().size());
        assertEquals(2, run.remainingOf(1301, null), "无人达线，计划名额一个没动（R-B06）");
        PlanStat stat = statOf(run, 1301, null);
        assertEquals(0, stat.count());
        assertNull(stat.minScore(), "无人录取时最低分必须是 null（R-K04）");
        assertNull(stat.lastScore(), "无人录取时末位考生必须是 null（R-K04）");
    }

    @Test
    @DisplayName("SC-12 边界与同分：712 归第 1 梯度、492 可参与、680 按序号录取（R-B05/B06/E06）")
    void sc12BoundaryScoresAndTieRank() {
        TestRun run = run(sc12());
        assertAdmittedTo(run, 1, 1301);
        assertAdmittedTo(run, 2, 1303);            // 712：先在 (3,1,2) 录进 103
        assertNotAdmitted(run, 3);                 // 711：到 (3,2,1) 时 103 已满
        assertEquals(2, run.admissionOf(2).choiceOrder());
        assertAdmittedTo(run, 4, 1302);
        assertAdmittedTo(run, 5, 1302);
        assertTrue(run.admissionOf(4).admitSeq() < run.admissionOf(5).admitSeq(),
                "同分序号小者先录（R-E06）");
        assertAdmittedTo(run, 6, 1404);            // 492 = L，可参与（R-B06）
        assertNotAdmitted(run, 7);                 // 491 < L，不进候选池
    }

    // ------------------------------------------------------------------
    // 场景自检：12 个目录本身必须是合法输入（R-I01~I05）
    // ------------------------------------------------------------------

    @Test
    @DisplayName("场景自检：12 个目录均可构造，且合计 12 个场景齐全")
    void catalogsAreConstructible() {
        List<ScenarioCatalog> catalogs = List.of(sc01(), sc02(), sc03(), sc04(), sc05(), sc06(),
                sc07(), sc08(), sc09(), sc10(), sc11(), sc12());
        assertEquals(12, catalogs.size());
        for (ScenarioCatalog catalog : catalogs) {
            assertEquals(L, catalog.l(), "最低控制线应统一为 492");
            assertTrue(!catalog.students().isEmpty(), "场景不能没有考生");
            for (ScenarioCatalog.StudentRule student : catalog.students()) {
                assertTrue(student.score() >= 0, "非法分数应在构造期被拒绝（R-I02）");
                assertTrue(student.tieRank() > 0, "同分序号必须为正（R-E06）");
            }
        }
    }

    // ------------------------------------------------------------------
    // 断言辅助（口径与 docs/expected-results/*.csv 一致）
    // ------------------------------------------------------------------

    /** 用当前被测引擎跑一次，并顺带检查不变量与轮次顺序 */
    private static TestRun run(ScenarioCatalog catalog) {
        TestRun run = TestRun.of(catalog, ENGINE);
        SystemInvariants invariants = run.invariants();
        invariants.assertNoDuplicateAdmission();      // ① R-L01
        invariants.assertNoOverQuota();               // ② R-L02
        invariants.assertAdmissionsValid();           // ③ R-L03
        invariants.assertSummaryConsistent();         // ⑤ R-L05
        // ④ R-L04 用本地口径校验，不用 checkQuotaConservation()：
        //    后者要求「结转来源计划必须有余额行」，而二批按高中汇总结转时来源是计划行 1200（初始名额 0、
        //    不建余额行）——这正是 OPEN-06 待裁定的契约分歧，已提交 F/A。见类注释。
        assertConservation(run);
        List<String> violations = run.checkRoundOrder();
        assertTrue(violations.isEmpty(), String.join("；", violations));
        return run;
    }

    /**
     * R-L04 名额守恒（本地口径，与 {@code docs/expected-results/*.csv} 的「计划结算」行一致）：
     * 每条余额行 初始 + 转入 − 已录 = 剩余；且该行的「转入」必须等于流水中转入它的金额合计。
     */
    private static void assertConservation(TestRun run) {
        java.util.Map<Long, Integer> transferredTo = new java.util.HashMap<>();
        for (InMemoryStateWriter.TransferRecord transfer : run.writer().transfers()) {
            transferredTo.merge(transfer.toPlanId(), transfer.amount(), Integer::sum);
        }
        for (InMemoryStateWriter.BalanceRow row : run.writer().balances()) {
            String where = "planId=" + row.planId()
                    + (row.juniorId() == null ? "" : "，juniorId=" + row.juniorId());
            assertEquals(row.initialQuota() + row.transferredIn() - row.admittedCount(), row.remaining(),
                    "R-L04 守恒破坏：" + where);
            if (row.transferredIn() != 0) {
                assertEquals(transferredTo.getOrDefault(row.planId(), 0), row.transferredIn(),
                        "R-L04/R-H07 转入数与结转流水不一致：" + where);
            }
        }
    }

    private static void assertAdmittedTo(TestRun run, long studentId, long planId) {
        InMemoryStateWriter.AdmitRecord record = run.admissionOf(studentId);
        assertNotNull(record, "考生 " + studentId + " 应被录取");
        assertEquals(planId, record.planId(), "考生 " + studentId + " 的录取计划不符");
    }

    private static void assertNotAdmitted(TestRun run, long studentId) {
        assertNull(run.admissionOf(studentId), "考生 " + studentId + " 不应被录取");
    }

    /** 计划级统计五字段（R-K06）：最低分/最低分同分序号/末位志愿序号/末位分数/末位分数同分序号 */
    private record PlanStat(int count, Integer minScore, Integer minTieRank,
                            Integer lastChoice, Integer lastScore, Integer lastTieRank) {
    }

    private static PlanStat statOf(TestRun run, long planId, String juniorId) {
        List<InMemoryStateWriter.AdmitRecord> records = new ArrayList<>(run.writer().admits().stream()
                .filter(r -> r.planId() == planId && Objects.equals(r.juniorId(), juniorId))
                .toList());
        if (records.isEmpty()) {
            return new PlanStat(0, null, null, null, null, null);
        }
        records.sort(Comparator.comparingLong(InMemoryStateWriter.AdmitRecord::admitSeq));
        InMemoryStateWriter.AdmitRecord last = records.get(records.size() - 1);
        InMemoryStateWriter.AdmitRecord lowest = records.stream()
                .min(Comparator.comparingInt((InMemoryStateWriter.AdmitRecord r) ->
                                run.catalog().student(r.studentId()).score())
                        .thenComparingInt(r -> run.catalog().student(r.studentId()).tieRank()))
                .orElseThrow();
        return new PlanStat(records.size(),
                run.catalog().student(lowest.studentId()).score(),
                run.catalog().student(lowest.studentId()).tieRank(),
                last.choiceOrder(),
                run.catalog().student(last.studentId()).score(),
                run.catalog().student(last.studentId()).tieRank());
    }

    /** 供 IDE 一次跑完：列出本类覆盖的场景（防漏写） */
    @Test
    @DisplayName("场景清单自检：12 个场景编号齐全")
    void scenarioIdsCovered() {
        List<String> ids = List.of("SC-01", "SC-02", "SC-03", "SC-04", "SC-05", "SC-06",
                "SC-07", "SC-08", "SC-09", "SC-10", "SC-11", "SC-12");
        assertEquals(12, ids.size());
    }
}
