package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.service.StudentService;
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

/** 考生数据接口。 */
@RestController
@RequestMapping("/api/data/students")
@RequiredArgsConstructor
public class StudentController {

    private final StudentService studentService;

    @GetMapping
    public Result<PageResult<StudentDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) String juniorId,
            @RequestParam(required = false) Integer minScore,
            @RequestParam(required = false) Integer maxScore,
            @RequestParam(required = false) String keyword) {
        return Result.ok(studentService.page(page, size, juniorId, minScore, maxScore, keyword));
    }

    @GetMapping("/{id}")
    public Result<StudentDTO> detail(@PathVariable Long id) {
        return Result.ok(studentService.get(id));
    }

    @PostMapping
    public Result<StudentDTO> create(@Valid @RequestBody StudentDTO dto) {
        return Result.ok(studentService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<StudentDTO> update(@PathVariable Long id, @Valid @RequestBody StudentDTO dto) {
        return Result.ok(studentService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        studentService.delete(id);
        return Result.ok();
    }
}
