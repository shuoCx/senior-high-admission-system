package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.RunDTO;
import com.gzhu.admission.dto.RunDetailDTO;
import com.gzhu.admission.service.RunQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 投档执行只读查询接口（只查不推算）。 */
@RestController
@RequestMapping("/api/runs")
@RequiredArgsConstructor
public class RunController {

    private final RunQueryService runQueryService;

    @GetMapping
    public Result<PageResult<RunDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size) {
        return Result.ok(runQueryService.page(page, size));
    }

    @GetMapping("/{id}")
    public Result<RunDetailDTO> detail(@PathVariable Long id) {
        return Result.ok(runQueryService.detail(id));
    }
}
