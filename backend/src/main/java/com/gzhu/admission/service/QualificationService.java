package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.QualificationDTO;
import com.gzhu.admission.entity.AdmissionQualification;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionQualificationMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/** 自主招生资格 CRUD。 */
@Service
@RequiredArgsConstructor
public class QualificationService {

    private final AdmissionQualificationMapper qualificationMapper;
    private final HighSchoolMapper highSchoolMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<QualificationDTO> page(Integer page, Integer size, String highSchoolId,
                                             Long studentId, String keyword) {
        List<String> matchedSchoolIds = null;
        if (StringUtils.hasText(keyword)) {
            matchedSchoolIds = highSchoolMapper.selectList(new LambdaQueryWrapper<HighSchool>()
                            .like(HighSchool::getName, keyword))
                    .stream().map(HighSchool::getSchoolId).toList();
            if (matchedSchoolIds.isEmpty()) {
                return PageResult.of(0, List.of());
            }
        }
        Page<AdmissionQualification> p = PageSupport.of(page, size);
        LambdaQueryWrapper<AdmissionQualification> wrapper = new LambdaQueryWrapper<AdmissionQualification>()
                .eq(StringUtils.hasText(highSchoolId), AdmissionQualification::getHighSchoolId, highSchoolId)
                .eq(studentId != null, AdmissionQualification::getStudentId, studentId)
                .in(matchedSchoolIds != null, AdmissionQualification::getHighSchoolId, matchedSchoolIds)
                .orderByAsc(AdmissionQualification::getHighSchoolId)
                .orderByAsc(AdmissionQualification::getExamRank);
        qualificationMapper.selectPage(p, wrapper);
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public QualificationDTO get(Long id) {
        return toDto(requireExisting(id));
    }

    public QualificationDTO create(QualificationDTO dto) {
        snapshotGuard.assertEditable();
        AdmissionQualification entity = toEntity(dto);
        if (entity.getQualified() == null) {
            entity.setQualified(1);
        }
        try {
            qualificationMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_TIE_RANK,
                    "重复资格：该校考核排名已存在，或该考生已具备该校资格");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "考生或高中不存在");
        }
        return get(entity.getId());
    }

    public QualificationDTO update(Long id, QualificationDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(id);
        AdmissionQualification entity = toEntity(dto);
        entity.setId(id);
        try {
            qualificationMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_TIE_RANK,
                    "重复资格：该校考核排名已存在，或该考生已具备该校资格");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "考生或高中不存在");
        }
        return get(id);
    }

    public void delete(Long id) {
        snapshotGuard.assertEditable();
        requireExisting(id);
        try {
            qualificationMapper.deleteById(id);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    private AdmissionQualification requireExisting(Long id) {
        AdmissionQualification entity = qualificationMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "自主招生资格不存在：" + id);
        }
        return entity;
    }

    private AdmissionQualification toEntity(QualificationDTO dto) {
        AdmissionQualification entity = new AdmissionQualification();
        entity.setId(dto.getId());
        entity.setStudentId(dto.getStudentId());
        entity.setHighSchoolId(dto.getHighSchoolId());
        entity.setQualified(dto.getQualified());
        entity.setExamRank(dto.getExamRank());
        return entity;
    }

    private QualificationDTO toDto(AdmissionQualification entity) {
        QualificationDTO dto = new QualificationDTO();
        dto.setId(entity.getId());
        dto.setStudentId(entity.getStudentId());
        dto.setHighSchoolId(entity.getHighSchoolId());
        dto.setQualified(entity.getQualified());
        dto.setExamRank(entity.getExamRank());
        return dto;
    }
}
