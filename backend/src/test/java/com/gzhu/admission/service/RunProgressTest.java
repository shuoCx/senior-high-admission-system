package com.gzhu.admission.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 投档进度推导口径测试（契约 §6「状态+进度：当前批次/轮次、已录人数」）。
 *
 * <p>进度必须由<b>真实投档日志</b>推导，不得出现假进度：
 * 「当前批次/轮次」= 日志中出现过的最大 (batch, choice_round)，
 * 「进度百分比」= 已完成轮次 / 总轮次（R-D01：一批 1、二批 3、三批 6、四批 6，共 16 轮）。</p>
 */
class RunProgressTest {

    @Test
    @DisplayName("总轮次为 16（R-D01：一批 1 + 二批 3 + 三批 6 + 四批 6）")
    void totalRoundsIs16() {
        assertEquals(16, RunProgress.totalRounds());
    }

    @Test
    @DisplayName("无投档痕迹且未完成：进度为空、百分比 0")
    void emptyWhenNoLog() {
        RunProgress.Snapshot s = RunProgress.of(null, null, 1);
        assertNull(s.currentBatch());
        assertNull(s.currentRound());
        assertEquals(0, s.progressPercent());
    }

    @Test
    @DisplayName("无投档痕迹但已完成：视为跑完全部轮次，100%")
    void finishedWithoutLogIs100() {
        RunProgress.Snapshot s = RunProgress.of(null, null, 2);
        assertEquals(4, s.currentBatch());
        assertEquals(6, s.currentRound());
        assertEquals(100, s.progressPercent());
    }

    @Test
    @DisplayName("一批第 1 轮：进度 = 1/16 = 6%")
    void batch1Round1() {
        RunProgress.Snapshot s = RunProgress.of(1, 1, 1);
        assertEquals(1, s.currentBatch());
        assertEquals(1, s.currentRound());
        assertEquals(6, s.progressPercent());
    }

    @Test
    @DisplayName("二批第 3 轮：已完成 1(一批) + 3(二批) = 4/16 = 25%")
    void batch2Round3() {
        RunProgress.Snapshot s = RunProgress.of(2, 3, 1);
        assertEquals(2, s.currentBatch());
        assertEquals(3, s.currentRound());
        assertEquals(25, s.progressPercent());
    }

    @Test
    @DisplayName("三批第 1 轮：已完成 1+3+1 = 5/16 = 31%")
    void batch3Round1() {
        RunProgress.Snapshot s = RunProgress.of(3, 1, 1);
        assertEquals(3, s.currentBatch());
        assertEquals(1, s.currentRound());
        assertEquals(31, s.progressPercent());
    }

    @Test
    @DisplayName("四批第 6 轮（终点）：16/16 = 100%")
    void batch4Round6() {
        RunProgress.Snapshot s = RunProgress.of(4, 6, 1);
        assertEquals(4, s.currentBatch());
        assertEquals(6, s.currentRound());
        assertEquals(100, s.progressPercent());
    }

    @Test
    @DisplayName("完成态：无论日志停在哪一轮，进度恒为 100%")
    void finishedAlways100() {
        RunProgress.Snapshot s = RunProgress.of(2, 1, 2);
        assertEquals(2, s.currentBatch());
        assertEquals(1, s.currentRound());
        assertEquals(100, s.progressPercent());
    }

    @Test
    @DisplayName("失败态：保留真实停点，进度按停点计算（用于定位失败在哪一批哪一轮）")
    void failedKeepsRealPosition() {
        RunProgress.Snapshot s = RunProgress.of(3, 2, 3);
        assertEquals(3, s.currentBatch());
        assertEquals(2, s.currentRound());
        // 已完成 1+3+2 = 6/16 = 38%
        assertEquals(38, s.progressPercent());
    }

    @Test
    @DisplayName("越界坐标被夹紧，不产生非法百分比")
    void clampsOutOfRange() {
        RunProgress.Snapshot s = RunProgress.of(9, 99, 1);
        assertEquals(4, s.currentBatch());
        assertEquals(6, s.currentRound());
        assertEquals(100, s.progressPercent());
        // 坐标为 0 时夹到最小值 (1,1)，进度不低于 0
        RunProgress.Snapshot zero = RunProgress.of(0, 0, 1);
        assertEquals(1, zero.currentBatch());
        assertEquals(1, zero.currentRound());
        assertEquals(6, zero.progressPercent());
    }
}
