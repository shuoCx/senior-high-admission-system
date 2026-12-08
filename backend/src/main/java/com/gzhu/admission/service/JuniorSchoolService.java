package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.JuniorSchoolDTO;
import com.gzhu.admission.entity.JuniorSchool;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.JuniorSchoolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 初中数据 CRUD。 */
@Service
@RequiredArgsConstructor
public class JuniorSchoolService {

    private final JuniorSchoolMapper juniorSchoolMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<JuniorSchoolDTO> page(Integer page, Integer size, String keyword) {
        Page<JuniorSchool> p = PageSupport.of(page, size);
        LambdaQueryWrapper<JuniorSchool> wrapper = new LambdaQueryWrapper<JuniorSchool>()
                .like(StringUtils.hasText(keyword), JuniorSchool::getName, keyword)
                .orderByAsc(JuniorSchool::getSchoolId);
        juniorSchoolMapper.selectPage(p, wrapper);
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public JuniorSchoolDTO get(String schoolId) {
        return toDto(requireExisting(schoolId));
    }

    public JuniorSchoolDTO create(JuniorSchoolDTO dto) {
        snapshotGuard.assertEditable();
        if (!StringUtils.hasText(dto.getSchoolId())) {
            throw new BizException(ErrorCode.BAD_REQUEST, "初中编号不能为空");
        }
        try {
            juniorSchoolMapper.insert(toEntity(dto));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "初中编号已存在：" + dto.getSchoolId());
        }
        return get(dto.getSchoolId());
    }

    public JuniorSchoolDTO update(String schoolId, JuniorSchoolDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(schoolId);
        JuniorSchool entity = toEntity(dto);
        entity.setSchoolId(schoolId);
        try {
            juniorSchoolMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "初中编号已存在：" + schoolId);
        }
        return get(schoolId);
    }

    public void delete(String schoolId) {
        snapshotGuard.assertEditable();
        requireExisting(schoolId);
        try {
            juniorSchoolMapper.deleteById(schoolId);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    private JuniorSchool requireExisting(String schoolId) {
        JuniorSchool entity = juniorSchoolMapper.selectById(schoolId);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "初中不存在：" + schoolId);
        }
        return entity;
    }

    private JuniorSchool toEntity(JuniorSchoolDTO dto) {
        JuniorSchool entity = new JuniorSchool();
        entity.setSchoolId(dto.getSchoolId());
        entity.setName(dto.getName());
        entity.setYear(dto.getYear());
        return entity;
    }

    private JuniorSchoolDTO toDto(JuniorSchool entity) {
        JuniorSchoolDTO dto = new JuniorSchoolDTO();
        dto.setSchoolId(entity.getSchoolId());
        dto.setName(entity.getName());
        dto.setYear(entity.getYear());
        return dto;
    }
}
