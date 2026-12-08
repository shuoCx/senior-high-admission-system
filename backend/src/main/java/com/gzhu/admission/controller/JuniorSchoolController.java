package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.JuniorSchoolDTO;
import com.gzhu.admission.service.JuniorSchoolService;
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

/** 初中数据接口。 */
@RestController
@RequestMapping("/api/data/schools-junior")
@RequiredArgsConstructor
public class JuniorSchoolController {

    private final JuniorSchoolService juniorSchoolService;

    @GetMapping
    public Result<PageResult<JuniorSchoolDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) String keyword) {
        return Result.ok(juniorSchoolService.page(page, size, keyword));
    }

    @GetMapping("/{id}")
    public Result<JuniorSchoolDTO> detail(@PathVariable String id) {
        return Result.ok(juniorSchoolService.get(id));
    }

    @PostMapping
    public Result<JuniorSchoolDTO> create(@Valid @RequestBody JuniorSchoolDTO dto) {
        return Result.ok(juniorSchoolService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<JuniorSchoolDTO> update(@PathVariable String id, @Valid @RequestBody JuniorSchoolDTO dto) {
        return Result.ok(juniorSchoolService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        juniorSchoolService.delete(id);
        return Result.ok();
    }
}
