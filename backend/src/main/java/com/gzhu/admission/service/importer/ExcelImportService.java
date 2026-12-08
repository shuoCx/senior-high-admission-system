package com.gzhu.admission.service.importer;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ImportResultDTO;
import com.gzhu.admission.dto.RowErrorDTO;
import com.gzhu.admission.exception.BizException;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Excel 导入解析与格式校验骨架（P0-6）。
 *
 * <p>仅做表头与行级格式校验，通过的行不写入数据库；
 * 五类业务校验（重复考生/非法分数/重复志愿/无效计划/重复同分序号）与落库见 TODO。</p>
 */
@Service
public class ExcelImportService {

    /** 各实体的固定表头（顺序即列顺序），键与 /api/data/{entity}/import 契约一致 */
    static final Map<String, List<String>> HEADERS = new LinkedHashMap<>();

    /** 各实体的列定义（与 HEADERS 一一对应） */
    private static final Map<String, List<ColDef>> SCHEMAS = new LinkedHashMap<>();

    /** 招生计划第 2 个工作表的列定义 */
    private static final List<ColDef> QUOTA_SCHEMA = List.of(
            text("junior_id"),
            intRange("allocated_quota", null, null));

    static {
        HEADERS.put("schools-high", List.of("school_id", "name", "grade_type", "recruit_batch", "year"));
        HEADERS.put("schools-junior", List.of("school_id", "name", "year"));
        HEADERS.put("students", List.of("student_id", "name", "junior_id", "total_score", "tie_rank"));
        HEADERS.put("plans", List.of("high_school_id", "batch", "category", "initial_quota", "control_line"));
        HEADERS.put("qualifications", List.of("student_id", "high_school_id", "qualified", "exam_rank"));
        HEADERS.put("choices", List.of("student_id", "batch", "choice_order", "target_school_id"));

        SCHEMAS.put("schools-high", List.of(
                text("school_id"), text("name"),
                intRange("grade_type", 1, 2), intRange("recruit_batch", 3, 4), intRange("year", null, null)));
        SCHEMAS.put("schools-junior", List.of(
                text("school_id"), text("name"), intRange("year", null, null)));
        SCHEMAS.put("students", List.of(
                text("student_id"), text("name"), text("junior_id"),
                decRange("total_score", 0, 750), intRange("tie_rank", 1, null)));
        SCHEMAS.put("plans", List.of(
                text("high_school_id"), intRange("batch", 1, 4), intRange("category", 1, 3),
                intRange("initial_quota", null, null), decRange("control_line", null, null)));
        SCHEMAS.put("qualifications", List.of(
                text("student_id"), text("high_school_id"),
                intRange("qualified", null, null), intRange("exam_rank", null, null)));
        SCHEMAS.put("choices", List.of(
                text("student_id"), intRange("batch", 1, 4),
                intRange("choice_order", 1, 6), text("target_school_id")));
    }

    /**
     * 解析并校验上传的 Excel。
     *
     * @param entity 实体键：schools-high / schools-junior / students / plans / qualifications / choices
     * @param file   上传文件（仅支持 .xlsx）
     */
    public ImportResultDTO importFile(String entity, MultipartFile file) {
        List<String> expectedHeaders = HEADERS.get(entity);
        if (expectedHeaders == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知实体类型：" + entity);
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }

        ImportResultDTO result = new ImportResultDTO();
        try (InputStream in = file.getInputStream(); Workbook workbook = WorkbookFactory.create(in)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
            }
            DataFormatter formatter = new DataFormatter();
            Sheet sheet = workbook.getSheetAt(0);
            if (!validateHeader(sheet, expectedHeaders, formatter, result)) {
                result.setErrorCount(result.getErrors().size());
                return result;
            }
            validateRows(sheet, SCHEMAS.get(entity), formatter, result);
            if ("plans".equals(entity)) {
                validateQuotaSheet(workbook, formatter, result);
            }
            // 通过格式校验的行只计入 successCount，不写数据库。
            // TODO P1-2 五类业务校验与落库
            result.setErrorCount(result.getErrors().size());
            return result;
        } catch (BizException e) {
            throw e;
        } catch (IOException | UnsupportedFileFormatException | EncryptedDocumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
    }

