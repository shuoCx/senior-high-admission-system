package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.StudentDTO;

import java.util.*;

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

    public void run() {
        Map<Long, StudentDTO> studentMap = new HashMap<>();
        for (StudentDTO s : ctx.getStudents()) {
            studentMap.put(s.getStudentId(), s);
        }

        Map<String, PlanDTO> planBySchool = new HashMap<>();
        for (PlanDTO p : ctx.getPlans()) {
            if (p.getBatch() == batch) {
                planBySchool.put(p.getHighSchoolId(), p);
            }
        }

        int maxGrad = 1;
        for (StudentDTO s : ctx.getStudents()) {
            if (!admittedStudents.contains(s.getStudentId())
                    && s.getTotalScore() >= ctx.getMinLine()) {
                int g = calculateGrad(s.getTotalScore(), ctx.getG1(), ctx.getDelta(), ctx.getMinLine());
                if (g > maxGrad) maxGrad = g;
            }
        }

        // 外层：梯度从高到低（R-E02）
        for (int grad = 1; grad <= maxGrad; grad++) {
            // 中层：志愿序号从小到大（R-E03）
            for (int order = 1; order <= maxChoices; order++) {
                Map<String, List<ChoiceDTO>> choicesBySchool = new HashMap<>();
                for (ChoiceDTO c : ctx.getChoices()) {
                    if (c.getBatch() != batch || c.getChoiceOrder() != order) continue;
                    choicesBySchool.computeIfAbsent(c.getTargetSchoolId(), k -> new ArrayList<>()).add(c);
                }

                for (Map.Entry<String, List<ChoiceDTO>> entry : choicesBySchool.entrySet()) {
                    PlanDTO plan = planBySchool.get(entry.getKey());
                    if (plan == null) continue;

                    List<StudentDTO> candidates = new ArrayList<>();
                    for (ChoiceDTO c : entry.getValue()) {
                        if (admittedStudents.contains(c.getStudentId())) continue;
                        StudentDTO s = studentMap.get(c.getStudentId());
                        if (s == null) continue;
                        if (s.getTotalScore() < ctx.getMinLine()) continue;
                        int g = calculateGrad(s.getTotalScore(), ctx.getG1(), ctx.getDelta(), ctx.getMinLine());
                        if (g == grad) candidates.add(s);
                    }

                    if (candidates.isEmpty()) continue;

                    // 核心排序：总分降序，同分序号升序（R-E04）
                    candidates.sort(Comparator
                            .comparingInt(StudentDTO::getTotalScore).reversed()
                            .thenComparingInt(StudentDTO::getTieRank));

                    if (isolated) {
                        // 第二批：按初中分桶，用高中×初中名额隔离（R-G）
                        Map<String, List<StudentDTO>> byJunior = new LinkedHashMap<>();
                        for (StudentDTO s : candidates) {
                            byJunior.computeIfAbsent(s.getJuniorId(), k -> new ArrayList<>()).add(s);
                        }
                        for (Map.Entry<String, List<StudentDTO>> jEntry : byJunior.entrySet()) {
                            String juniorId = jEntry.getKey();
                            for (StudentDTO s : jEntry.getValue()) {
                                if (admittedStudents.contains(s.getStudentId())) continue;
                                boolean ok = admitOrSkip.tryAdmit(
                                        s, plan, juniorId, batch, order, grad, order);
                                if (ok) admittedStudents.add(s.getStudentId());
                            }
                        }
                    } else {
                        for (StudentDTO s : candidates) {
                            if (admittedStudents.contains(s.getStudentId())) continue;
                            boolean ok = admitOrSkip.tryAdmit(
                                    s, plan, null, batch, order, grad, order);
                            if (ok) admittedStudents.add(s.getStudentId());
                        }
                    }
                }
            }
        }
    }

    public static int calculateGrad(int score, int g1, int delta, int minLine) {
        if (score >= g1) return 1;
        int grad = 1;
        int line = g1;
        while (line > minLine) {
            line -= delta;
            grad++;
            if (score >= line) return grad;
        }
        return grad;
    }
}
