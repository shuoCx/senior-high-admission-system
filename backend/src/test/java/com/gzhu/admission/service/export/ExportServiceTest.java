package com.gzhu.admission.service.export;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.AdmissionExportRowDTO;
import com.gzhu.admission.dto.BatchStatDTO;
import com.gzhu.admission.dto.CategoryStatDTO;
import com.gzhu.admission.dto.PlanStatDTO;
import com.gzhu.admission.dto.ReasonExportRowDTO;
import com.gzhu.admission.dto.SchoolStatDTO;
import com.gzhu.admission.dto.SummaryStatsDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.StatsMapper;
import com.gzhu.admission.service.StatsService;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExportServiceTest {

    private static final String XLSX_MIME =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Mock
    StatsMapper statsMapper;
    @Mock
    StatsService statsService;

    @InjectMocks
    ExportService exportService;

    private final DataFormatter formatter = new DataFormatter();

    @Test
    @DisplayName("results 导出：录取名单工作表、表头、数据与响应头正确，type 缺省为 results")
    void exportsResultsWorkbook() throws Exception {
        when(statsMapper.countRun(5L)).thenReturn(1);
        AdmissionExportRowDTO row = new AdmissionExportRowDTO();
        row.setStudentId(101L);
        row.setStudentName("张三");
        row.setJuniorName("广州市第一中学初中部");
        row.setScore(690);
        row.setTieRank(2);
        row.setBatch(3);
        row.setCategory(3);
        row.setSchoolName("A校");
        row.setPlanId(11L);
        row.setChoiceOrder(1);
        row.setAdmitSeq(1001);
        when(statsMapper.selectAllAdmissions(5L)).thenReturn(List.of(row));
        MockHttpServletResponse response = new MockHttpServletResponse();

        exportService.export(5L, null, response);

        assertTrue(response.getContentType().startsWith(XLSX_MIME));
        assertEquals("UTF-8", response.getCharacterEncoding());
        String expectedName = URLEncoder.encode("录取名单-run5.xlsx", StandardCharsets.UTF_8)
                .replace("+", "%20");
        String disposition = response.getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.contains("attachment;"));
        assertTrue(disposition.contains("filename*=UTF-8''" + expectedName));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertEquals(1, wb.getNumberOfSheets());
            Sheet sheet = wb.getSheet("录取名单");
            assertNotNull(sheet);
            assertRow(sheet.getRow(0), "考生编号", "姓名", "初中", "总分", "同分序号",
                    "批次", "类别", "高中", "计划编号", "志愿序号", "录取顺序");
            assertRow(sheet.getRow(1), "101", "张三", "广州市第一中学初中部", "690", "2",
                    "3", "3", "A校", "11", "1", "1001");
        }
    }

    @Test
    @DisplayName("results 导出：type 大小写与首尾空格被归一化")
    void normalizesTypeCaseAndWhitespace() throws Exception {
        when(statsMapper.countRun(5L)).thenReturn(1);
        when(statsMapper.selectAllAdmissions(5L)).thenReturn(List.of());
        MockHttpServletResponse response = new MockHttpServletResponse();

        exportService.export(5L, "  RESULTS  ", response);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertEquals(1, wb.getNumberOfSheets());
            assertNotNull(wb.getSheet("录取名单"));
            assertEquals(0, wb.getSheet("录取名单").getLastRowNum());
        }
    }

    @Test
    @DisplayName("stats 导出：总览 / 计划级五字段 / 分批 / 分类 / 学校分批五个工作表与数值正确")
    void exportsStatsWorkbook() throws Exception {
        when(statsMapper.countRun(5L)).thenReturn(1);

        SummaryStatsDTO summary = new SummaryStatsDTO();
        summary.setPlanCount(2L);
        summary.setPlanQuotaTotal(500L);
        summary.setAdmittedCount(498L);
        summary.setUnadmittedCount(2L);
        summary.setCompletionRate(new BigDecimal("0.9960"));
        when(statsService.getSummary(5L)).thenReturn(summary);

        PlanStatDTO plan101 = new PlanStatDTO();
        plan101.setPlanId(101L);
        plan101.setSchoolName("A校");
        plan101.setBatch(3);
        plan101.setCategory(3);
        plan101.setInitialQuota(100);
        plan101.setTransferredIn(10);
        plan101.setAdmittedCount(110);
        plan101.setRemaining(0);
        plan101.setMinScore(690);
        plan101.setMinScoreTieRank(159);
        plan101.setLastAdmittedChoiceOrder(2);
        plan101.setLastAdmittedScore(710);
        plan101.setLastAdmittedTieRank(31);

        PlanStatDTO plan102 = new PlanStatDTO();
        plan102.setPlanId(102L);
        plan102.setSchoolName("B校");
        plan102.setBatch(4);
        plan102.setCategory(3);
        plan102.setInitialQuota(50);
        plan102.setTransferredIn(0);
        plan102.setAdmittedCount(0);
        plan102.setRemaining(50);
        plan102.setMinScore("无");
        plan102.setMinScoreTieRank("无");
        plan102.setLastAdmittedChoiceOrder("无");
        plan102.setLastAdmittedScore("无");
        plan102.setLastAdmittedTieRank("无");

        PlanStatDTO planBase1 = new PlanStatDTO();
        planBase1.setPlanId(101L);
        PlanStatDTO planBase2 = new PlanStatDTO();
        planBase2.setPlanId(102L);
        when(statsMapper.selectAllPlans()).thenReturn(List.of(planBase1, planBase2));
        when(statsService.getPlanStats(5L, 101L)).thenReturn(plan101);
        when(statsService.getPlanStats(5L, 102L)).thenReturn(plan102);

        BatchStatDTO batch = new BatchStatDTO();
        batch.setBatch(3);
        batch.setPlanCount(1);
        batch.setAdmittedCount(110);
        batch.setCompletionRate(new BigDecimal("1.0000"));
        batch.setUnadmittedCount(0);
        when(statsService.getBatchStats(5L)).thenReturn(List.of(batch));

        CategoryStatDTO category = new CategoryStatDTO();
        category.setCategory(3);
        category.setPlanCount(2);
        category.setAdmittedCount(110);
        category.setCompletionRate(new BigDecimal("0.7333"));
        when(statsService.getCategoryStats(5L)).thenReturn(List.of(category));

        SchoolStatDTO school = new SchoolStatDTO();
        school.setSchoolId("H001");
        school.setSchoolName("A校");
        school.setBatch(3);
        school.setPlanCount(1);
        school.setInitialQuota(110);
        school.setAdmittedCount(110);
        school.setCompletionRate(new BigDecimal("1.0000"));
        school.setMinScore(690);
        when(statsService.getSchoolStats(5L)).thenReturn(List.of(school));

        MockHttpServletResponse response = new MockHttpServletResponse();

        exportService.export(5L, "stats", response);

        String expectedName = URLEncoder.encode("统计报表-run5.xlsx", StandardCharsets.UTF_8)
                .replace("+", "%20");
        assertTrue(response.getHeader("Content-Disposition").contains(expectedName));
        verify(statsService).getPlanStats(5L, 101L);
        verify(statsService).getPlanStats(5L, 102L);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertEquals(5, wb.getNumberOfSheets());
            assertSheetNames(wb, "总览", "计划级统计", "分批统计", "分类统计", "学校分批统计");

            Sheet overview = wb.getSheet("总览");
            assertRow(overview.getRow(0), "指标", "数值");
            assertRow(overview.getRow(1), "计划数", "2");
            assertRow(overview.getRow(2), "计划名额合计", "500");
            assertRow(overview.getRow(3), "已录取数", "498");
            assertRow(overview.getRow(4), "未录取人数", "2");
            assertRow(overview.getRow(5), "完成率", "0.996");

            Sheet plans = wb.getSheet("计划级统计");
            assertRow(plans.getRow(0), "计划编号", "高中", "批次", "类别", "初始名额", "转入数",
                    "已录取", "余额", "最低分", "最低分同分序号", "末位志愿序号", "末位分数", "末位同分序号");
            assertRow(plans.getRow(1), "101", "A校", "3", "3", "100", "10",
                    "110", "0", "690", "159", "2", "710", "31");
            assertRow(plans.getRow(2), "102", "B校", "4", "3", "50", "0",
                    "0", "50", "无", "无", "无", "无", "无");

            Sheet batches = wb.getSheet("分批统计");
            assertRow(batches.getRow(0), "批次", "计划数", "已录取", "完成率", "未录取");
            assertRow(batches.getRow(1), "3", "1", "110", "1", "0");

            Sheet categories = wb.getSheet("分类统计");
            assertRow(categories.getRow(0), "类别", "计划数", "已录取", "完成率");
            assertRow(categories.getRow(1), "3", "2", "110", "0.7333");

            Sheet schools = wb.getSheet("学校分批统计");
            assertRow(schools.getRow(0), "高中编号", "高中", "批次", "计划数", "名额合计", "已录取", "完成率", "最低分");
            assertRow(schools.getRow(1), "H001", "A校", "3", "1", "110", "110", "1", "690");
        }
    }

    @Test
    @DisplayName("reasons 导出：未录取原因工作表与日志原因数值正确")
    void exportsReasonsWorkbook() throws Exception {
        when(statsMapper.countRun(5L)).thenReturn(1);
        ReasonExportRowDTO row1 = new ReasonExportRowDTO();
        row1.setStudentId(201L);
        row1.setStudentName("李四");
        row1.setJuniorName("广州市第二中学初中部");
        row1.setScore(600);
        row1.setReason("名额已满");
        ReasonExportRowDTO row2 = new ReasonExportRowDTO();
        row2.setStudentId(202L);
        row2.setStudentName("王五");
        row2.setJuniorName("广州市第二中学初中部");
        row2.setScore(450);
        row2.setReason("低于控制线");
        when(statsMapper.selectUnadmittedReasons(5L)).thenReturn(List.of(row1, row2));
        MockHttpServletResponse response = new MockHttpServletResponse();

        exportService.export(5L, "reasons", response);

        String expectedName = URLEncoder.encode("未录取原因-run5.xlsx", StandardCharsets.UTF_8)
                .replace("+", "%20");
        assertTrue(response.getHeader("Content-Disposition").contains(expectedName));

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertEquals(1, wb.getNumberOfSheets());
            Sheet sheet = wb.getSheet("未录取原因");
            assertNotNull(sheet);
            assertRow(sheet.getRow(0), "考生编号", "姓名", "初中", "总分", "原因（投档日志）");
            assertRow(sheet.getRow(1), "201", "李四", "广州市第二中学初中部", "600", "名额已满");
            assertRow(sheet.getRow(2), "202", "王五", "广州市第二中学初中部", "450", "低于控制线");
        }
    }

    @Test
    @DisplayName("非法导出类型：返回 400，不查询运行也不写出响应")
    void rejectsUnsupportedType() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        BizException ex = assertThrows(BizException.class,
                () -> exportService.export(5L, "pdf", response));

        assertEquals(ErrorCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("不支持的导出类型"));
        verifyNoInteractions(statsMapper, statsService);
        assertEquals(0, response.getContentAsByteArray().length);
    }

    @Test
    @DisplayName("运行不存在：返回 404，不写出任何文件内容")
    void rejectsMissingRun() {
        when(statsMapper.countRun(999L)).thenReturn(0);
        MockHttpServletResponse response = new MockHttpServletResponse();

        BizException ex = assertThrows(BizException.class,
                () -> exportService.export(999L, "results", response));

        assertEquals(ErrorCode.NOT_FOUND, ex.getCode());
        assertTrue(ex.getMessage().contains("运行不存在"));
        verify(statsMapper).countRun(999L);
        verify(statsMapper, never()).selectAllAdmissions(anyLong());
        verifyNoInteractions(statsService);
        assertEquals(0, response.getContentAsByteArray().length);
    }

    private void assertSheetNames(XSSFWorkbook wb, String... expected) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], wb.getSheetName(i));
        }
    }

    private void assertRow(Row row, String... expected) {
        assertNotNull(row, "行不应为空");
        assertEquals(expected.length, row.getLastCellNum(), "列数不一致");
        for (int i = 0; i < expected.length; i++) {
            String actual = formatter.formatCellValue(row.getCell(i));
            assertEquals(expected[i], actual, "第 " + (i + 1) + " 列不一致");
        }
    }
}
