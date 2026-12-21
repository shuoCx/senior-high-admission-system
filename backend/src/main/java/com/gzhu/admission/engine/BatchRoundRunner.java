package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.statewriter.cmd.TransferBatchCmd;
import com.gzhu.admission.statewriter.cmd.TransferBatchDetail;
import com.gzhu.admission.statewriter.cmd.TransferCmd;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 批次轮转（B · 引擎核心）。
 *
 * <p>执行顺序（骨架 §3.0）：第一批 → 结转①（一→三） → 第二批 → 结转②（二→三）
 * → 第三批 → 第四批。第三、四批之间不互转（R-H05）。</p>
 */
public class BatchRoundRunner {

    private final RunContext ctx;
    private final AdmitOrSkip admitOrSkip;
    private final Map<String, Integer> balances;
    private final Set<Long> admittedStudents;

    public BatchRoundRunner(RunContext ctx, AdmitOrSkip admitOrSkip,
                            Map<String, Integer> balances, Set<Long> admittedStudents) {
        this.ctx = ctx;
        this.admitOrSkip = admitOrSkip;
        this.balances = balances;
        this.admittedStudents = admittedStudents;
    }

    public void run() {
        runBatch1();
        transfer1To3();
        new LadderEngine(ctx, 2, 3, true, admitOrSkip, admittedStudents).run();
        transfer2To3();
        new LadderEngine(ctx, 3, 6, false, admitOrSkip, admittedStudents).run();
        new LadderEngine(ctx, 4, 6, false, admitOrSkip, admittedStudents).run();
    }

    // ------------------------------------------------------------------
    // 第一批：自招，按考核排名录取，不走梯度（R-F01 ~ R-F04）
    // ------------------------------------------------------------------

    private void runBatch1() {
        Map<Long, StudentDTO> studentMap = new HashMap<>();
        for (StudentDTO s : ctx.getStudents()) {
            studentMap.put(s.getStudentId(), s);
        }

        // 自招资格：key = studentId#schoolId；qualified 为空或 1 视为有资格
        Map<String, QualificationDTO> qualMap = new HashMap<>();
        if (ctx.getQualifications() != null) {
            for (QualificationDTO q : ctx.getQualifications()) {
                if (q.getQualified() == null || q.getQualified() == 1) {
                    qualMap.put(q.getStudentId() + "#" + q.getHighSchoolId(), q);
                }
            }
        }

        for (PlanDTO plan : ctx.getPlans()) {
            if (plan.getBatch() != 1) continue;
            Long planId = plan.getPlanId();
            String schoolId = plan.getHighSchoolId();

            List<StudentDTO> candidates = new ArrayList<>();
            for (ChoiceDTO c : ctx.getChoices()) {
                if (c.getBatch() != 1 || c.getChoiceOrder() != 1) continue;
                if (!schoolId.equals(c.getTargetSchoolId())) continue;
                if (admittedStudents.contains(c.getStudentId())) continue;

                StudentDTO s = studentMap.get(c.getStudentId());
                if (s == null) continue;

                // 候选筛选顺序按 E 的推演：先查资格（R-F01），再查控制线（R-F02）
                QualificationDTO q = qualMap.get(s.getStudentId() + "#" + schoolId);
                if (q == null) {
                    // 候选筛选阶段的跳过也要写日志（技术方案 §4.2；余额取投档前的值，OPEN-05 已裁决）
                    admitOrSkip.skip(s, planId, null, 1, 0, 1,
                            "不在自招资格名单", admitOrSkip.getBalance(planId, null), null);
                    continue;
                }
                // R-F02 裁决 #1：严格大于，等于控制线不录
                if (plan.getControlLine() != null && s.getTotalScore() <= plan.getControlLine()) {
                    admitOrSkip.skip(s, planId, null, 1, 0, 1,
                            "未达计划控制线（须严格大于 " + plan.getControlLine() + "）",
                            admitOrSkip.getBalance(planId, null), null);
                    continue;
                }
                candidates.add(s);
            }

            // R-F01/F03：按校内核内考核排名升序
            candidates.sort(Comparator
                    .comparingInt((StudentDTO s) -> {
                        QualificationDTO q = qualMap.get(s.getStudentId() + "#" + schoolId);
                        return q == null || q.getExamRank() == null ? Integer.MAX_VALUE : q.getExamRank();
                    })
                    .thenComparingInt(StudentDTO::getTotalScore));

            for (StudentDTO s : candidates) {
                if (admittedStudents.contains(s.getStudentId())) continue;
                // 第二批循环里 rank 已出界，重取一次（O(1) 查表），用于「名额已满（考核排名 X）」原因
                QualificationDTO q = qualMap.get(s.getStudentId() + "#" + schoolId);
                Integer rank = q == null ? null : q.getExamRank();
                boolean ok = admitOrSkip.tryAdmit(s, plan, planId, null, 1, 1, 0, 1, rank);
                if (ok) admittedStudents.add(s.getStudentId());
            }
        }
    }

