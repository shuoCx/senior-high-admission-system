package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.StudentDTO;
import com.gzhu.admission.entity.Student;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 考生数据 CRUD。 */
@Service
@RequiredArgsConstructor
public class StudentService {

    private static final int MIN_SCORE = 0;
    private static final int MAX_SCORE = 750;

    private final StudentMapper studentMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<StudentDTO> page(Integer page, Integer size, String juniorId,
                                       Integer minScore, Integer maxScore, String keyword) {
        validateScoreParam(minScore);
        validateScoreParam(maxScore);
        if (minScore != null && maxScore != null && minScore > maxScore) {
            throw new BizException(ErrorCode.ILLEGAL_SCORE, "非法分数范围：最小值大于最大值");
        }
        Page<Student> p = PageSupport.of(page, size);
        LambdaQueryWrapper<Student> wrapper = new LambdaQueryWrapper<Student>()
                .eq(StringUtils.hasText(juniorId), Student::getJuniorId, juniorId)
                .ge(minScore != null, Student::getTotalScore, minScore)
                .le(maxScore != null, Student::getTotalScore, maxScore)
                .like(StringUtils.hasText(keyword), Student::getName, keyword)
                .orderByAsc(Student::getStudentId);
        studentMapper.selectPage(p, wrapper);
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public StudentDTO get(Long studentId) {
        return toDto(requireExisting(studentId));
    }

    public StudentDTO create(StudentDTO dto) {
        snapshotGuard.assertEditable();
        validateScore(dto.getTotalScore());
        Student entity = toEntity(dto);
        try {
            studentMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_TIE_RANK,
                    "重复同分序号：总分 " + dto.getTotalScore() + " / 同分序号 " + dto.getTieRank() + " 已存在");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "所属初中不存在：" + dto.getJuniorId());
        }
        return get(entity.getStudentId());
    }

    public StudentDTO update(Long studentId, StudentDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(studentId);
        validateScore(dto.getTotalScore());
        Student entity = toEntity(dto);
        entity.setStudentId(studentId);
        try {
            studentMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_TIE_RANK,
                    "重复同分序号：总分 " + dto.getTotalScore() + " / 同分序号 " + dto.getTieRank() + " 已存在");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "所属初中不存在：" + dto.getJuniorId());
        }
        return get(studentId);
    }

    public void delete(Long studentId) {
        snapshotGuard.assertEditable();
        requireExisting(studentId);
        try {
            studentMapper.deleteById(studentId);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    private void validateScore(Integer score) {
        if (score == null || score < MIN_SCORE || score > MAX_SCORE) {
            throw new BizException(ErrorCode.ILLEGAL_SCORE, "非法分数：" + score + " 超出范围 0~750");
        }
    }

    private void validateScoreParam(Integer score) {
        if (score != null && (score < MIN_SCORE || score > MAX_SCORE)) {
            throw new BizException(ErrorCode.ILLEGAL_SCORE, "非法分数：" + score + " 超出范围 0~750");
        }
    }

    private Student requireExisting(Long studentId) {
        Student entity = studentMapper.selectById(studentId);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "考生不存在：" + studentId);
        }
        return entity;
    }

    private Student toEntity(StudentDTO dto) {
        Student entity = new Student();
        entity.setStudentId(dto.getStudentId());
        entity.setName(dto.getName());
        entity.setJuniorId(dto.getJuniorId());
        entity.setTotalScore(dto.getTotalScore());
        entity.setTieRank(dto.getTieRank());
        return entity;
    }

    private StudentDTO toDto(Student entity) {
        StudentDTO dto = new StudentDTO();
        dto.setStudentId(entity.getStudentId());
        dto.setName(entity.getName());
        dto.setJuniorId(entity.getJuniorId());
        dto.setTotalScore(entity.getTotalScore());
        dto.setTieRank(entity.getTieRank());
        return dto;
    }
}
