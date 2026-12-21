package com.gzhu.admission.controller;

import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.CompareResultDTO;
import com.gzhu.admission.service.CompareService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对照实验接口（契约 §6：GET /api/runs/{idA}/compare/{idB}）。
 *
 * <p>两次运行的结果并排 + 差异列表 + 差异原因，H 的滑档对照演示直接消费本端点。</p>
 */
@RestController
@RequestMapping("/api/runs")
@RequiredArgsConstructor
public class CompareController {

    private final CompareService compareService;

    @GetMapping("/{idA}/compare/{idB}")
    public Result<CompareResultDTO> compare(@PathVariable Long idA, @PathVariable Long idB) {
        return Result.ok(compareService.compare(idA, idB));
    }
}
