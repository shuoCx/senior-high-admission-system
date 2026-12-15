package com.gzhu.admission.controller;

import com.gzhu.admission.service.export.ExportService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 结果导出接口（P1-6，契约：GET /api/runs/{id}/export?type=）。
 */
@RestController
@RequestMapping("/api/runs/{runId}")
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    /**
     * @param type results（录取名单，默认）/ stats（统计报表）/ reasons（未录取原因）
     */
    @GetMapping("/export")
    public void export(@PathVariable Long runId,
                       @RequestParam(required = false) String type,
                       HttpServletResponse response) throws IOException {
        exportService.export(runId, type, response);
    }
}
