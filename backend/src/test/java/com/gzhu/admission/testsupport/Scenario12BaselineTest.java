package com.gzhu.admission.testsupport;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * 12 个必测场景的基线对照（骨架）。
 *
 * <p>状态：<b>暂挂</b>（{@link Disabled}）。原因不是「做不了」，而是<b>验收规格书还没封版</b>：
 * 规划书要求 E 的人工推演「先于引擎完成并封版打 Git tag」，再用它当验收规格书。
 * 现在仓库里还没有 E 的小数据集与 12 场景推演文档，此时把预期值写死在测试里，
 * 等于用 F 的猜测代替 E 的推演——正好违反「不得用系统输出反充人工预期」的口头约定。</p>
 *
 * <p>启用步骤（E 的推演封版后）：</p>
 * <ol>
 *   <li>把 E 的小数据集按 {@link ScenarioCatalog} 的链式写法落成 12 个方法；</li>
 *   <li>每个方法里标好预期：录取名单、每计划剩余、结转条数；</li>
 *   <li>把 {@code run(...)} 里的 {@link FakeEngine} 换成 B 的 {@code EngineUnderTest} 适配器；</li>
 *   <li>删掉类上的 {@link Disabled}，逐个场景对答案。</li>
 * </ol>
 *
 * <p>场景编号与断言清单见 {@code docs/test/scenario-design.md}（SC-01…SC-12）。</p>
 */
@Disabled("等 E 的 12 场景人工推演封版后启用；当前不编造预期值")
@DisplayName("12 必测场景基线对照（暂挂，等 E 推演封版）")
class Scenario12BaselineTest {

    /** 占位断言：等 E 的推演文档到位后替换为具体预期 */
    private static void pendingExpectedFromE(String scenarioId) {
        fail(scenarioId + "：等待 E 的小数据集与人工推演（封版后填入预期名单与余额）");
    }

    @Test
    @DisplayName("SC-01 梯度优先：高分低志愿 vs 低分高志愿（R-E02）")
    void sc01GradientBeforeChoice() {
        pendingExpectedFromE("SC-01");
    }

    @Test
    @DisplayName("SC-02 同梯度志愿优先（R-E03）")
    void sc02SameGradientChoiceOrder() {
        pendingExpectedFromE("SC-02");
    }

    @Test
    @DisplayName("SC-03 一批控制线严格大于（R-F02 裁决 #1）")
    void sc03BatchOneControlLineStrict() {
        pendingExpectedFromE("SC-03");
    }

    @Test
    @DisplayName("SC-04 一批按考核排名、不走梯度（R-F01/F04）")
    void sc04BatchOneByExamRank() {
        pendingExpectedFromE("SC-04");
    }

    @Test
    @DisplayName("SC-05 第二批名额隔离（R-G01/G02/G03）")
    void sc05JuniorQuotaIsolation() {
        pendingExpectedFromE("SC-05");
    }

    @Test
    @DisplayName("SC-06 第二批结转：先汇总再并入三批（R-H03/H06/H08）")
    void sc06BatchTwoTransferAggregated() {
        pendingExpectedFromE("SC-06");
    }

    @Test
    @DisplayName("SC-07 一批结转与三、四批不互转（R-H02/H05）")
    void sc07BatchOneTransferOnly() {
        pendingExpectedFromE("SC-07");
    }

    @Test
    @DisplayName("SC-08 跨批次退出：前批录取即锁定（R-D04/R-H01）")
    void sc08AdmittedExitsLaterBatches() {
        pendingExpectedFromE("SC-08");
    }

    @Test
    @DisplayName("SC-09 前批落选不影响后批（R-D04）")
    void sc09FailedEarlierStillEligible() {
        pendingExpectedFromE("SC-09");
    }

    @Test
    @DisplayName("SC-10 统计口径：最低分 ≠ 末位考生分数（R-K01/K02/K03）")
    void sc10MinScoreVsLastAdmitted() {
        pendingExpectedFromE("SC-10");
    }

    @Test
    @DisplayName("SC-11 无人录取显示「无」而不是 0（R-K04）")
    void sc11NoAdmissionShowsNull() {
        pendingExpectedFromE("SC-11");
    }

    @Test
    @DisplayName("SC-12 边界分数与同分序号（R-B05/B06/E06）")
    void sc12BoundaryScoresAndTieRank() {
        pendingExpectedFromE("SC-12");
    }

    /** 供 IDE 一次跑完：列出本类覆盖的场景（防漏写） */
    @Test
    @DisplayName("场景清单自检：12 个场景编号齐全")
    void scenarioIdsCovered() {
        List<String> ids = List.of("SC-01", "SC-02", "SC-03", "SC-04", "SC-05", "SC-06",
                "SC-07", "SC-08", "SC-09", "SC-10", "SC-11", "SC-12");
        if (ids.size() != 12) {
            fail("必须正好 12 个场景");
        }
    }
}
