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
import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 结果导出（P1-6）：录取名单 / 统计报表 / 未录取原因，统一输出 .xlsx。
 *
 * <p>口径与查询接口完全一致：直接复用 {@link StatsService} 与 StatsMapper 的查询结果，
 * 不另写一套 SQL。大数据量走 SXSSF 流式写出，避免 OOM。</p>
 */
@Service
public class ExportService {

    private static final Set<String> TYPES = Set.of("results", "stats", "reasons");

    private final StatsMapper statsMapper;
    private final StatsService statsService;

    public ExportService(StatsMapper statsMapper, StatsService statsService) {
        this.statsMapper = statsMapper;
        this.statsService = statsService;
    }

    /**
     * 导出并直接写入 HTTP 响应。
     *
     * @param type results（录取名单）/ stats（统计报表）/ reasons（未录取原因）
     */
    public void export(Long runId, String type, HttpServletResponse response) throws IOException {
        String kind = type == null || type.isBlank() ? "results" : type.trim().toLowerCase(Locale.ROOT);
        if (!TYPES.contains(kind)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "不支持的导出类型：" + type);
        }
        if (statsMapper.countRun(runId) == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "运行不存在：" + runId);
        }

        String filename = switch (kind) {
            case "stats" -> "统计报表-run" + runId + ".xlsx";
            case "reasons" -> "未录取原因-run" + runId + ".xlsx";
            default -> "录取名单-run" + runId + ".xlsx";
        };
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Content-Disposition", contentDisposition(filename));

        SXSSFWorkbook workbook = new SXSSFWorkbook(500);
        try {
            switch (kind) {
                case "stats" -> writeStats(workbook, runId);
                case "reasons" -> writeReasons(workbook, runId);
                default -> writeResults(workbook, runId);
            }
            workbook.write(response.getOutputStream());
        } finally {
            workbook.dispose();
            workbook.close();
        }
    }

    private void writeResults(Workbook workbook, Long runId) {
        Sheet sheet = newSheet(workbook, "录取名单",
                "考生编号", "姓名", "初中", "总分", "同分序号", "批次", "类别",
                "高中", "计划编号", "志愿序号", "录取顺序");
        List<AdmissionExportRowDTO> rows = statsMapper.selectAllAdmissions(runId);
        int r = 1;
        for (AdmissionExportRowDTO row : rows) {
            Row line = sheet.createRow(r++);
            setCell(line, 0, row.getStudentId());
            setCell(line, 1, row.getStudentName());
            setCell(line, 2, row.getJuniorName());
            setCell(line, 3, row.getScore());
            setCell(line, 4, row.getTieRank());
            setCell(line, 5, row.getBatch());
            setCell(line, 6, row.getCategory());
            setCell(line, 7, row.getSchoolName());
            setCell(line, 8, row.getPlanId());
            setCell(line, 9, row.getChoiceOrder());
            setCell(line, 10, row.getAdmitSeq());
        }
    }

    private void writeStats(Workbook workbook, Long runId) {
        SummaryStatsDTO summary = statsService.getSummary(runId);
        Sheet overview = newSheet(workbook, "总览", "指标", "数值");
        int r = 1;
        r = writeKeyValue(overview, r, "计划数", summary.getPlanCount());
        r = writeKeyValue(overview, r, "计划名额合计", summary.getPlanQuotaTotal());
        r = writeKeyValue(overview, r, "已录取数", summary.getAdmittedCount());
        r = writeKeyValue(overview, r, "未录取人数", summary.getUnadmittedCount());
        writeKeyValue(overview, r, "完成率", summary.getCompletionRate());

        Sheet planSheet = newSheet(workbook, "计划级统计",
                "计划编号", "高中", "批次", "类别", "初始名额", "转入数", "已录取", "余额",
                "最低分", "最低分同分序号", "末位志愿序号", "末位分数", "末位同分序号");
        int pr = 1;
        for (PlanStatDTO plan : statsMapper.selectAllPlans()) {
            PlanStatDTO stat = statsService.getPlanStats(runId, plan.getPlanId());
            Row line = planSheet.createRow(pr++);
            setCell(line, 0, stat.getPlanId());
            setCell(line, 1, stat.getSchoolName());
            setCell(line, 2, stat.getBatch());
            setCell(line, 3, stat.getCategory());
            setCell(line, 4, stat.getInitialQuota());
            setCell(line, 5, stat.getTransferredIn());
            setCell(line, 6, stat.getAdmittedCount());
            setCell(line, 7, stat.getRemaining());
            setCell(line, 8, stat.getMinScore());
            setCell(line, 9, stat.getMinScoreTieRank());
            setCell(line, 10, stat.getLastAdmittedChoiceOrder());
            setCell(line, 11, stat.getLastAdmittedScore());
            setCell(line, 12, stat.getLastAdmittedTieRank());
        }

        Sheet batchSheet = newSheet(workbook, "分批统计",
                "批次", "计划数", "已录取", "完成率", "未录取");
        int br = 1;
        for (BatchStatDTO row : statsService.getBatchStats(runId)) {
            Row line = batchSheet.createRow(br++);
            setCell(line, 0, row.getBatch());
            setCell(line, 1, row.getPlanCount());
            setCell(line, 2, row.getAdmittedCount());
            setCell(line, 3, row.getCompletionRate());
            setCell(line, 4, row.getUnadmittedCount());
        }

        Sheet categorySheet = newSheet(workbook, "分类统计",
                "类别", "计划数", "已录取", "完成率");
        int cr = 1;
        for (CategoryStatDTO row : statsService.getCategoryStats(runId)) {
            Row line = categorySheet.createRow(cr++);
            setCell(line, 0, row.getCategory());
            setCell(line, 1, row.getPlanCount());
            setCell(line, 2, row.getAdmittedCount());
            setCell(line, 3, row.getCompletionRate());
        }

        Sheet schoolSheet = newSheet(workbook, "学校分批统计",
                "高中编号", "高中", "批次", "计划数", "名额合计", "已录取", "完成率", "最低分");
        int sr = 1;
        for (SchoolStatDTO row : statsService.getSchoolStats(runId)) {
            Row line = schoolSheet.createRow(sr++);
            setCell(line, 0, row.getSchoolId());
            setCell(line, 1, row.getSchoolName());
            setCell(line, 2, row.getBatch());
            setCell(line, 3, row.getPlanCount());
            setCell(line, 4, row.getInitialQuota());
            setCell(line, 5, row.getAdmittedCount());
            setCell(line, 6, row.getCompletionRate());
            setCell(line, 7, row.getMinScore());
        }
    }

    private void writeReasons(Workbook workbook, Long runId) {
        Sheet sheet = newSheet(workbook, "未录取原因",
                "考生编号", "姓名", "初中", "总分", "原因（投档日志）");
        int r = 1;
        for (ReasonExportRowDTO row : statsMapper.selectUnadmittedReasons(runId)) {
            Row line = sheet.createRow(r++);
            setCell(line, 0, row.getStudentId());
            setCell(line, 1, row.getStudentName());
            setCell(line, 2, row.getJuniorName());
            setCell(line, 3, row.getScore());
            setCell(line, 4, row.getReason());
        }
    }

    private int writeKeyValue(Sheet sheet, int rowIndex, String key, Object value) {
        Row line = sheet.createRow(rowIndex);
        setCell(line, 0, key);
        setCell(line, 1, value);
        return rowIndex + 1;
    }

    private Sheet newSheet(Workbook workbook, String name, String... headers) {
        Sheet sheet = workbook.createSheet(name);
        Row header = sheet.createRow(0);
        CellStyle style = headerStyle(workbook);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(style);
        }
        return sheet;
    }

    private CellStyle headerStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        return style;
    }

    private void setCell(Row row, int column, Object value) {
        Cell cell = row.createCell(column);
        if (value == null) {
            cell.setCellValue("");
        } else if (value instanceof Number number) {
            cell.setCellValue(number.doubleValue());
        } else {
            cell.setCellValue(String.valueOf(value));
        }
    }

    private String contentDisposition(String filename) {
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"export.xlsx\"; filename*=UTF-8''" + encoded;
    }
}