    // ------------------------------------------------------------------
    // 结转（R-H02 / R-H03 / R-H06 / R-H08）
    // ------------------------------------------------------------------

    private PlanDTO findBatch3Plan(String highSchoolId) {
        for (PlanDTO p : ctx.getPlans()) {
            if (p.getBatch() == 3 && highSchoolId.equals(p.getHighSchoolId())) {
                return p;
            }
        }
        return null;
    }

    /** 一批剩余名额整体并入本校第三批统招（R-H02） */
    private void transfer1To3() {
        for (PlanDTO from : ctx.getPlans()) {
            if (from.getBatch() != 1) continue;
            PlanDTO to = findBatch3Plan(from.getHighSchoolId());
            if (to == null) continue;

            int remain = admitOrSkip.getBalance(from.getPlanId(), null);
            if (remain <= 0) continue;

            String toKey = AdmitOrSkip.balanceKey(to.getPlanId(), null);
            balances.put(toKey, balances.getOrDefault(toKey, 0) + remain);

            // R-L04：来源计划转出——名额已移交给三批，来源侧余额归零，
            // 否则「初始＋转入−转出＝已录取＋剩余」在结转后不成立
            String fromKey = AdmitOrSkip.balanceKey(from.getPlanId(), null);
            balances.put(fromKey, 0);

            TransferCmd cmd = new TransferCmd();
            cmd.setRunId(ctx.getRunId());
            cmd.setFromPlanId(from.getPlanId());
            cmd.setToPlanId(to.getPlanId());
            cmd.setAmount(remain);
            ctx.getStateWriter().transfer(cmd);
        }
    }

    /**
     * 二批结转（R-H03）：先按高中汇总各初中名额行剩余，再并入本校第三批统招，只结转一次（R-H08）。
     *
     * <p>来源计划记<b>二批父计划</b>（如 1200），各初中明细放 {@code details}（OPEN-06 已裁决）。</p>
     */
    private void transfer2To3() {
        for (PlanDTO from : ctx.getPlans()) {
            if (from.getBatch() != 2) continue;
            if (from.getQuotaAllocations() == null || from.getQuotaAllocations().isEmpty()) continue;
            PlanDTO to = findBatch3Plan(from.getHighSchoolId());
            if (to == null) continue;

            int total = 0;
            List<TransferBatchDetail> details = new ArrayList<>();
            for (QuotaAllocationDTO qa : from.getQuotaAllocations()) {
                Long rowPlanId = qa.getPlanId() != null ? qa.getPlanId() : from.getPlanId();
                int remain = admitOrSkip.getBalance(rowPlanId, qa.getJuniorId());
                if (remain > 0) {
                    total += remain;
                    details.add(new TransferBatchDetail(rowPlanId, qa.getJuniorId(), remain));
                    // R-L04：各初中名额行转出后余额归零（与落库侧逐明细更新一致）
                    balances.put(AdmitOrSkip.balanceKey(rowPlanId, qa.getJuniorId()), 0);
                }
            }
            if (total <= 0) continue;

            String toKey = AdmitOrSkip.balanceKey(to.getPlanId(), null);
            balances.put(toKey, balances.getOrDefault(toKey, 0) + total);

            TransferBatchCmd cmd = new TransferBatchCmd();
            cmd.setRunId(ctx.getRunId());
            cmd.setFromPlanId(from.getPlanId());
            cmd.setToPlanId(to.getPlanId());
            cmd.setAmount(total);
            cmd.setDetails(details);
            ctx.getStateWriter().transferBatch(cmd);
        }
    }
}
