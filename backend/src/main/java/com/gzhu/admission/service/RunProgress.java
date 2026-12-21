package com.gzhu.admission.service;

/**
 * 投档进度推导（契约 §6「状态+进度：当前批次/轮次、已录人数」）。
 *
 * <p>进度口径<b>完全由规则推导</b>，不引入任何与投档无关的估算：</p>
 * <ul>
 *   <li>一轮 =「某批次 × 某志愿序号」的一次投档遍历（R-D01 志愿上限：
 *       一批 1 个、二批 3 个、三批 6 个、四批 6 个），四个批次共 16 轮；</li>
 *   <li>当前进度位置 = {@code admission_log} 中实际出现过的最大
 *       {@code (batch, choice_round)}，即引擎真实推进到的那一轮；</li>
 *   <li>百分比 = 已完成轮次数 / 总轮次数，<b>完成态恒为 100%</b>。</li>
 * </ul>
 *
 * <p><b>为什么不用梯度档数算进度</b>：梯度档数取决于本次 run 存档的
 * G1/Δ/L（R-B02/B03），而 {@code admission_log.grad_level} 只在二至四批写，
 * 且一批走考核排名不走梯度（R-F01）。用「批次 × 志愿序号」这一坐标，
 * 既与日志字段一一对应，又不依赖 run 参数，失败定位时也能直接读出
 * 「停在哪一批哪一轮」。</p>
 */
public final class RunProgress {

    /** R-D01：各批次志愿上限（一批 1 / 二批 3 / 三批 6 / 四批 6） */
    private static final int[] MAX_CHOICES = {0, 1, 3, 6, 6};

    /** 批次总数（1~4） */
    private static final int BATCH_COUNT = 4;

    /** 进度推导结果 */
    public record Snapshot(Integer currentBatch, Integer currentRound, Integer progressPercent) {
    }

    /** 无任何投档痕迹时的进度（尚未产生日志） */
    public static final Snapshot EMPTY = new Snapshot(null, null, 0);

    private RunProgress() {
    }

    /** 全部轮次总数（16 轮，R-D01） */
    public static int totalRounds() {
        int total = 0;
        for (int batch = 1; batch <= BATCH_COUNT; batch++) {
            total += MAX_CHOICES[batch];
        }
        return total;
    }

    /**
     * 由日志中实际出现的最大 (batch, choice_round) 推导进度。
     *
     * @param maxBatch日志中出现过的最大批次（无日志传 null）
     * @param maxRound 该批次内出现过的最大志愿序号（无日志传 null）
     * @param status   run 状态：1=进行中 2=完成 3=失败
     * @return 进度快照；无投档痕迹时返回 {@link #EMPTY}
     */
    public static Snapshot of(Integer maxBatch, Integer maxRound, Integer status) {
        if (maxBatch == null || maxRound == null) {
            // 完成态但零日志（如全部考生低于控制线、无任何计划）：视为已跑完全部轮次
            return isFinished(status) ? new Snapshot(BATCH_COUNT, MAX_CHOICES[BATCH_COUNT], 100) : EMPTY;
        }
        int batch = Math.min(Math.max(maxBatch, 1), BATCH_COUNT);
        int round = Math.min(Math.max(maxRound, 1), MAX_CHOICES[batch]);

        // 已完成轮次 = 前序批次全部轮次 + 本批次已推进到的轮次
        int done = 0;
        for (int b = 1; b < batch; b++) {
            done += MAX_CHOICES[b];
        }
        done += round;

        int percent = isFinished(status) ? 100 : (int) Math.round(done * 100.0 / totalRounds());
        return new Snapshot(batch, round, Math.min(Math.max(percent, 0), 100));
    }

    /** run 是否已完成（status=2）：完成态进度恒为 100% */
    private static boolean isFinished(Integer status) {
        return status != null && status == 2;
    }
}
