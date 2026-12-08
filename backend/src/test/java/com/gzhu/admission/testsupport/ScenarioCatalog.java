package com.gzhu.admission.testsupport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 测试场景目录：一次模拟运行的全部输入（纯内存，不碰数据库）。
 *
 * <p>职责（F · 测试②）：把 E 的小数据集与 12 个必测场景落成可编程对象，
 * 供 {@link InMemoryStateWriter} 预置余额、供引擎跑投档、供
 * {@link SystemInvariants} 校验「录取记录对应有效志愿、资格与分数」。</p>
 *
 * <p>字段与 docs/engine/engine-design.md 第二节「数据结构约定」一一对应：
 * 考生 Student、计划 Plan、名额行 Quota、资格 Qual、志愿 Choice。
 * 二批「高中×初中」二维名额用 {@link PlanRule#juniorId()} 非空的计划行表示。</p>
 *
 * <p>规则校验（构造期即失败，R-I01~R-I05 的输入侧）：考生编号与同分序号重复、
 * 非法分数、志愿重复、志愿指向同一批次内不存在的计划，一律拒绝构造——
 * 测试数据本身先合规，后面测出来的问题才归引擎。</p>
 */
public final class ScenarioCatalog {

    /** 考生 */
    public record StudentRule(long studentId, String name, String juniorId, int score, int tieRank) {
        public StudentRule {
            Objects.requireNonNull(name, "name 不能为空");
            Objects.requireNonNull(juniorId, "juniorId 不能为空");
            if (studentId <= 0) {
                throw new IllegalArgumentException("studentId 必须为正数：" + studentId);
            }
            if (score < 0 || score > 810) {
                throw new IllegalArgumentException("R-I02 非法分数：" + score + "（合法区间 0~810）");
            }
            if (tieRank <= 0) {
                throw new IllegalArgumentException("R-E06 同分序号必须为正数：" + tieRank);
            }
        }
    }

    /**
     * 计划（一行 = 一个录取单元）。
     *
     * @param planId        计划编号
     * @param batch         批次 1~4
     * @param category      类别：自招 / 名额分配 / 统招
     * @param controlLine   计划控制线（仅一批自招使用，R-F02 严格大于才可录；其余批次为 null）
     * @param schoolId      目标高中（志愿指向它，R-D02）
     * @param juniorId      名额到校初中（仅二批名额行非空，R-G03）
     * @param initialQuota  初始名额（R-C04~C07）
     * @param parentPlanId  二批名额行所属的二批计划编号（其余为 null）
     */
    public record PlanRule(long planId, int batch, String category, Integer controlLine,
                           long schoolId, String juniorId, int initialQuota, Long parentPlanId) {
        public PlanRule {
            Objects.requireNonNull(category, "category 不能为空");
            if (planId <= 0) {
                throw new IllegalArgumentException("planId 必须为正数：" + planId);
            }
            if (batch < 1 || batch > 4) {
                throw new IllegalArgumentException("批次必须为 1~4：" + batch);
            }
            if (schoolId <= 0) {
                throw new IllegalArgumentException("schoolId 必须为正数：" + schoolId);
            }
            if (initialQuota < 0) {
                throw new IllegalArgumentException("初始名额不能为负：" + initialQuota);
            }
            if (juniorId != null && batch != 2) {
                throw new IllegalArgumentException("只有第二批名额行可以带 juniorId：planId=" + planId);
            }
        }

        /** 二批名额行（高中×初中二维行） */
        public boolean isJuniorQuotaRow() {
            return juniorId != null;
        }
    }

    /** 志愿：考生 studentId 的第 order 志愿指向 schoolId（批次内从 1 开始，R-D01/R-D03） */
    public record ChoiceRule(long studentId, int batch, int order, long schoolId) {
        public ChoiceRule {
            if (batch < 1 || batch > 4) {
                throw new IllegalArgumentException("批次必须为 1~4：" + batch);
            }
            if (order < 1) {
                throw new IllegalArgumentException("志愿序号从 1 开始：" + order);
            }
        }
    }

    private final Map<Long, StudentRule> students;
    private final Map<Long, PlanRule> plans;
    /** studentId → batch → 按志愿序号升序的 ChoiceRule 列表 */
    private final Map<Long, Map<Integer, List<ChoiceRule>>> choices;
    /** (studentId, schoolId) → 考核排名（仅一批自招资格名单，R-F01/R-A07） */
    private final Map<Long, Map<Long, Integer>> qualRanks;
    /** 全市最低控制线 L（R-B01），二至四批参与投档的门槛（R-B06 等号可参与） */
    private final int l;

    private ScenarioCatalog(Map<Long, StudentRule> students,
                            Map<Long, PlanRule> plans,
                            Map<Long, Map<Integer, List<ChoiceRule>>> choices,
                            Map<Long, Map<Long, Integer>> qualRanks,
                            int l) {
        this.students = Collections.unmodifiableMap(new LinkedHashMap<>(students));
        this.plans = Collections.unmodifiableMap(new LinkedHashMap<>(plans));
        this.choices = Collections.unmodifiableMap(choices);
        this.qualRanks = Collections.unmodifiableMap(qualRanks);
        this.l = l;
    }

    // ------------------------------------------------------------------
    // 访问器
    // ------------------------------------------------------------------

    public int l() {
        return l;
    }

    public StudentRule student(long studentId) {
        StudentRule rule = students.get(studentId);
        if (rule == null) {
            throw new IllegalArgumentException("场景目录里没有该考生：" + studentId);
        }
        return rule;
    }

    public PlanRule plan(long planId) {
        PlanRule rule = plans.get(planId);
        if (rule == null) {
            throw new IllegalArgumentException("场景目录里没有该计划：" + planId);
        }
        return rule;
    }

    public List<StudentRule> students() {
        return List.copyOf(students.values());
    }

    public List<PlanRule> plans() {
        return List.copyOf(plans.values());
    }

    /** 某考生某批次的志愿（按志愿序号升序）；未填报返回空列表 */
    public List<ChoiceRule> choicesOf(long studentId, int batch) {
        return choices.getOrDefault(studentId, Map.of()).getOrDefault(batch, List.of());
    }

    /** 考核排名；不在资格名单里返回 null（R-F01 资格前置） */
    public Integer qualRank(long studentId, long schoolId) {
        return qualRanks.getOrDefault(studentId, Map.of()).get(schoolId);
    }

    /** 某一批次内的全部计划 */
    public List<PlanRule> plansInBatch(int batch) {
        return plans.values().stream().filter(p -> p.batch() == batch).toList();
    }

    /** 需要预置余额行的计划：初始名额 &gt; 0 的行（二批按名额行，其余按计划行） */
    public List<PlanRule> balanceSeededPlans() {
        return plans.values().stream().filter(p -> p.initialQuota() > 0).toList();
    }

    // ------------------------------------------------------------------
    // 构造器：链式声明，构造期做输入校验
    // ------------------------------------------------------------------

    public static Builder builder(int l) {
        return new Builder(l);
    }

    public static final class Builder {

        private final int l;
        private final Map<Long, StudentRule> students = new LinkedHashMap<>();
        private final Map<Long, PlanRule> plans = new LinkedHashMap<>();
        private final Map<Long, Map<Integer, List<ChoiceRule>>> choices = new LinkedHashMap<>();
        private final Map<Long, Map<Long, Integer>> qualRanks = new LinkedHashMap<>();
        private final Set<String> seenTieRanks = new LinkedHashSet<>();

        private Builder(int l) {
            if (l < 0) {
                throw new IllegalArgumentException("最低控制线 L 不能为负：" + l);
            }
            this.l = l;
        }

        public Builder student(long id, String name, String juniorId, int score, int tieRank) {
            StudentRule rule = new StudentRule(id, name, juniorId, score, tieRank);
            if (students.putIfAbsent(id, rule) != null) {
                throw new IllegalArgumentException("R-I01 重复考生：" + id);
            }
            // R-E06：同一总分内同分序号唯一
            String key = score + "#" + tieRank;
            if (!seenTieRanks.add(key)) {
                throw new IllegalArgumentException("R-I05 重复同分序号：score=" + score + ", tieRank=" + tieRank);
            }
            return this;
        }

        public Builder plan(long planId, int batch, String category, Integer controlLine,
                            long schoolId, int initialQuota) {
            return plan(planId, batch, category, controlLine, schoolId, null, initialQuota, null);
        }

        /** 完整版：二批名额行或需要挂 parentPlanId 时使用 */
        public Builder plan(long planId, int batch, String category, Integer controlLine,
                            long schoolId, String juniorId, int initialQuota, Long parentPlanId) {
            PlanRule rule = new PlanRule(planId, batch, category, controlLine, schoolId, juniorId, initialQuota, parentPlanId);
            if (plans.putIfAbsent(planId, rule) != null) {
                throw new IllegalArgumentException("重复计划编号：" + planId);
            }
            return this;
        }

        /** 二批名额行（高中×初中二维行）：默认挂在二批计划 {@code parentPlanId} 下 */
        public Builder quotaRow(long planId, long schoolId, String juniorId, int initialQuota, long parentPlanId) {
            return plan(planId, 2, "名额分配", null, schoolId, juniorId, initialQuota, parentPlanId);
        }

        public Builder choice(long studentId, int batch, int order, long schoolId) {
            ChoiceRule rule = new ChoiceRule(studentId, batch, order, schoolId);
            Map<Integer, List<ChoiceRule>> byBatch =
                    choices.computeIfAbsent(studentId, k -> new LinkedHashMap<>());
            List<ChoiceRule> list = byBatch.computeIfAbsent(batch, k -> new ArrayList<>());
            // R-I03 / R-D03：同批次内重复填报同一高中拒绝
            for (ChoiceRule existing : list) {
                if (existing.schoolId() == schoolId) {
                    throw new IllegalArgumentException("R-I03 重复志愿：考生 " + studentId
                            + " 在第 " + batch + " 批重复填报学校 " + schoolId);
                }
                if (existing.order() == order) {
                    throw new IllegalArgumentException("志愿序号冲突：考生 " + studentId
                            + " 第 " + batch + " 批第 " + order + " 志愿重复");
                }
            }
            list.add(rule);
            list.sort((a, b) -> Integer.compare(a.order(), b.order()));
            return this;
        }

        /** 一批自招资格名单：studentId 在该校的考核排名（R-F01） */
        public Builder qual(long studentId, long schoolId, int examRank) {
            qualRanks.computeIfAbsent(studentId, k -> new LinkedHashMap<>()).put(schoolId, examRank);
            return this;
        }

        public ScenarioCatalog build() {
            // R-I04：志愿必须指向存在的、同批次的计划（schoolId 在本批次有接收计划）
            for (Map.Entry<Long, Map<Integer, List<ChoiceRule>>> entry : choices.entrySet()) {
                long studentId = entry.getKey();
                if (!students.containsKey(studentId)) {
                    throw new IllegalArgumentException("志愿的考生不存在：" + studentId);
                }
                for (Map.Entry<Integer, List<ChoiceRule>> byBatch : entry.getValue().entrySet()) {
                    int batch = byBatch.getKey();
                    Set<Long> schoolsInBatch = new LinkedHashSet<>();
                    plans.values().stream()
                            .filter(p -> p.batch() == batch && !p.isJuniorQuotaRow())
                            .forEach(p -> schoolsInBatch.add(p.schoolId()));
                    for (ChoiceRule choice : byBatch.getValue()) {
                        if (!schoolsInBatch.contains(choice.schoolId())) {
                            throw new IllegalArgumentException("R-I04 无效计划：考生 " + studentId
                                    + " 第 " + batch + " 批志愿指向的学校 " + choice.schoolId() + " 在该批次没有接收计划");
                        }
                    }
                }
            }
            return new ScenarioCatalog(students, plans, choices, qualRanks, l);
        }
    }

    @Override
    public String toString() {
        return "ScenarioCatalog{考生数=" + students.size()
                + ", 计划数=" + plans.size()
                + ", L=" + l + "}";
    }
}
