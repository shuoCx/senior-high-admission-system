package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.HighSchoolDTO;
import com.gzhu.admission.service.HighSchoolService;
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

/** 高中数据接口。 */
@RestController
@RequestMapping("/api/data/schools-high")
@RequiredArgsConstructor
public class HighSchoolController {

    private final HighSchoolService highSchoolService;

    @GetMapping
    public Result<PageResult<HighSchoolDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) Integer gradeType,
            @RequestParam(required = false) Integer recruitBatch,
            @RequestParam(required = false) String keyword) {
        return Result.ok(highSchoolService.page(page, size, gradeType, recruitBatch, keyword));
    }

    @GetMapping("/{id}")
    public Result<HighSchoolDTO> detail(@PathVariable String id) {
        return Result.ok(highSchoolService.get(id));
    }

    @PostMapping
    public Result<HighSchoolDTO> create(@Valid @RequestBody HighSchoolDTO dto) {
        return Result.ok(highSchoolService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<HighSchoolDTO> update(@PathVariable String id, @Valid @RequestBody HighSchoolDTO dto) {
        return Result.ok(highSchoolService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        highSchoolService.delete(id);
        return Result.ok();
    }
}
