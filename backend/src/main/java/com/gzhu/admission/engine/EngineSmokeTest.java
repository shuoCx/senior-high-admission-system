package com.gzhu.admission.engine;

import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.dto.StudentDTO;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class EngineSmokeTest {

    public static void main(String[] args) {
        List<StudentDTO> students = new ArrayList<>();
        students.add(student(1L, "S1", "J1", 710, 1));
        students.add(student(2L, "S2", "J1", 680, 2));
        students.add(student(3L, "S3", "J2", 660, 3));
        students.add(student(4L, "S4", "J1", 690, 4));
        students.add(student(5L, "S5", "J1", 670, 5));
        students.add(student(6L, "S6", "J2", 650, 6));
        students.add(student(7L, "S7", "J1", 720, 7));
        students.add(student(8L, "S8", "J2", 690, 8));
        students.add(student(9L, "S9", "J1", 660, 9));
        students.add(student(10L, "S10", "J2", 520, 10));

        // 第一批：H1 自招，2 个名额，控制线 650
        PlanDTO p1 = plan(101L, "H1", 1, 1, 2, 650);

        List<QualificationDTO> quals = Arrays.asList(
                qual(1L, 1L, "H1", 2),
                qual(2L, 2L, "H1", 1),
                qual(3L, 3L, "H1", 3)
        );

        // 第二批：H1 名额分配，J1 1 个、J2 1 个，控制线 600
        PlanDTO p2 = plan(102L, "H1", 2, 2, 2, 600);
        p2.setQuotaAllocations(Arrays.asList(
                quota(102L, "J1", 1),
                quota(102L, "J2", 1)
        ));

        // 第三批：H1/H2/H3 统招，各 1 个初始名额
        PlanDTO p3 = plan(103L, "H1", 3, 3, 1, null);
        PlanDTO p4 = plan(104L, "H2", 3, 3, 1, null);
        PlanDTO p5 = plan(105L, "H3", 3, 3, 1, null);

        List<PlanDTO> plans = Arrays.asList(p1, p2, p3, p4, p5);

        List<ChoiceDTO> choices = new ArrayList<>();

        // 第一批志愿
        choices.add(choice(1L, 1, 1, "H1"));
        choices.add(choice(2L, 1, 1, "H1"));
        choices.add(choice(3L, 1, 1, "H1"));

        // 第二批志愿
        choices.add(choice(4L, 2, 1, "H1"));
        choices.add(choice(5L, 2, 1, "H1"));
        choices.add(choice(6L, 2, 1, "H1"));

        // 第三批志愿
        choices.add(choice(7L, 3, 1, "H1"));
        choices.add(choice(8L, 3, 1, "H1"));
        choices.add(choice(8L, 3, 2, "H2"));
        choices.add(choice(9L, 3, 1, "H2"));
        choices.add(choice(10L, 3, 1, "H3"));

        InMemoryStateWriter writer = new InMemoryStateWriter();

        RunContext ctx = new RunContext();
        ctx.setRunId(1L);
        ctx.setStudents(students);
        ctx.setPlans(plans);
        ctx.setChoices(choices);
        ctx.setQualifications(quals);
        ctx.setStateWriter(writer);
        ctx.setG1(700);
        ctx.setDelta(40);
        ctx.setMinLine(500);

        AdmissionEngine engine = new AdmissionEngine();
        RunResult result = engine.execute(ctx);

        System.out.println("=== 真实引擎主循环跑通 ===");
        System.out.println("runId=" + result.getRunId());
        System.out.println("录取人数=" + result.getAdmittedCount());
        System.out.println("未录取人数=" + result.getUnadmittedCount());
        System.out.println("--- 日志 ---");
        for (String log : result.getLogs()) {
            System.out.println(log);
        }
        System.out.println("--- 最终余额 ---");
        for (java.util.Map.Entry<String, Integer> e : writer.getBalances().entrySet()) {
            System.out.println(e.getKey() + " = " + e.getValue());
        }
    }

    private static StudentDTO student(Long id, String name, String juniorId, int score, int tieRank) {
        StudentDTO s = new StudentDTO();
        s.setStudentId(id);
        s.setName(name);
        s.setJuniorId(juniorId);
        s.setTotalScore(score);
        s.setTieRank(tieRank);
        return s;
    }

    private static PlanDTO plan(Long planId, String schoolId, int batch, int category,
                                int initialQuota, Integer controlLine) {
        PlanDTO p = new PlanDTO();
        p.setPlanId(planId);
        p.setYear(2026);
        p.setHighSchoolId(schoolId);
        p.setBatch(batch);
        p.setCategory(category);
        p.setInitialQuota(initialQuota);
        p.setControlLine(controlLine);
        return p;
    }

    private static ChoiceDTO choice(Long studentId, int batch, int order, String schoolId) {
        ChoiceDTO c = new ChoiceDTO();
        c.setStudentId(studentId);
        c.setBatch(batch);
        c.setChoiceOrder(order);
        c.setTargetSchoolId(schoolId);
        c.setYear(2026);
        return c;
    }

    private static QualificationDTO qual(Long id, Long studentId, String schoolId, int examRank) {
        QualificationDTO q = new QualificationDTO();
        q.setId(id);
        q.setStudentId(studentId);
        q.setHighSchoolId(schoolId);
        q.setQualified(1);
        q.setExamRank(examRank);
        return q;
    }

    private static QuotaAllocationDTO quota(Long planId, String juniorId, int quota) {
        QuotaAllocationDTO q = new QuotaAllocationDTO();
        q.setPlanId(planId);
        q.setJuniorId(juniorId);
        q.setAllocatedQuota(quota);
        return q;
    }
}
