package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.ChoiceDTO;
import com.gzhu.admission.entity.Application;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.ApplicationMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/** 志愿 CRUD。 */
@Service
@RequiredArgsConstructor
public class ChoiceService {

    /** 批次 → 志愿序号上限（R-D01）。 */
    private static final int[] ORDER_LIMITS = {0, 1, 3, 6, 6};

    private final ApplicationMapper applicationMapper;
    private final HighSchoolMapper highSchoolMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<ChoiceDTO> page(Integer page, Integer size, Long studentId, Integer batch,
                                      String targetSchoolId, String keyword) {
        List<String> matchedSchoolIds = null;
        if (StringUtils.hasText(keyword)) {
            matchedSchoolIds = highSchoolMapper.selectList(new LambdaQueryWrapper<HighSchool>()
                            .like(HighSchool::getName, keyword))
                    .stream().map(HighSchool::getSchoolId).toList();
            if (matchedSchoolIds.isEmpty()) {
                return PageResult.of(0, List.of());
            }
        }
        Page<Application> p = PageSupport.of(page, size);
        LambdaQueryWrapper<Application> wrapper = new LambdaQueryWrapper<Application>()
                .eq(studentId != null, Application::getStudentId, studentId)
                .eq(batch != null, Application::getBatch, batch)
                .eq(StringUtils.hasText(targetSchoolId), Application::getTargetSchoolId, targetSchoolId)
                .in(matchedSchoolIds != null, Application::getTargetSchoolId, matchedSchoolIds)
                .orderByAsc(Application::getStudentId)
                .orderByAsc(Application::getBatch)
                .orderByAsc(Application::getChoiceOrder);
        applicationMapper.selectPage(p, wrapper);
        return new PageResult<>(p.getTotal(), p.getRecords().stream().map(this::toDto).toList());
    }

    public ChoiceDTO get(Long id) {
        return toDto(requireExisting(id));
    }

    public ChoiceDTO create(ChoiceDTO dto) {
        snapshotGuard.assertEditable();
        validateOrder(dto.getBatch(), dto.getChoiceOrder());
        Application entity = toEntity(dto);
        try {
            applicationMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_CHOICE,
                    "重复志愿：同一批次不能填报相同高中，或志愿序号已被占用");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "考生或目标高中不存在");
        }
        return get(entity.getId());
    }

    public ChoiceDTO update(Long id, ChoiceDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(id);
        validateOrder(dto.getBatch(), dto.getChoiceOrder());
        Application entity = toEntity(dto);
        entity.setId(id);
        try {
            applicationMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_CHOICE,
                    "重复志愿：同一批次不能填报相同高中，或志愿序号已被占用");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "考生或目标高中不存在");
        }
        return get(id);
    }

    public void delete(Long id) {
        snapshotGuard.assertEditable();
        requireExisting(id);
        try {
            applicationMapper.deleteById(id);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    private void validateOrder(Integer batch, Integer choiceOrder) {
        if (batch == null || batch < 1 || batch > 4) {
            throw new BizException(ErrorCode.BAD_REQUEST, "批次必须为 1~4");
        }
        int limit = ORDER_LIMITS[batch];
        if (choiceOrder == null || choiceOrder < 1 || choiceOrder > limit) {
            throw new BizException(ErrorCode.DUPLICATE_CHOICE,
                    "志愿序号超出上限：第 " + batch + " 批最多 " + limit + " 个志愿");
        }
    }

    private Application requireExisting(Long id) {
        Application entity = applicationMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "志愿不存在：" + id);
        }
        return entity;
    }

    private Application toEntity(ChoiceDTO dto) {
        Application entity = new Application();
        entity.setId(dto.getId());
        entity.setYear(dto.getYear());
        entity.setStudentId(dto.getStudentId());
        entity.setBatch(dto.getBatch());
        entity.setChoiceOrder(dto.getChoiceOrder());
        entity.setTargetSchoolId(dto.getTargetSchoolId());
        return entity;
    }

    private ChoiceDTO toDto(Application entity) {
        ChoiceDTO dto = new ChoiceDTO();
        dto.setId(entity.getId());
        dto.setYear(entity.getYear());
        dto.setStudentId(entity.getStudentId());
        dto.setBatch(entity.getBatch());
        dto.setChoiceOrder(entity.getChoiceOrder());
        dto.setTargetSchoolId(entity.getTargetSchoolId());
        return dto;
    }
}