    /** 校验表头缺列/顺序；不通过时把缺失列写入 errors。 */
    private boolean validateHeader(Sheet sheet, List<String> expected, DataFormatter formatter,
                                   ImportResultDTO result) {
        Row header = sheet.getRow(0);
        boolean ok = true;
        for (int i = 0; i < expected.size(); i++) {
            String name = expected.get(i);
            String actual = header == null ? "" : cellText(header.getCell(i), formatter);
            if (!name.equals(actual)) {
                result.getErrors().add(new RowErrorDTO(1, name, "缺少列：" + name));
                ok = false;
            }
        }
        return ok;
    }

    /** 逐行校验，一次性收集全部错误；全空行跳过。 */
    private void validateRows(Sheet sheet, List<ColDef> cols, DataFormatter formatter,
                              ImportResultDTO result) {
        if (cols == null) {
            return;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null || isEmptyRow(row, cols.size(), formatter)) {
                continue;
            }
            List<RowErrorDTO> rowErrors = new ArrayList<>();
            for (int c = 0; c < cols.size(); c++) {
                ColDef def = cols.get(c);
                String raw = cellText(row.getCell(c), formatter);
                if (raw.isEmpty()) {
                    if (def.required()) {
                        rowErrors.add(new RowErrorDTO(r + 1, def.header(), "必填列不能为空"));
                    }
                    continue;
                }
                if (def.kind() == Kind.TEXT) {
                    continue;
                }
                BigDecimal value = parseNumber(raw, def.kind());
                if (value == null) {
                    rowErrors.add(new RowErrorDTO(r + 1, def.header(),
                            def.kind() == Kind.INT ? "必须为整数" : "必须为数字"));
                } else if (outOfRange(value, def)) {
                    rowErrors.add(new RowErrorDTO(r + 1, def.header(), "超出取值范围：" + rangeText(def)));
                }
            }
            if (rowErrors.isEmpty()) {
                result.setSuccessCount(result.getSuccessCount() + 1);
            } else {
                result.getErrors().addAll(rowErrors);
            }
        }
    }

    /** 招生计划可选的 quota 工作表：表头 junior_id, allocated_quota。 */
    private void validateQuotaSheet(Workbook workbook, DataFormatter formatter, ImportResultDTO result) {
        Sheet quota = workbook.getSheet("quota");
        if (quota == null) {
            return;
        }
        if (!validateHeader(quota, List.of("junior_id", "allocated_quota"), formatter, result)) {
            return;
        }
        validateRows(quota, QUOTA_SCHEMA, formatter, result);
    }

    private boolean isEmptyRow(Row row, int width, DataFormatter formatter) {
        for (int c = 0; c < width; c++) {
            if (!cellText(row.getCell(c), formatter).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private String cellText(Cell cell, DataFormatter formatter) {
        return cell == null ? "" : formatter.formatCellValue(cell).trim();
    }

    private BigDecimal parseNumber(String raw, Kind kind) {
        try {
            BigDecimal value = new BigDecimal(raw);
            if (kind == Kind.INT && value.stripTrailingZeros().scale() > 0) {
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean outOfRange(BigDecimal value, ColDef def) {
        return (def.min() != null && value.compareTo(def.min()) < 0)
                || (def.max() != null && value.compareTo(def.max()) > 0);
    }

    private String rangeText(ColDef def) {
        if (def.min() != null && def.max() != null) {
            return def.min().toPlainString() + "~" + def.max().toPlainString();
        }
        if (def.min() != null) {
            return "需大于等于 " + def.min().toPlainString();
        }
        return "需小于等于 " + def.max().toPlainString();
    }

    private enum Kind { TEXT, INT, DECIMAL }

    private record ColDef(String header, boolean required, Kind kind, BigDecimal min, BigDecimal max) {
    }

    private static ColDef text(String header) {
        return new ColDef(header, true, Kind.TEXT, null, null);
    }

    private static ColDef intRange(String header, Integer min, Integer max) {
        return new ColDef(header, true, Kind.INT, toDecimal(min), toDecimal(max));
    }

    private static ColDef decRange(String header, Integer min, Integer max) {
        return new ColDef(header, true, Kind.DECIMAL, toDecimal(min), toDecimal(max));
    }

    private static BigDecimal toDecimal(Integer value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }
}
