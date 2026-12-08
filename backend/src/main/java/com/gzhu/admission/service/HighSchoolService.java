package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.HighSchoolDTO;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.HighSchoolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 高中数据 CRUD。 */
@Service
@RequiredArgsConstructor
public class HighSchoolService {

    private final HighSchoolMapper highSchoolMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<HighSchoolDTO> page(Integer page, Integer size, Integer gradeType,
                                          Integer recruitBatch, String keyword) {
        Page<HighSchool> p = PageSupport.of(page, size);
        LambdaQueryWrapper<HighSchool> wrapper = new LambdaQueryWrapper<HighSchool>()
                .eq(gradeType != null, HighSchool::getGradeType, gradeType)
                .eq(recruitBatch != null, HighSchool::getRecruitBatch, recruitBatch)
                .like(StringUtils.hasText(keyword), HighSchool::getName, keyword)
                .orderByAsc(HighSchool::getSchoolId);
        highSchoolMapper.selectPage(p, wrapper);
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public HighSchoolDTO get(String schoolId) {
        return toDto(requireExisting(schoolId));
    }

    public HighSchoolDTO create(HighSchoolDTO dto) {
        snapshotGuard.assertEditable();
        if (!StringUtils.hasText(dto.getSchoolId())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "高中编号不能为空");
        }
        try {
            highSchoolMapper.insert(toEntity(dto));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "高中编号已存在：" + dto.getSchoolId());
        }
        return get(dto.getSchoolId());
    }

    public HighSchoolDTO update(String schoolId, HighSchoolDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(schoolId);
        HighSchool entity = toEntity(dto);
        entity.setSchoolId(schoolId);
        try {
            highSchoolMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "高中编号已存在：" + schoolId);
        }
        return get(schoolId);
    }

    public void delete(String schoolId) {
        snapshotGuard.assertEditable();
        requireExisting(schoolId);
        try {
            highSchoolMapper.deleteById(schoolId);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    private HighSchool requireExisting(String schoolId) {
        HighSchool entity = highSchoolMapper.selectById(schoolId);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "高中不存在：" + schoolId);
        }
        return entity;
    }

    private HighSchool toEntity(HighSchoolDTO dto) {
        HighSchool entity = new HighSchool();
        entity.setSchoolId(dto.getSchoolId());
        entity.setName(dto.getName());
        entity.setGradeType(dto.getGradeType());
        entity.setRecruitBatch(dto.getRecruitBatch());
        entity.setYear(dto.getYear());
        return entity;
    }

    private HighSchoolDTO toDto(HighSchool entity) {
        HighSchoolDTO dto = new HighSchoolDTO();
        dto.setSchoolId(entity.getSchoolId());
        dto.setName(entity.getName());
        dto.setGradeType(entity.getGradeType());
        dto.setRecruitBatch(entity.getRecruitBatch());
        dto.setYear(entity.getYear());
        return dto;
    }
}
