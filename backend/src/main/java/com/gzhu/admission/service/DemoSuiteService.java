package com.gzhu.admission.service;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.dto.DemoSuiteFileDTO;
import com.gzhu.admission.dto.DemoSuiteFileResultDTO;
import com.gzhu.admission.dto.DemoSuiteImportRequest;
import com.gzhu.admission.dto.DemoSuiteImportResultDTO;
import com.gzhu.admission.dto.ImportResultDTO;
import com.gzhu.admission.dto.RunCreateRequest;
import com.gzhu.admission.dto.RunExecuteDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.service.importer.ExcelImportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「一键导入演示数据」：按固定依赖顺序把 docs/demo-data/{A|B}/ 下的 13 个 xlsx 导进演示库。
 *
 * <p>顺序不可调换（外键式依赖）：
 * <pre>
 * 初中学校 → 高中学校 → 考生 → 资格 → 计划 01~08 → 志愿
 * </pre>
 * 每个文件独立事务（与页面上单个文件导入完全同一套校验逻辑），
 * 任一文件失败即停止后续导入，并把该文件的错误明细原样回传。</p>
 *
 * <p>注意：导入失败时**不会**自动清场，已导入的前序文件仍然留在库里，
 * 返回结果里会明确说明，演示时按提示点「重置演示数据」即可重来。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoSuiteService {

    /** 套件内的一个文件 */
    private record SuiteFile(String entity, String fileName, String label) {
    }

    /** 固定导入顺序（不可调换） */
    private static final List<SuiteFile> SUITE_FILES = List.of(
            new SuiteFile("schools-junior", "junior-schools.xlsx", "初中学校"),
            new SuiteFile("schools-high", "high-schools.xlsx", "高中学校"),
            new SuiteFile("students", "students.xlsx", "考生"),
            new SuiteFile("qualifications", "qualifications.xlsx", "资格"),
            new SuiteFile("plans", "plans-01.xlsx", "招生计划 01"),
            new SuiteFile("plans", "plans-02.xlsx", "招生计划 02"),
            new SuiteFile("plans", "plans-03.xlsx", "招生计划 03"),
            new SuiteFile("plans", "plans-04.xlsx", "招生计划 04"),
            new SuiteFile("plans", "plans-05.xlsx", "招生计划 05"),
            new SuiteFile("plans", "plans-06.xlsx", "招生计划 06"),
            new SuiteFile("plans", "plans-07.xlsx", "招生计划 07"),
            new SuiteFile("plans", "plans-08.xlsx", "招生计划 08"),
            new SuiteFile("choices", "choices.xlsx", "志愿"));

    /** 可用套件 */
    private static final List<String> SETS = List.of("A", "B");

    /** 默认梯度参数（与演示基线一致） */
    private static final int DEFAULT_G1 = 712;
    private static final int DEFAULT_DELTA = 40;
    private static final int DEFAULT_L = 492;

    private final ExcelImportService excelImportService;
    private final DemoDataResetService demoDataResetService;
    private final RunExecutionService runExecutionService;

    /** 演示数据包根目录；留空时从进程工作目录向上查找 docs/demo-data */
    @Value("${admission.demo.data-dir:}")
    private String configuredDataDir;

    /** 套件清单（供前端展示顺序与文件名） */
    public List<DemoSuiteFileDTO> suiteFiles() {
        List<DemoSuiteFileDTO> files = new ArrayList<>();
        int order = 0;
        for (SuiteFile file : SUITE_FILES) {
            order++;
            files.add(new DemoSuiteFileDTO(file.entity(), file.fileName(), file.label(), order));
        }
        return files;
    }

    /** 实际存在的套件目录名（A / B） */
    public List<String> availableSets() {
        List<String> available = new ArrayList<>();
        for (String set : SETS) {
            try {
                if (Files.isDirectory(resolveDataDir().resolve(set))) {
                    available.add(set);
                }
            } catch (BizException ignored) {
                // 目录整体不存在时返回空列表
            }
        }
        return available;
    }

    /**
     * 定位演示数据包根目录。
     * 优先用配置项 admission.demo.data-dir；否则从 user.dir 逐级向上找 docs/demo-data。
     */
    public Path resolveDataDir() {
        if (configuredDataDir != null && !configuredDataDir.isBlank()) {
            Path configured = Path.of(configuredDataDir).toAbsolutePath().normalize();
            if (!Files.isDirectory(configured)) {
                throw new BizException(ErrorCode.BAD_REQUEST, "配置的演示数据目录不存在：" + configured);
            }
            return configured;
        }
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int depth = 0; depth < 8 && current != null; depth++) {
            Path candidate = current.resolve("docs").resolve("demo-data");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
            current = current.getParent();
        }
        throw new BizException(ErrorCode.NOT_FOUND,
                "找不到演示数据包目录 docs/demo-data（可用配置项 admission.demo.data-dir 指定绝对路径）");
    }

    /**
     * 一键导入：可选先重置 → 按序导入 13 个文件 → 可选跑一次投档。
     */
    public DemoSuiteImportResultDTO importSuite(DemoSuiteImportRequest request) {
        DemoSuiteImportRequest req = request == null ? new DemoSuiteImportRequest() : request;
        String set = normalizeSet(req.getSet());
        Path dir = resolveDataDir().resolve(set);
        if (!Files.isDirectory(dir)) {
            throw new BizException(ErrorCode.NOT_FOUND, "演示数据包套件目录不存在：" + dir);
        }

        // 先确认 13 个文件齐全，再动数据库，避免清完库才发现缺文件
        List<String> missing = new ArrayList<>();
        for (SuiteFile file : SUITE_FILES) {
            if (!Files.isRegularFile(dir.resolve(file.fileName()))) {
                missing.add(file.fileName());
            }
        }
        if (!missing.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND, "数据包缺少文件：" + String.join("、", missing));
        }

        DemoSuiteImportResultDTO result = new DemoSuiteImportResultDTO();
        result.setSet(set);
        result.setDir(dir.toString());

        if (req.getReset() == null || req.getReset()) {
            result.setReset(demoDataResetService.reset());
            log.info("[demo-suite] {} 套：已重置演示库，准备导入 {}", set, dir);
        }

        int order = 0;
        for (SuiteFile file : SUITE_FILES) {
            order++;
            DemoSuiteFileResultDTO fileResult = new DemoSuiteFileResultDTO();
            fileResult.setEntity(file.entity());
            fileResult.setFileName(file.fileName());
            fileResult.setLabel(file.label());
            fileResult.setOrder(order);
            result.getFiles().add(fileResult);

            Path path = dir.resolve(file.fileName());
            try (InputStream in = Files.newInputStream(path)) {
                ImportResultDTO imported = excelImportService.importStream(file.entity(), file.fileName(), in);
                fileResult.setSuccessCount(imported.getSuccessCount());
                fileResult.setErrorCount(imported.getErrorCount());
                fileResult.setErrors(imported.getErrors());
                boolean ok = imported.getErrorCount() == 0;
                fileResult.setOk(ok);
                fileResult.setMessage(ok
                        ? "导入成功 " + imported.getSuccessCount() + " 行"
                        : "校验未通过，整批未写入（" + imported.getErrorCount() + " 条错误）");
            } catch (BizException e) {
                fileResult.setOk(false);
                fileResult.setMessage(e.getMessage());
            } catch (IOException e) {
                fileResult.setOk(false);
                fileResult.setMessage("文件读取失败：" + e.getMessage());
            }

            result.setTotalSuccess(result.getTotalSuccess() + fileResult.getSuccessCount());
            result.setTotalErrors(result.getTotalErrors() + fileResult.getErrorCount());

            if (!Boolean.TRUE.equals(fileResult.getOk())) {
                result.setCompleted(false);
                result.setMessage("第 " + order + " 个文件「" + file.label() + "」导入失败，已停止后续导入；"
                        + "前面已成功的文件仍留在库中，如需重来请点「重置演示数据」");
                log.warn("[demo-suite] {} 套：{} 导入失败 -> {}", set, file.fileName(), fileResult.getMessage());
                return result;
            }
        }

        if (Boolean.TRUE.equals(req.getRun())) {
            try {
                RunCreateRequest runRequest = new RunCreateRequest();
                runRequest.setG1(orDefault(req.getG1(), DEFAULT_G1));
                runRequest.setDelta(orDefault(req.getDelta(), DEFAULT_DELTA));
                runRequest.setL(orDefault(req.getL(), DEFAULT_L));
                runRequest.setDataVersion(1);
                // 数据版本标签：让运行快照能区分 A 套 / B 套（重置后 run_id 会归 1）
                runRequest.setDataLabel(set + " 套");
                RunExecuteDTO run = runExecutionService.execute(runRequest);
                result.setRun(run);
                result.setMessage(set + " 套 13 个文件全部导入成功（累计 " + result.getTotalSuccess() + " 行），"
                        + "并已完成运行 " + run.getRunNo() + "：录取 " + run.getAdmittedCount()
                        + " 人 / 未录取 " + run.getUnadmittedCount() + " 人");
            } catch (BizException e) {
                result.setCompleted(false);
                result.setMessage(set + " 套 13 个文件全部导入成功，但运行失败：" + e.getMessage());
                return result;
            }
        } else {
            result.setMessage(set + " 套 13 个文件全部导入成功，累计 " + result.getTotalSuccess() + " 行");
        }

        result.setCompleted(true);
        return result;
    }

    private String normalizeSet(String set) {
        String normalized = set == null || set.isBlank() ? "A" : set.trim().toUpperCase(Locale.ROOT);
        if (!SETS.contains(normalized)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知演示数据包套件：" + set + "（可选 A / B）");
        }
        return normalized;
    }

    private int orDefault(Integer value, int fallback) {
        return value == null ? fallback : value;
    }
}
