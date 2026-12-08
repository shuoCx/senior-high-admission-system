package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.service.QualificationService;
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

/** 自主招生资格接口。 */
@RestController
@RequestMapping("/api/data/qualifications")
@RequiredArgsConstructor
public class QualificationController {

    private final QualificationService qualificationService;

    @GetMapping
    public Result<PageResult<QualificationDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) String highSchoolId,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) String keyword) {
        return Result.ok(qualificationService.page(page, size, highSchoolId, studentId, keyword));
    }

    @GetMapping("/{id}")
    public Result<QualificationDTO> detail(@PathVariable Long id) {
        return Result.ok(qualificationService.get(id));
    }

    @PostMapping
    public Result<QualificationDTO> create(@Valid @RequestBody QualificationDTO dto) {
        return Result.ok(qualificationService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<QualificationDTO> update(@PathVariable Long id, @Valid @RequestBody QualificationDTO dto) {
        return Result.ok(qualificationService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        qualificationService.delete(id);
        return Result.ok();
    }
}
