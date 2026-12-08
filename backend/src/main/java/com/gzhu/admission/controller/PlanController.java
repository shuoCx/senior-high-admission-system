package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.service.PlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 招生计划接口。 */
@RestController
@RequestMapping("/api/data/plans")
@RequiredArgsConstructor
public class PlanController {

    private final PlanService planService;

    @GetMapping
    public Result<PageResult<PlanDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) Integer batch,
            @RequestParam(required = false) Integer category,
            @RequestParam(required = false) String highSchoolId,
            @RequestParam(required = false) String keyword) {
        return Result.ok(planService.page(page, size, batch, category, highSchoolId, keyword));
    }

    @GetMapping("/{id}")
    public Result<PlanDTO> detail(@PathVariable Long id) {
        return Result.ok(planService.get(id));
    }

    @PostMapping
    public Result<PlanDTO> create(@Valid @RequestBody PlanDTO dto) {
        return Result.ok(planService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<PlanDTO> update(@PathVariable Long id, @Valid @RequestBody PlanDTO dto) {
        return Result.ok(planService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        planService.delete(id);
        return Result.ok();
    }
}
