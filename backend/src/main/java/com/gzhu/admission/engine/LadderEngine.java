package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 第二至四批的梯度引擎（B · 引擎核心）。
 *
 * <p>轮次坐标 (batch, grad, choice)：外层梯度从高到低（R-E02），中层志愿序号从小到大（R-E03），
 * 每个志愿轮次内对同一计划 / 同一名额行按「总分降序 → 同分序号升序」录取（R-E04）。</p>
 *
 * <p>结构要点：</p>
 * <ul>
 *   <li>二批按「高中×初中」二维名额行（{@link QuotaAllocationDTO}）独立成行录取（R-G01/G02/G03），
 *       不同初中互不挤占——所以二批的「计划行」是名额行，余额键与日志 planId 都用名额行自己的 id；</li>
 *   <li>三、四批按普通计划行录取，{@code juniorId} 恒为 null；</li>
 *   <li>同一学校的批次内计划按 planId 索引（R-C03 一校可有多批次计划，不能只用 schoolId 当 key）。</li>
 * </ul>
 */
public class LadderEngine {

    private final RunContext ctx;
    private final int batch;
    private final int maxChoices;
    private final boolean isolated;
    private final AdmitOrSkip admitOrSkip;
    private final Set<Long> admittedStudents;

    public LadderEngine(RunContext ctx, int batch, int maxChoices,
                        boolean isolated, AdmitOrSkip admitOrSkip,
                        Set<Long> admittedStudents) {
        this.ctx = ctx;
        this.batch = batch;
        this.maxChoices = maxChoices;
        this.isolated = isolated;
        this.admitOrSkip = admitOrSkip;
        this.admittedStudents = admittedStudents;
    }

    /** 一条可投档的计划行：二批是名额行，三/四批是普通计划行 */
    private record PlanRow(PlanDTO plan, Long rowPlanId, String schoolId, String juniorId) {
    }

    public void run() {
        Map<Long, StudentDTO> studentMap = new HashMap<>();
        for (StudentDTO s : ctx.getStudents()) {
            studentMap.put(s.getStudentId(), s);
        }

        // 本批可投档的计划行（按 planId 索引，一校多计划不再被覆盖）
        List<PlanRow> rows = new ArrayList<>();
        for (PlanDTO p : ctx.getPlans()) {
            if (p.getBatch() != batch) continue;
            if (batch == 2) {
                // 二批：每个「高中×初中」名额行各自成行；没有名额分配的名额分配计划不接收录取
                if (p.getQuotaAllocations() == null) continue;
                for (QuotaAllocationDTO qa : p.getQuotaAllocations()) {
                    Long rowPlanId = qa.getPlanId() != null ? qa.getPlanId() : p.getPlanId();
                    rows.add(new PlanRow(p, rowPlanId, p.getHighSchoolId(), qa.getJuniorId()));
                }
            } else {
                rows.add(new PlanRow(p, p.getPlanId(), p.getHighSchoolId(), null));
            }
        }
        // 稳定排序：按 planId 升序，保证同一轮次内计划处理顺序确定（与 E 的推演一致）
        rows.sort((a, b) -> Long.compare(a.rowPlanId(), b.rowPlanId()));

        int maxGrad = gradientCount(ctx.getG1(), ctx.getDelta(), ctx.getMinLine());

        // 外层：梯度从高到低（R-E02）
        for (int grad = 1; grad <= maxGrad; grad++) {
            // 中层：志愿序号从小到大（R-E03）
            for (int order = 1; order <= maxChoices; order++) {
                // 按学校收拢本轮次的志愿，避免每行都全表扫 choice
                Map<String, List<ChoiceDTO>> choicesBySchool = new HashMap<>();
                for (ChoiceDTO c : ctx.getChoices()) {
                    if (c.getBatch() != batch || c.getChoiceOrder() != order) continue;
                    choicesBySchool.computeIfAbsent(c.getTargetSchoolId(), k -> new ArrayList<>()).add(c);
                }

                for (PlanRow row : rows) {
                    List<ChoiceDTO> schoolChoices = choicesBySchool.get(row.schoolId());
                    if (schoolChoices == null || schoolChoices.isEmpty()) continue;

                    List<StudentDTO> candidates = new ArrayList<>();
                    for (ChoiceDTO c : schoolChoices) {
                        if (admittedStudents.contains(c.getStudentId())) continue;
                        StudentDTO s = studentMap.get(c.getStudentId());
                        if (s == null) continue;
                        // R-B06：总分 ≥ L（等号可参与）；低于 L 不参与任何批次
                        if (s.getTotalScore() < ctx.getMinLine()) continue;
                        if (gradOf(s.getTotalScore(), ctx.getG1(), ctx.getDelta(), ctx.getMinLine()) != grad) continue;
                        if (isolated) {
                            // R-G01/G02：二批只能竞争自己初中的名额行
                            if (!row.juniorId().equals(s.getJuniorId())) continue;
                            // R-G03：该校没给该初中名额 → 无余额行，直接不在该行投档
                            if (!admitOrSkip.hasBalance(row.rowPlanId(), row.juniorId())) continue;
                        }
                        candidates.add(s);
                    }
                    if (candidates.isEmpty()) continue;

                    // 核心排序：总分降序 → 同分序号升序（R-E04）
                    candidates.sort(java.util.Comparator
                            .comparingInt(StudentDTO::getTotalScore).reversed()
                            .thenComparingInt(StudentDTO::getTieRank));

                    for (StudentDTO s : candidates) {
                        if (admittedStudents.contains(s.getStudentId())) continue;
                        boolean ok = admitOrSkip.tryAdmit(
                                s, row.plan(), row.rowPlanId(), row.juniorId(),
                                batch, order, grad, order, null);
                        if (ok) admittedStudents.add(s.getStudentId());
                    }
                }
            }
        }
    }

    /** 梯度归属：≥G1→1，之后每降 Δ 一档，等号归较高梯度（R-B04/B05）；末档截至 L */
    public static int gradOf(int score, int g1, int delta, int minLine) {
        if (score < minLine) {
            return -1; // 不参与（R-B06），调用方先过滤
        }
        if (score >= g1) {
            return 1;
        }
        int level = 2;
        int hi = g1;
        while (true) {
            int lo = hi - delta;
            if (lo <= minLine) {
                return level; // 末档 [L, hi-1]
            }
            if (score >= lo) {
                return level;
            }
            hi = lo;
            level++;
        }
    }

    /** 梯度总数（例如 L=492,G1=712,Δ=40 → 7 档） */
    public static int gradientCount(int g1, int delta, int minLine) {
        int count = 1;
        int hi = g1;
        while (true) {
            int lo = hi - delta;
            if (lo <= minLine) {
                return count + 1;
            }
            hi = lo;
            count++;
        }
    }
}
