package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.RunCreateRequest;
import com.gzhu.admission.dto.RunDTO;
import com.gzhu.admission.dto.RunDetailDTO;
import com.gzhu.admission.dto.RunExecuteDTO;
import com.gzhu.admission.service.RunExecutionService;
import com.gzhu.admission.service.RunQueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 投档执行接口（契约 §6）。
 *
 * <p>POST 创建并执行一次完整投档；GET 只查不推算。</p>
 */
@RestController
@RequestMapping("/api/runs")
@RequiredArgsConstructor
public class RunController {

    private final RunQueryService runQueryService;
    private final RunExecutionService runExecutionService;

    /**
     * 创建并执行一次投档（契约 §6：POST /api/runs，请求体 {g1, delta, l}）。
     *
     * <p>同步执行：接口返回即投档结束。运行前校验不通过返回 1001~1005，
     * 此时不创建运行记录（R-I06）。</p>
     */
    @PostMapping
    public Result<RunExecuteDTO> execute(@Valid @RequestBody RunCreateRequest request) {
        return Result.ok(runExecutionService.execute(request));
    }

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
