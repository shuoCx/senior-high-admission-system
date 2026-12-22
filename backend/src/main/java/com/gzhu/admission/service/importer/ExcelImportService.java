package com.gzhu.admission.service.importer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.ImportResultDTO;
import com.gzhu.admission.dto.RowErrorDTO;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.AdmissionQualification;
import com.gzhu.admission.entity.Application;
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
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.UnsupportedFileFormatException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Excel 导入：解析、校验并落库（P0-6 骨架 + P1-2 五类业务异常 + 导入落库）。
 *
 * <p>校验顺序：表头 → 行级格式 → 业务规则。一次性返回全部错误（行号 + 字段 + 原因 + 业务码），
 * 不遇到第一个错误就中断。存在任何错误时整文件拒绝、不写入任何数据（successCount=0）；
 * 全部通过后在同一事务内写入对应静态表，successCount 为实际落库行数。</p>
 *
 * <p>五类业务异常（R-I01~R-I05）：重复考生 1001、非法分数 1002、重复志愿 1003、
 * 无效计划 1004、重复同分序号 1005。</p>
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
            intRange("allocated_quota", 0, null));

    /** 各批次志愿序号上限（R-D01） */
    private static final Map<Integer, Integer> CHOICE_LIMIT = Map.of(1, 1, 2, 3, 3, 6, 4, 6);

    private final StudentMapper studentMapper;
    private final HighSchoolMapper highSchoolMapper;
    private final JuniorSchoolMapper juniorSchoolMapper;
    private final AdmissionPlanMapper admissionPlanMapper;
    private final QuotaAllocationMapper quotaAllocationMapper;
    private final ApplicationMapper applicationMapper;
    private final AdmissionQualificationMapper admissionQualificationMapper;
    private final SnapshotGuard snapshotGuard;

    public ExcelImportService(StudentMapper studentMapper,
                              HighSchoolMapper highSchoolMapper,
                              JuniorSchoolMapper juniorSchoolMapper,
                              AdmissionPlanMapper admissionPlanMapper,
                              QuotaAllocationMapper quotaAllocationMapper,
                              ApplicationMapper applicationMapper,
                              AdmissionQualificationMapper admissionQualificationMapper,
                              SnapshotGuard snapshotGuard) {
        this.studentMapper = studentMapper;
        this.highSchoolMapper = highSchoolMapper;
        this.juniorSchoolMapper = juniorSchoolMapper;
        this.admissionPlanMapper = admissionPlanMapper;
        this.quotaAllocationMapper = quotaAllocationMapper;
        this.applicationMapper = applicationMapper;
        this.admissionQualificationMapper = admissionQualificationMapper;
        this.snapshotGuard = snapshotGuard;
    }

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
                intRange("total_score", 0, 750), intRange("tie_rank", 1, null)));
        SCHEMAS.put("plans", List.of(
                text("high_school_id"), intRange("batch", 1, 4), intRange("category", 1, 3),
                intRange("initial_quota", null, null), optionalDecRange("control_line")));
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
    @Transactional(rollbackFor = Exception.class)
    public ImportResultDTO importFile(String entity, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
        String filename = file.getOriginalFilename();
        try (InputStream in = file.getInputStream()) {
            return doImport(entity, filename, in);
        } catch (IOException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
    }

    /**
     * 从本地文件流导入（供「一键导入演示数据」使用）。
     * 校验逻辑与上传完全一致，只是数据来源不同。
     *
     * @param entity   实体键：schools-high / schools-junior / students / plans / qualifications / choices
     * @param filename 文件名（用于扩展名校验）
     * @param in       文件流（由调用方负责关闭）
 */
    @Transactional(rollbackFor = Exception.class)
    public ImportResultDTO importStream(String entity, String filename, InputStream in) {
        return doImport(entity, filename, in);
    }

    private ImportResultDTO doImport(String entity, String filename, InputStream in) {
        List<String> expectedHeaders = HEADERS.get(entity);
        if (expectedHeaders == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知实体类型：" + entity);
        }
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
        snapshotGuard.assertEditable();

        try (Workbook workbook = WorkbookFactory.create(in)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
            }
            List<RowErrorDTO> errors = new ArrayList<>();
            DataFormatter formatter = new DataFormatter();
            Sheet sheet = workbook.getSheetAt(0);
            if (!validateHeader(sheet, expectedHeaders, formatter, errors)) {
                return buildResult(0, errors);
            }
            ParseOutcome outcome = validateRows(sheet, SCHEMAS.get(entity), formatter, entity, expectedHeaders);
            errors.addAll(outcome.errors);
            businessValidate(entity, outcome.validRows, errors);
            List<RowData> quotaRows = List.of();
            if ("plans".equals(entity)) {
                quotaRows = validateQuotaSheet(workbook, formatter, errors);
                validateQuotaBinding(outcome.validRows, quotaRows, errors);
            }
            if (!errors.isEmpty()) {
                return buildResult(0, errors);
            }
            try {
                persist(entity, outcome.validRows, quotaRows);
            } catch (DataIntegrityViolationException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "导入数据与库中约束冲突，整批已回滚");
            }
            return buildResult(outcome.validRows.size(), errors);
        } catch (BizException e) {
            throw e;
        } catch (IOException | UnsupportedFileFormatException | EncryptedDocumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "文件为空或格式错误");
        }
    }

    private ImportResultDTO buildResult(int successCount, List<RowErrorDTO> errors) {
        ImportResultDTO result = new ImportResultDTO();
        result.setSuccessCount(successCount);
        result.setErrors(errors);
        result.setErrorCount(errors.size());
        return result;
    }

    /** 校验全部通过后在同一事务内写入对应的静态表。 */
    private void persist(String entity, List<RowData> rows, List<RowData> quotaRows) {
        switch (entity) {
            case "schools-high" -> {
                for (RowData row : rows) {
                    HighSchool entityRow = new HighSchool();
                    entityRow.setSchoolId(row.text("school_id"));
                    entityRow.setName(row.text("name"));
                    entityRow.setGradeType(row.intValue("grade_type"));
                    entityRow.setRecruitBatch(row.intValue("recruit_batch"));
                    entityRow.setYear(row.intValue("year"));
                    highSchoolMapper.insert(entityRow);
                }
            }
            case "schools-junior" -> {
                for (RowData row : rows) {
                    JuniorSchool entityRow = new JuniorSchool();
                    entityRow.setSchoolId(row.text("school_id"));
                    entityRow.setName(row.text("name"));
                    entityRow.setYear(row.intValue("year"));
                    juniorSchoolMapper.insert(entityRow);
                }
            }
            case "students" -> {
                for (RowData row : rows) {
                    Student entityRow = new Student();
                    entityRow.setStudentId(row.longValue("student_id"));
                    entityRow.setName(row.text("name"));
                    entityRow.setJuniorId(row.text("junior_id"));
                    entityRow.setTotalScore(row.intValue("total_score"));
                    entityRow.setTieRank(row.intValue("tie_rank"));
                    studentMapper.insert(entityRow);
                }
            }
            case "plans" -> {
                for (RowData row : rows) {
                    HighSchool high = highSchoolMapper.selectById(row.text("high_school_id"));
                    AdmissionPlan entityRow = new AdmissionPlan();
                    entityRow.setYear(high == null ? null : high.getYear());
                    entityRow.setHighSchoolId(row.text("high_school_id"));
                    entityRow.setBatch(row.intValue("batch"));
                    entityRow.setCategory(row.intValue("category"));
                    entityRow.setInitialQuota(row.intValue("initial_quota"));
                    entityRow.setControlLine(row.intValue("control_line"));
                    admissionPlanMapper.insert(entityRow);
                    for (RowData quotaRow : quotaRows) {
                        QuotaAllocation allocation = new QuotaAllocation();
                        allocation.setPlanId(entityRow.getPlanId());
                        allocation.setJuniorId(quotaRow.text("junior_id"));
                        allocation.setAllocatedQuota(quotaRow.intValue("allocated_quota"));
                        quotaAllocationMapper.insert(allocation);
                    }
                }
            }
            case "qualifications" -> {
                for (RowData row : rows) {
                    AdmissionQualification entityRow = new AdmissionQualification();
                    entityRow.setStudentId(row.longValue("student_id"));
                    entityRow.setHighSchoolId(row.text("high_school_id"));
                    Integer qualified = row.intValue("qualified");
                    entityRow.setQualified(qualified == null ? 1 : qualified);
                    entityRow.setExamRank(row.intValue("exam_rank"));
                    admissionQualificationMapper.insert(entityRow);
                }
            }
            case "choices" -> {
                for (RowData row : rows) {
                    HighSchool high = highSchoolMapper.selectById(row.text("target_school_id"));
                    Application entityRow = new Application();
                    entityRow.setYear(high == null ? null : high.getYear());
                    entityRow.setStudentId(row.longValue("student_id"));
                    entityRow.setBatch(row.intValue("batch"));
                    entityRow.setChoiceOrder(row.intValue("choice_order"));
                    entityRow.setTargetSchoolId(row.text("target_school_id"));
                    applicationMapper.insert(entityRow);
                }
            }
            default -> {
            }
        }
    }

    /** 校验表头缺列/顺序；不通过时把缺失列写入 errors。 */
    private boolean validateHeader(Sheet sheet, List<String> expected, DataFormatter formatter,
                                   List<RowErrorDTO> errors) {
        Row header = sheet.getRow(0);
        boolean ok = true;
        for (int i = 0; i < expected.size(); i++) {
            String name = expected.get(i);
            String actual = header == null ? "" : cellText(header.getCell(i), formatter);
            if (!name.equals(actual)) {
                errors.add(new RowErrorDTO(1, name, "缺少列：" + name));
                ok = false;
            }
        }
        return ok;
    }

    /** 逐行格式校验，一次性收集全部错误；全空行跳过。通过格式校验的行进入业务校验。 */
    private ParseOutcome validateRows(Sheet sheet, List<ColDef> cols, DataFormatter formatter,
                                      String entity, List<String> headers) {
        ParseOutcome outcome = new ParseOutcome();
        if (cols == null) {
            return outcome;
        }
        for (int r = 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null || isEmptyRow(row, cols.size(), formatter)) {
                continue;
            }
            List<RowErrorDTO> rowErrors = new ArrayList<>();
            Map<String, String> values = new LinkedHashMap<>();
            for (int c = 0; c < cols.size(); c++) {
                ColDef def = cols.get(c);
                String raw = cellText(row.getCell(c), formatter);
                values.put(headers.get(c), raw);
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
                    rowErrors.add(new RowErrorDTO(formatCode(entity, def.header()), r + 1, def.header(),
                            def.kind() == Kind.INT ? "必须为整数" : "必须为数字"));
                } else if (outOfRange(value, def)) {
                    rowErrors.add(new RowErrorDTO(formatCode(entity, def.header()), r + 1, def.header(),
                            "超出取值范围：" + rangeText(def)));
                }
            }
            if (rowErrors.isEmpty()) {
                outcome.validRows.add(new RowData(r + 1, values));
            } else {
                outcome.errors.addAll(rowErrors);
            }
        }
        return outcome;
    }

    /** 非法分数归 1002，其余格式错误归 400。 */
    private int formatCode(String entity, String field) {
        if ("students".equals(entity) && "total_score".equals(field)) {
            return ErrorCode.ILLEGAL_SCORE;
        }
        return ErrorCode.BAD_REQUEST;
    }

    // ------------------------------------------------------------------
    // 五类业务校验（R-I01~R-I05）
    // ------------------------------------------------------------------

    private void businessValidate(String entity, List<RowData> rows, List<RowErrorDTO> errors) {
        switch (entity) {
            case "schools-high" -> validateHighSchools(rows, errors);
            case "schools-junior" -> validateJuniorSchools(rows, errors);
            case "students" -> validateStudents(rows, errors);
            case "plans" -> validatePlans(rows, errors);
            case "qualifications" -> validateQualifications(rows, errors);
            case "choices" -> validateChoices(rows, errors);
            default -> {
            }
        }
    }

    /** 高中：编号文件内/库内重复；grade_type 与统招批次一致性（R-C03）。 */
    private void validateHighSchools(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> seen = new HashSet<>();
        for (RowData row : rows) {
            String id = row.text("school_id");
            if (!seen.add(id)) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "school_id",
                        "文件内学校编号重复：" + id));
            } else if (highSchoolMapper.selectById(id) != null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "school_id",
                        "学校编号已存在：" + id));
            }
            Integer grade = row.intValue("grade_type");
            Integer recruit = row.intValue("recruit_batch");
            if (grade != null && recruit != null) {
                if (grade == 1 && recruit != 3) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "recruit_batch",
                            "示范性高中的统招批次应为 3（R-C03）"));
                } else if (grade == 2 && recruit != 4) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "recruit_batch",
                            "非示范性高中的统招批次应为 4（R-C03）"));
                }
            }
        }
    }

    /** 初中：编号文件内/库内重复。 */
    private void validateJuniorSchools(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> seen = new HashSet<>();
        for (RowData row : rows) {
            String id = row.text("school_id");
            if (!seen.add(id)) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "school_id",
                        "文件内学校编号重复：" + id));
            } else if (juniorSchoolMapper.selectById(id) != null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "school_id",
                        "学校编号已存在：" + id));
            }
        }
    }

    /** 考生：重复考生 1001、重复同分序号 1005、初中不存在、编号必须为正整数。 */
    private void validateStudents(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> seenIds = new HashSet<>();
        Map<String, Integer> tieSeen = new HashMap<>();
        for (RowData row : rows) {
            String rawId = row.text("student_id");
            Long studentId = row.longValue("student_id");
            if (!seenIds.add(rawId)) {
                errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_STUDENT, row.row(), "student_id",
                        "文件内考生编号重复：" + rawId));
            } else if (studentId != null && studentId > 0 && studentMapper.selectById(studentId) != null) {
                errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_STUDENT, row.row(), "student_id",
                        "考生编号已存在：" + rawId));
            }
            if (studentId == null || studentId <= 0) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "student_id",
                        "考生编号必须为正整数：" + rawId));
            }

            String rawJunior = row.text("junior_id");
            if (!rawJunior.isEmpty() && juniorSchoolMapper.selectById(rawJunior) == null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "junior_id",
                        "初中不存在：" + rawJunior));
            }

            Integer score = row.intValue("total_score");
            Integer tieRank = row.intValue("tie_rank");
            if (score == null || tieRank == null) {
                continue;
            }
            String key = score + "#" + tieRank;
            Integer firstRow = tieSeen.putIfAbsent(key, row.row());
            if (firstRow != null) {
                errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_TIE_RANK, row.row(), "tie_rank",
                        "与第 " + firstRow + " 行同分且同分序号相同（" + score + " 分 / 序号 " + tieRank + "）"));
                continue;
            }
            Long exists = studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                    .eq(Student::getTotalScore, score)
                    .eq(Student::getTieRank, tieRank));
            if (exists != null && exists > 0) {
                errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_TIE_RANK, row.row(), "tie_rank",
                        "库中已存在同分且同分序号相同的考生（" + score + " 分 / 序号 " + tieRank + "）"));
            }
        }
    }

    /** 招生计划：无效计划 1004、批次与类别一致性、同类计划重复。 */
    private void validatePlans(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> seen = new HashSet<>();
        for (RowData row : rows) {
            String highId = row.text("high_school_id");
            Integer batch = row.intValue("batch");
            Integer category = row.intValue("category");
            HighSchool high = highSchoolMapper.selectById(highId);
            if (high == null) {
                errors.add(new RowErrorDTO(ErrorCode.INVALID_PLAN, row.row(), "high_school_id",
                        "高中不存在：" + highId));
                continue;
            }
            if (batch != null) {
                String mismatch = batchMismatch(high, batch);
                if (mismatch != null) {
                    errors.add(new RowErrorDTO(ErrorCode.INVALID_PLAN, row.row(), "batch", mismatch));
                }
            }
            if (batch != null && category != null) {
                int expectedCategory = batch <= 2 ? batch : 3;
                if (category != expectedCategory) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "category",
                            "批次与计划类别不匹配：第 " + batch + " 批应为类别 " + expectedCategory));
                }
                String key = highId + "#" + batch + "#" + category;
                if (!seen.add(key)) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "high_school_id",
                            "文件内同一高中同批次同类别计划重复"));
                } else {
                    Long exists = admissionPlanMapper.selectCount(new LambdaQueryWrapper<AdmissionPlan>()
                            .eq(AdmissionPlan::getHighSchoolId, highId)
                            .eq(AdmissionPlan::getBatch, batch)
                            .eq(AdmissionPlan::getCategory, category));
                    if (exists != null && exists > 0) {
                        errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "high_school_id",
                                "库中已存在该高中同批次同类别计划"));
                    }
                }
            }
        }
    }

    /** 自主招生资格：考生/高中存在性 + 考核排名校内唯一（R-F03）。 */
    private void validateQualifications(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> rankSeen = new HashSet<>();
        Set<String> pairSeen = new HashSet<>();
        for (RowData row : rows) {
            Long studentId = row.longValue("student_id");
            String highId = row.text("high_school_id");
            if (studentId == null || studentMapper.selectById(studentId) == null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "student_id",
                        "考生不存在：" + row.text("student_id")));
            }
            if (highSchoolMapper.selectById(highId) == null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "high_school_id",
                        "高中不存在：" + highId));
            }
            Integer examRank = row.intValue("exam_rank");
            if (examRank == null) {
                continue;
            }
            String rankKey = highId + "#" + examRank;
            if (!rankSeen.add(rankKey)) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "exam_rank",
                        "文件内该高中考核排名重复：" + examRank + "（R-F03）"));
            } else {
                Long exists = admissionQualificationMapper.selectCount(
                        new LambdaQueryWrapper<AdmissionQualification>()
                                .eq(AdmissionQualification::getHighSchoolId, highId)
                                .eq(AdmissionQualification::getExamRank, examRank));
                if (exists != null && exists > 0) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "exam_rank",
                            "库中该高中考核排名已存在：" + examRank + "（R-F03）"));
                }
            }
            String pairKey = highId + "#" + studentId;
            if (!pairSeen.add(pairKey)) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "student_id",
                        "文件内同一考生在同一高中重复出现"));
            }
        }
    }

    /** 志愿：重复志愿 1003、无效计划/批次不符 1004、志愿序号超上限（R-D01/R-D03）。 */
    private void validateChoices(List<RowData> rows, List<RowErrorDTO> errors) {
        Set<String> orderSeen = new HashSet<>();
        Set<String> schoolSeen = new HashSet<>();
        for (RowData row : rows) {
            Long studentId = row.longValue("student_id");
            if (studentId == null || studentMapper.selectById(studentId) == null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "student_id",
                        "考生不存在：" + row.text("student_id")));
            }
            Integer batch = row.intValue("batch");
            Integer order = row.intValue("choice_order");
            String targetId = row.text("target_school_id");

            HighSchool high = highSchoolMapper.selectById(targetId);
            if (high == null) {
                errors.add(new RowErrorDTO(ErrorCode.INVALID_PLAN, row.row(), "target_school_id",
                        "目标高中不存在：" + targetId));
                continue;
            }
            if (batch != null) {
                String mismatch = batchMismatch(high, batch);
                if (mismatch != null) {
                    errors.add(new RowErrorDTO(ErrorCode.INVALID_PLAN, row.row(), "batch", mismatch));
                }
                Integer limit = CHOICE_LIMIT.get(batch);
                if (order != null && limit != null && order > limit) {
                    errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "choice_order",
                            "第 " + batch + " 批志愿序号上限为 " + limit + "（R-D01）"));
                }
            }
            if (studentId == null || batch == null) {
                continue;
            }
            if (order != null) {
                String key = studentId + "#" + batch + "#" + order;
                if (!orderSeen.add(key)) {
                    errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_CHOICE, row.row(), "choice_order",
                            "文件内同一考生同批次志愿序号重复：" + order));
                } else {
                    Long exists = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                            .eq(Application::getStudentId, studentId)
                            .eq(Application::getBatch, batch)
                            .eq(Application::getChoiceOrder, order));
                    if (exists != null && exists > 0) {
                        errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_CHOICE, row.row(), "choice_order",
                                "库中同一考生同批次志愿序号已存在：" + order));
                    }
                }
            }
            String schoolKey = studentId + "#" + batch + "#" + targetId;
            if (!schoolSeen.add(schoolKey)) {
                errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_CHOICE, row.row(), "target_school_id",
                        "文件内同一考生同批次重复填报同一高中（R-D03）"));
            } else {
                Long exists = applicationMapper.selectCount(new LambdaQueryWrapper<Application>()
                        .eq(Application::getStudentId, studentId)
                        .eq(Application::getBatch, batch)
                        .eq(Application::getTargetSchoolId, targetId));
                if (exists != null && exists > 0) {
                    errors.add(new RowErrorDTO(ErrorCode.DUPLICATE_CHOICE, row.row(), "target_school_id",
                            "库中同一考生同批次已填报该高中（R-D03）"));
                }
            }
        }
    }

    /** 批次与高中统招接收批次是否匹配；不匹配返回原因，匹配返回 null。 */
    private String batchMismatch(HighSchool high, int batch) {
        int recruit = high.getRecruitBatch() == null ? 0 : high.getRecruitBatch();
        if (batch == 1 || batch == 2) {
            return recruit == 3 ? null : "该高中不接收第 " + batch + " 批（仅第三批高中可设）";
        }
        if (batch == 3 && recruit != 3) {
            return "批次与高中统招接收批次不符：该高中为第 " + recruit + " 批";
        }
        if (batch == 4 && recruit != 4) {
            return "批次与高中统招接收批次不符：该高中为第 " + recruit + " 批";
        }
        return null;
    }

    /** 招生计划可选的 quota 工作表：表头 junior_id, allocated_quota；返回通过格式校验的名额行。 */
    private List<RowData> validateQuotaSheet(Workbook workbook, DataFormatter formatter, List<RowErrorDTO> errors) {
        Sheet quota = workbook.getSheet("quota");
        if (quota == null) {
            return List.of();
        }
        if (!validateHeader(quota, List.of("junior_id", "allocated_quota"), formatter, errors)) {
            return List.of();
        }
        ParseOutcome outcome = validateRows(quota, QUOTA_SCHEMA, formatter, "plans",
                List.of("junior_id", "allocated_quota"));
        errors.addAll(outcome.errors);
        Set<String> seen = new HashSet<>();
        for (RowData row : outcome.validRows) {
            String juniorId = row.text("junior_id");
            if (!seen.add(juniorId)) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "junior_id",
                        "文件内名额分配初中重复：" + juniorId));
            } else if (juniorSchoolMapper.selectById(juniorId) == null) {
                errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, row.row(), "junior_id",
                        "初中不存在：" + juniorId));
            }
        }
        return outcome.validRows;
    }

    /** quota 工作表只描述单条第二批计划的名额分配，需与主表唯一一条第二批计划配对。 */
    private void validateQuotaBinding(List<RowData> planRows, List<RowData> quotaRows,
                                      List<RowErrorDTO> errors) {
        if (quotaRows.isEmpty()) {
            return;
        }
        if (planRows.size() != 1) {
            errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, 2, "high_school_id",
                    "quota 工作表仅支持配合单条招生计划导入"));
            return;
        }
        Integer batch = planRows.get(0).intValue("batch");
        if (batch == null || batch != 2) {
            errors.add(new RowErrorDTO(ErrorCode.BAD_REQUEST, planRows.get(0).row(), "batch",
                    "quota 名额分配表仅适用于第二批计划"));
        }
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

    /** 一行通过格式校验的原始文本，键为表头名。 */
    private record RowData(int row, Map<String, String> values) {

        String text(String header) {
            return values.getOrDefault(header, "");
        }

        Integer intValue(String header) {
            String raw = text(header);
            if (raw.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(raw).intValueExact();
            } catch (ArithmeticException | NumberFormatException e) {
                return null;
            }
        }

        Long longValue(String header) {
            String raw = text(header);
            if (raw.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(raw).longValueExact();
            } catch (ArithmeticException | NumberFormatException e) {
                return null;
            }
        }
    }

    private static final class ParseOutcome {
        private final List<RowData> validRows = new ArrayList<>();
        private final List<RowErrorDTO> errors = new ArrayList<>();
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

    private static ColDef optionalDecRange(String header) {
        return new ColDef(header, false, Kind.DECIMAL, null, null);
    }

    private static BigDecimal toDecimal(Integer value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }
}
