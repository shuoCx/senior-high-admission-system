package com.gzhu.admission.service.importer;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ImportResultDTO;
import com.gzhu.admission.dto.RowErrorDTO;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.entity.JuniorSchool;
import com.gzhu.admission.entity.QuotaAllocation;
import com.gzhu.admission.entity.Student;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.AdmissionQualificationMapper;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import com.gzhu.admission.mapper.JuniorSchoolMapper;
import com.gzhu.admission.mapper.QuotaAllocationMapper;
import com.gzhu.admission.mapper.StudentMapper;
import com.gzhu.admission.service.SnapshotGuard;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExcelImportServiceTest {

    @Mock StudentMapper studentMapper;
    @Mock HighSchoolMapper highSchoolMapper;
    @Mock JuniorSchoolMapper juniorSchoolMapper;
    @Mock AdmissionPlanMapper admissionPlanMapper;
    @Mock QuotaAllocationMapper quotaAllocationMapper;
    @Mock ApplicationMapper applicationMapper;
    @Mock AdmissionQualificationMapper admissionQualificationMapper;
    @Mock SnapshotGuard snapshotGuard;

    @InjectMocks ExcelImportService service;

    @Test
    @DisplayName("合法考生文件：全部落库，返回实际落库行数")
    void importsValidStudents() throws Exception {
        stubJunior("J001");
        MockMultipartFile file = xlsx("students",
                List.of("student_id", "name", "junior_id", "total_score", "tie_rank"),
                List.of(
                        List.of("101", "张三", "J001", "690", "1"),
                        List.of("102", "李四", "J001", "690", "2")));

        ImportResultDTO result = service.importFile("students", file);

        assertEquals(2, result.getSuccessCount());
        assertEquals(0, result.getErrorCount());
        ArgumentCaptor<Student> captor = ArgumentCaptor.forClass(Student.class);
        verify(studentMapper, times(2)).insert(captor.capture());
        List<Student> saved = captor.getAllValues();
        assertEquals(101L, saved.get(0).getStudentId());
        assertEquals("张三", saved.get(0).getName());
        assertEquals("J001", saved.get(0).getJuniorId());
        assertEquals(690, saved.get(0).getTotalScore());
        assertEquals(2, saved.get(1).getTieRank());
    }

    @Test
    @DisplayName("重复考生 1001：整文件拒绝，不写入任何行")
    void rejectsDuplicateStudent() throws Exception {
        stubJunior("J001");
        MockMultipartFile file = xlsx("students",
                List.of("student_id", "name", "junior_id", "total_score", "tie_rank"),
                List.of(
                        List.of("101", "张三", "J001", "690", "1"),
                        List.of("101", "李四", "J001", "680", "1")));

        ImportResultDTO result = service.importFile("students", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.DUPLICATE_STUDENT, 3, "student_id"));
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("非法分数 1002：非整数/超上限被拒绝")
    void rejectsIllegalScore() throws Exception {
        MockMultipartFile file = xlsx("students",
                List.of("student_id", "name", "junior_id", "total_score", "tie_rank"),
                List.of(
                        List.of("101", "张三", "J001", "685.5", "1"),
                        List.of("102", "李四", "J001", "751", "2")));

        ImportResultDTO result = service.importFile("students", file);

        assertEquals(0, result.getSuccessCount());
        assertEquals(2, result.getErrorCount());
        assertTrue(hasCode(result, ErrorCode.ILLEGAL_SCORE, 2, "total_score"));
        assertTrue(hasCode(result, ErrorCode.ILLEGAL_SCORE, 3, "total_score"));
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("重复同分序号 1005：同分且同序号被拒绝")
    void rejectsDuplicateTieRank() throws Exception {
        stubJunior("J001");
        MockMultipartFile file = xlsx("students",
                List.of("student_id", "name", "junior_id", "total_score", "tie_rank"),
                List.of(
                        List.of("101", "张三", "J001", "690", "1"),
                        List.of("102", "李四", "J001", "690", "1")));

        ImportResultDTO result = service.importFile("students", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.DUPLICATE_TIE_RANK, 3, "tie_rank"));
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("非法考生编号：非正整数被拒绝且不落库")
    void rejectsNonNumericStudentId() throws Exception {
        stubJunior("J001");
        MockMultipartFile file = xlsx("students",
                List.of("student_id", "name", "junior_id", "total_score", "tie_rank"),
                List.of(List.of("S20260001", "张三", "J001", "686", "1")));

        ImportResultDTO result = service.importFile("students", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.BAD_REQUEST, 2, "student_id"));
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("合法高中文件：字段完整落库")
    void importsValidHighSchool() throws Exception {
        MockMultipartFile file = xlsx("schools-high",
                List.of("school_id", "name", "grade_type", "recruit_batch", "year"),
                List.of(List.of("GZ001", "广州市第一中学", "1", "3", "2026")));

        ImportResultDTO result = service.importFile("schools-high", file);

        assertEquals(1, result.getSuccessCount());
        ArgumentCaptor<HighSchool> captor = ArgumentCaptor.forClass(HighSchool.class);
        verify(highSchoolMapper).insert(captor.capture());
        HighSchool saved = captor.getValue();
        assertEquals("GZ001", saved.getSchoolId());
        assertEquals("广州市第一中学", saved.getName());
        assertEquals(1, saved.getGradeType());
        assertEquals(3, saved.getRecruitBatch());
        assertEquals(2026, saved.getYear());
    }

    @Test
    @DisplayName("第二批招生计划 + quota 名额子表：计划与名额行一并落库")
    void importsPlanWithQuotaSheet() throws Exception {
        HighSchool high = new HighSchool();
        high.setSchoolId("GZ001");
        high.setGradeType(1);
        high.setRecruitBatch(3);
        high.setYear(2026);
        when(highSchoolMapper.selectById("GZ001")).thenReturn(high);
        JuniorSchool junior = new JuniorSchool();
        junior.setSchoolId("CZ001");
        when(juniorSchoolMapper.selectById("CZ001")).thenReturn(junior);
        when(admissionPlanMapper.insert(any(AdmissionPlan.class))).thenAnswer(inv -> {
            AdmissionPlan plan = inv.getArgument(0);
            plan.setPlanId(77L);
            return 1;
        });
        MockMultipartFile file = xlsx("plans",
                List.of("high_school_id", "batch", "category", "initial_quota", "control_line"),
                List.of(List.of("GZ001", "2", "2", "50", "620.0")),
                "quota",
                List.of("junior_id", "allocated_quota"),
                List.of(List.of("CZ001", "5")));

        ImportResultDTO result = service.importFile("plans", file);

        assertEquals(1, result.getSuccessCount());
        ArgumentCaptor<AdmissionPlan> planCaptor = ArgumentCaptor.forClass(AdmissionPlan.class);
        verify(admissionPlanMapper).insert(planCaptor.capture());
        AdmissionPlan plan = planCaptor.getValue();
        assertEquals(2026, plan.getYear());
        assertEquals("GZ001", plan.getHighSchoolId());
        assertEquals(2, plan.getBatch());
        assertEquals(2, plan.getCategory());
        assertEquals(50, plan.getInitialQuota());
        assertEquals(620, plan.getControlLine());
        ArgumentCaptor<QuotaAllocation> quotaCaptor = ArgumentCaptor.forClass(QuotaAllocation.class);
        verify(quotaAllocationMapper).insert(quotaCaptor.capture());
        QuotaAllocation quota = quotaCaptor.getValue();
        assertEquals(77L, quota.getPlanId());
        assertEquals("CZ001", quota.getJuniorId());
        assertEquals(5, quota.getAllocatedQuota());
    }

    @Test
    @DisplayName("第四批计划 control_line 可留空；quota 子表仅限第二批")
    void rejectsQuotaSheetForNonBatch2Plan() throws Exception {
        MockMultipartFile file = xlsx("plans",
                List.of("high_school_id", "batch", "category", "initial_quota", "control_line"),
                List.of(List.of("GZ004", "4", "3", "400", "")),
                "quota",
                List.of("junior_id", "allocated_quota"),
                List.of(List.of("CZ001", "5")));

        ImportResultDTO result = service.importFile("plans", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.BAD_REQUEST, 2, "batch"));
        verify(admissionPlanMapper, never()).insert(any(AdmissionPlan.class));
        verify(quotaAllocationMapper, never()).insert(any(QuotaAllocation.class));
    }

    @Test
    @DisplayName("无效计划 1004：高中不存在")
    void rejectsInvalidPlan() throws Exception {
        MockMultipartFile file = xlsx("plans",
                List.of("high_school_id", "batch", "category", "initial_quota", "control_line"),
                List.of(List.of("H999", "3", "3", "100", "")));

        ImportResultDTO result = service.importFile("plans", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.INVALID_PLAN, 2, "high_school_id"));
        verify(admissionPlanMapper, never()).insert(any(AdmissionPlan.class));
    }

    @Test
    @DisplayName("重复志愿 1003：同考生同批次志愿序号重复")
    void rejectsDuplicateChoice() throws Exception {
        Student student = new Student();
        student.setStudentId(101L);
        when(studentMapper.selectById(101L)).thenReturn(student);
        HighSchool high = new HighSchool();
        high.setSchoolId("GZ001");
        high.setRecruitBatch(3);
        when(highSchoolMapper.selectById("GZ001")).thenReturn(high);
        MockMultipartFile file = xlsx("choices",
                List.of("student_id", "batch", "choice_order", "target_school_id"),
                List.of(
                        List.of("101", "3", "1", "GZ001"),
                        List.of("101", "3", "1", "GZ001")));

        ImportResultDTO result = service.importFile("choices", file);

        assertEquals(0, result.getSuccessCount());
        assertTrue(hasCode(result, ErrorCode.DUPLICATE_CHOICE, 3, "choice_order"));
        verify(applicationMapper, never()).insert(any());
    }

    @Test
    @DisplayName("合法志愿文件：落库并继承目标高中年度")
    void importsValidChoice() throws Exception {
        Student student = new Student();
        student.setStudentId(101L);
        when(studentMapper.selectById(101L)).thenReturn(student);
        HighSchool high = new HighSchool();
        high.setSchoolId("GZ001");
        high.setRecruitBatch(3);
        high.setYear(2026);
        when(highSchoolMapper.selectById("GZ001")).thenReturn(high);
        MockMultipartFile file = xlsx("choices",
                List.of("student_id", "batch", "choice_order", "target_school_id"),
                List.of(List.of("101", "3", "1", "GZ001")));

        ImportResultDTO result = service.importFile("choices", file);

        assertEquals(1, result.getSuccessCount());
        assertEquals(0, result.getErrorCount());
        ArgumentCaptor<com.gzhu.admission.entity.Application> captor =
                ArgumentCaptor.forClass(com.gzhu.admission.entity.Application.class);
        verify(applicationMapper).insert(captor.capture());
        assertEquals(101L, captor.getValue().getStudentId());
        assertEquals(3, captor.getValue().getBatch());
        assertEquals(1, captor.getValue().getChoiceOrder());
        assertEquals("GZ001", captor.getValue().getTargetSchoolId());
        assertEquals(2026, captor.getValue().getYear());
    }

    @Test
    @DisplayName("快照只读守卫：已有完成运行时拒绝导入 1008，不解析不落库")
    void rejectsWhenSnapshotLocked() throws Exception {
        doThrow(new BizException(ErrorCode.SNAPSHOT_LOCKED, "该数据已被运行快照引用，禁止修改"))
                .when(snapshotGuard).assertEditable();
        MockMultipartFile file = xlsx("schools-high",
                List.of("school_id", "name", "grade_type", "recruit_batch", "year"),
                List.of(List.of("GZ001", "广州市第一中学", "1", "3", "2026")));

        BizException ex = assertThrows(BizException.class, () -> service.importFile("schools-high", file));

        assertEquals(ErrorCode.SNAPSHOT_LOCKED, ex.getCode());
        verify(highSchoolMapper, never()).insert(any(HighSchool.class));
    }

    private void stubJunior(String juniorId) {
        JuniorSchool junior = new JuniorSchool();
        junior.setSchoolId(juniorId);
        when(juniorSchoolMapper.selectById(juniorId)).thenReturn(junior);
    }

    private boolean hasCode(ImportResultDTO result, int code, int row, String field) {
        for (RowErrorDTO error : result.getErrors()) {
            if (error.getCode() == code && error.getRow() == row && field.equals(error.getField())) {
                assertNotNull(error.getMessage());
                return true;
            }
        }
        return false;
    }

    @SafeVarargs
    private MockMultipartFile xlsx(String entity, List<String> headers, List<List<String>> rows,
                                   Object... extraSheets) throws Exception {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            writeSheet(workbook.createSheet("data"), headers, rows);
            for (int i = 0; i + 2 < extraSheets.length; i += 3) {
                writeSheet(workbook.createSheet((String) extraSheets[i]),
                        castList(extraSheets[i + 1]), castRows(extraSheets[i + 2]));
            }
            workbook.write(out);
            return new MockMultipartFile("file", entity + ".xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> castList(Object value) {
        return (List<String>) value;
    }

    @SuppressWarnings("unchecked")
    private List<List<String>> castRows(Object value) {
        return (List<List<String>>) value;
    }

    private void writeSheet(Sheet sheet, List<String> headers, List<List<String>> rows) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.size(); i++) {
            header.createCell(i).setCellValue(headers.get(i));
        }
        for (int r = 0; r < rows.size(); r++) {
            Row row = sheet.createRow(r + 1);
            List<String> values = rows.get(r);
            for (int c = 0; c < values.size(); c++) {
                row.createCell(c).setCellValue(values.get(c));
            }
        }
    }
}
