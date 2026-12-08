package com.gzhu.admission.controller;

import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.ImportResultDTO;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.service.importer.ExcelImportService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;

/** Excel 导入接口：POST /api/data/{entity}/import。 */
@RestController
@RequestMapping("/api/data")
@RequiredArgsConstructor
public class ImportController {

    /** 支持导入的实体键（与接口契约一致） */
    private static final Set<String> SUPPORTED_ENTITIES = Set.of(
            "schools-high", "schools-junior", "students", "plans", "qualifications", "choices");

    private final ExcelImportService excelImportService;

    @PostMapping("/{entity}/import")
    public Result<ImportResultDTO> importFile(@PathVariable String entity,
                                              @RequestPart("file") MultipartFile file) {
        if (!SUPPORTED_ENTITIES.contains(entity)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "未知实体类型：" + entity);
        }
        return Result.ok(excelImportService.importFile(entity, file));
    }
}
