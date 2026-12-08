package com.gzhu.admission.controller;

import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.common.Result;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.service.ChoiceService;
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

/** 志愿接口。 */
@RestController
@RequestMapping("/api/data/choices")
@RequiredArgsConstructor
public class ChoiceController {

    private final ChoiceService choiceService;

    @GetMapping
    public Result<PageResult<ChoiceDTO>> list(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "20") Integer size,
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Integer batch,
            @RequestParam(required = false) String targetSchoolId,
            @RequestParam(required = false) String keyword) {
        return Result.ok(choiceService.page(page, size, studentId, batch, targetSchoolId, keyword));
    }

    @GetMapping("/{id}")
    public Result<ChoiceDTO> detail(@PathVariable Long id) {
        return Result.ok(choiceService.get(id));
    }

    @PostMapping
    public Result<ChoiceDTO> create(@Valid @RequestBody ChoiceDTO dto) {
        return Result.ok(choiceService.create(dto));
    }

    @PutMapping("/{id}")
    public Result<ChoiceDTO> update(@PathVariable Long id, @Valid @RequestBody ChoiceDTO dto) {
        return Result.ok(choiceService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        choiceService.delete(id);
        return Result.ok();
    }
}
