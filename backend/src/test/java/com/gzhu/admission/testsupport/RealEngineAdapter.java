package com.gzhu.admission.testsupport;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.engine.AdmissionEngine;
import com.gzhu.admission.engine.RunContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * B 的引擎接入测试基建的适配器（实现 {@link EngineUnderTest}）。
 *
 * <p>职责三件事（对应 docs/test/README.md §四）：</p>
 * <ol>
 *   <li>把 {@link ScenarioCatalog} 转成引擎入参 DTO（StudentDTO / PlanDTO / ChoiceDTO /
 *       QualificationDTO / QuotaAllocationDTO），填入 {@link RunContext}；</li>
 *   <li>把传入的 {@code writer} 设为 {@code RunContext.stateWriter}；</li>
 *   <li>调用 {@code new AdmissionEngine().executePrepared(ctx)}。测试的 writer 由
 *       {@code InMemoryStateWriter.seeded(catalog)} 预置过余额（R-J01 快照已建），
 *       走 {@code executePrepared} 避免重复 {@code initBalances}；生产路径仍走
 *       {@code execute(ctx)} 自己初始化余额。</li>
 * </ol>
 *
 * <p><b>g1 / delta 的来源</b>：{@link EngineUnderTest#run} 只拿得到 {@link ScenarioCatalog}，
 * 它只承载 L（{@code catalog.l()}）；G1/Δ 在 {@link EPretestLoader.Params} 里。而
 * {@code ScenarioCompareCli} 还用无参构造反射创建本类，因此只能按 pre-test-v1 封版参数兜底：
 * G1 = L + 220（L=492 → 712）、Δ = 40。12 个场景的 params 完全一致（均为 492/712/40）。</p>
 *
 * <p><b>二批建模</b>：E 的数据里二批是「父计划 1200（initialQuota=0）+ 名额行 1201(J01)/1202(J02)」。
 * 在 {@link ScenarioCatalog} 中：父计划只登记在 {@code batch2ParentSchools}（不在 plans 里），
 * 名额行在 {@code quotaRows}（其 parentPlanId 被填成自身 planId，不能当父计划引用）。
 * 适配器按「高中」归组名额行，取该校的<b>父计划</b>作为 {@code PlanDTO.planId}（如 1200），
 * 各名额行（planId=1201/1202）放进 {@code quotaAllocations}——引擎据此按名额行建余额行、
 * 二批结转按父计划记 from_plan_id（OPEN-06 裁决）。</p>
 */
public final class RealEngineAdapter implements EngineUnderTest {

    /** G1 与 L 的差值：12 场景封版参数 L=492、G1=712 */
    private static final int G1_OFFSET_FROM_L = 220;
    /** 梯度间隔 Δ 默认 40（R-B03） */
    private static final int DEFAULT_DELTA = 40;

    @Override
    public void run(long runId, ScenarioCatalog catalog, InMemoryStateWriter writer) {
        RunContext ctx = new RunContext();
        ctx.setRunId(runId);
        ctx.setStateWriter(writer);
        ctx.setG1(catalog.l() + G1_OFFSET_FROM_L);
        ctx.setDelta(DEFAULT_DELTA);
        ctx.setMinLine(catalog.l());

        ctx.setStudents(toStudents(catalog));
        ctx.setPlans(toPlans(catalog));
        ctx.setChoices(toChoices(catalog));
        ctx.setQualifications(toQualifications(catalog));

        new AdmissionEngine().executePrepared(ctx);
    }

    // ------------------------------------------------------------------
    // Catalog -> DTO
    // ------------------------------------------------------------------

    private static List<StudentDTO> toStudents(ScenarioCatalog catalog) {
        List<StudentDTO> list = new ArrayList<>();
        for (ScenarioCatalog.StudentRule s : catalog.students()) {
            StudentDTO dto = new StudentDTO();
            dto.setStudentId(s.studentId());
            dto.setName(s.name());
            dto.setJuniorId(s.juniorId());
            dto.setTotalScore(s.score());
            dto.setTieRank(s.tieRank());
            list.add(dto);
        }
        return list;
    }

    private static List<PlanDTO> toPlans(ScenarioCatalog catalog) {
        // 1) 二批名额行：按高中归组
        Map<Long, List<ScenarioCatalog.PlanRule>> quotaRowsBySchool = new LinkedHashMap<>();
        Set<Long> quotaRowPlanIds = new LinkedHashSet<>();
        for (ScenarioCatalog.PlanRule p : catalog.plans()) {
            if (p.batch() == 2 && p.isJuniorQuotaRow()) {
                quotaRowsBySchool.computeIfAbsent(p.schoolId(), k -> new ArrayList<>()).add(p);
                quotaRowPlanIds.add(p.planId());
            }
        }

        // 2) 二批父计划：batch2ParentSchools 里「不是名额行」的那个 planId（如 1200）
        Map<Long, Long> parentBySchool = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> e : catalog.batch2ParentSchools().entrySet()) {
            if (!quotaRowPlanIds.contains(e.getKey())) {
                parentBySchool.putIfAbsent(e.getValue(), e.getKey());
            }
        }

        List<PlanDTO> list = new ArrayList<>();

        // 3) 普通计划（一批 / 三批 / 四批）
        for (ScenarioCatalog.PlanRule p : catalog.plans()) {
            if (p.batch() == 2) {
                continue; // 二批统一在下面按父计划 + 名额行构造
            }
            list.add(toPlanDto(p, null));
        }

        // 4) 二批：每个高中一条父计划 PlanDTO，名额行进 quotaAllocations
        for (Map.Entry<Long, List<ScenarioCatalog.PlanRule>> e : quotaRowsBySchool.entrySet()) {
            long schoolId = e.getKey();
            List<ScenarioCatalog.PlanRule> rows = new ArrayList<>(e.getValue());
            rows.sort((a, b) -> Long.compare(a.planId(), b.planId())); // 明细按名额行编号升序（J01 → J02）

            Long parentId = parentBySchool.get(schoolId);
            if (parentId == null) {
                parentId = rows.get(0).planId(); // 兜底：无父计划登记时用第一个名额行编号
            }

            PlanDTO parent = new PlanDTO();
            parent.setPlanId(parentId);
            parent.setYear(2026);
            parent.setHighSchoolId(String.valueOf(schoolId));
            parent.setBatch(2);
            parent.setCategory(categoryCode("名额分配"));
            parent.setInitialQuota(0);
            parent.setControlLine(null);

            List<QuotaAllocationDTO> allocations = new ArrayList<>();
            for (ScenarioCatalog.PlanRule row : rows) {
                QuotaAllocationDTO qa = new QuotaAllocationDTO();
                qa.setPlanId(row.planId());          // 名额行自己的编号：余额键 / 日志 planId
                qa.setJuniorId(row.juniorId());
                qa.setAllocatedQuota(row.initialQuota());
                allocations.add(qa);
            }
            parent.setQuotaAllocations(allocations);
            list.add(parent);
        }

        return list;
    }

    private static PlanDTO toPlanDto(ScenarioCatalog.PlanRule p, List<QuotaAllocationDTO> allocations) {
        PlanDTO dto = new PlanDTO();
        dto.setPlanId(p.planId());
        dto.setYear(2026);
        dto.setHighSchoolId(String.valueOf(p.schoolId()));
        dto.setBatch(p.batch());
        dto.setCategory(categoryCode(p.category()));
        dto.setInitialQuota(p.initialQuota());
        dto.setControlLine(p.controlLine());
        dto.setQuotaAllocations(allocations);
        return dto;
    }

    private static List<ChoiceDTO> toChoices(ScenarioCatalog catalog) {
        List<ChoiceDTO> list = new ArrayList<>();
        for (ScenarioCatalog.StudentRule s : catalog.students()) {
            for (int batch = 1; batch <= 4; batch++) {
                for (ScenarioCatalog.ChoiceRule c : catalog.choicesOf(s.studentId(), batch)) {
                    ChoiceDTO dto = new ChoiceDTO();
                    dto.setYear(2026);
                    dto.setStudentId(c.studentId());
                    dto.setBatch(c.batch());
                    dto.setChoiceOrder(c.order());
                    dto.setTargetSchoolId(String.valueOf(c.schoolId()));
                    list.add(dto);
                }
            }
        }
        return list;
    }

    private static List<QualificationDTO> toQualifications(ScenarioCatalog catalog) {
        // ScenarioCatalog 只提供按 (studentId, schoolId) 查 qualRank 的访问器；
        // 12 场景规模很小（考生 × 学校 几十次查表），遍历转成 QualificationDTO 即可。
        Set<Long> schoolIds = new LinkedHashSet<>();
        for (ScenarioCatalog.PlanRule p : catalog.plans()) {
            schoolIds.add(p.schoolId());
        }
        List<QualificationDTO> list = new ArrayList<>();
        long id = 1;
        for (ScenarioCatalog.StudentRule s : catalog.students()) {
            for (Long schoolId : schoolIds) {
                Integer rank = catalog.qualRank(s.studentId(), schoolId);
                if (rank == null) {
                    continue;
                }
                QualificationDTO q = new QualificationDTO();
                q.setId(id++);
                q.setStudentId(s.studentId());
                q.setHighSchoolId(String.valueOf(schoolId));
                q.setQualified(1);
                q.setExamRank(rank);
                list.add(q);
            }
        }
        return list;
    }

    /** 类别文本 → PlanDTO.category 编码（1=自主招生 2=名额分配 3=统招） */
    private static int categoryCode(String category) {
        if (category == null) {
            return 3;
        }
        return switch (category) {
            case "自招" -> 1;
            case "名额分配" -> 2;
            default -> 3;
        };
    }
}
