package com.gzhu.admission.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gzhu.admission.common.ErrorCode;
import com.gzhu.admission.common.PageResult;
import com.gzhu.admission.dto.PlanDTO;
import com.gzhu.admission.dto.QuotaAllocationDTO;
import com.gzhu.admission.entity.AdmissionPlan;
import com.gzhu.admission.entity.HighSchool;
import com.gzhu.admission.entity.QuotaAllocation;
import com.gzhu.admission.exception.BizException;
import com.gzhu.admission.mapper.AdmissionPlanMapper;
import com.gzhu.admission.mapper.HighSchoolMapper;
import com.gzhu.admission.mapper.QuotaAllocationMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 招生计划 CRUD，第二批同步维护名额分配子表。 */
@Service
@RequiredArgsConstructor
public class PlanService {

    private final AdmissionPlanMapper admissionPlanMapper;
    private final QuotaAllocationMapper quotaAllocationMapper;
    private final HighSchoolMapper highSchoolMapper;
    private final SnapshotGuard snapshotGuard;

    public PageResult<PlanDTO> page(Integer page, Integer size, Integer batch, Integer category,
                                    String highSchoolId, String keyword) {
        List<String> matchedSchoolIds = null;
        if (StringUtils.hasText(keyword)) {
            matchedSchoolIds = highSchoolMapper.selectList(new LambdaQueryWrapper<HighSchool>()
                            .like(HighSchool::getName, keyword))
                    .stream().map(HighSchool::getSchoolId).toList();
            if (matchedSchoolIds.isEmpty()) {
                return PageResult.of(0, List.of());
            }
        }
        Page<AdmissionPlan> p = PageSupport.of(page, size);
        LambdaQueryWrapper<AdmissionPlan> wrapper = new LambdaQueryWrapper<AdmissionPlan>()
                .eq(batch != null, AdmissionPlan::getBatch, batch)
                .eq(category != null, AdmissionPlan::getCategory, category)
                .eq(StringUtils.hasText(highSchoolId), AdmissionPlan::getHighSchoolId, highSchoolId)
                .in(matchedSchoolIds != null, AdmissionPlan::getHighSchoolId, matchedSchoolIds)
                .orderByAsc(AdmissionPlan::getPlanId);
        admissionPlanMapper.selectPage(p, wrapper);
        List<PlanDTO> list = p.getRecords().stream().map(this::toDto).toList();
        fillQuota(list);
        return new PageResult<>(p.getTotal(), list);
    }

    public PlanDTO get(Long planId) {
        PlanDTO dto = toDto(requireExisting(planId));
        if (isQuotaPlan(dto.getBatch())) {
            dto.setQuotaAllocations(quotaAllocationMapper.selectList(
                            new LambdaQueryWrapper<QuotaAllocation>()
                                    .eq(QuotaAllocation::getPlanId, planId)
                                    .orderByAsc(QuotaAllocation::getId))
                    .stream().map(this::toQuotaDto).toList());
        }
        return dto;
    }

    @Transactional
    public PlanDTO create(PlanDTO dto) {
        snapshotGuard.assertEditable();
        AdmissionPlan entity = toEntity(dto);
        try {
            admissionPlanMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.INVALID_PLAN, "无效计划：该高中在该批次该类别下已有计划");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.INVALID_PLAN, "无效计划：高中不存在 " + dto.getHighSchoolId());
        }
        syncQuota(entity.getPlanId(), dto.getBatch(), dto.getQuotaAllocations());
        return get(entity.getPlanId());
    }

    @Transactional
    public PlanDTO update(Long planId, PlanDTO dto) {
        snapshotGuard.assertEditable();
        requireExisting(planId);
        AdmissionPlan entity = toEntity(dto);
        entity.setPlanId(planId);
        try {
            admissionPlanMapper.updateById(entity);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.INVALID_PLAN, "无效计划：该高中在该批次该类别下已有计划");
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.INVALID_PLAN, "无效计划：高中不存在 " + dto.getHighSchoolId());
        }
        syncQuota(planId, dto.getBatch(), dto.getQuotaAllocations());
        return get(planId);
    }

    @Transactional
    public void delete(Long planId) {
        snapshotGuard.assertEditable();
        requireExisting(planId);
        quotaAllocationMapper.delete(new LambdaQueryWrapper<QuotaAllocation>()
                .eq(QuotaAllocation::getPlanId, planId));
        try {
            admissionPlanMapper.deleteById(planId);
        } catch (DataIntegrityViolationException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该记录存在引用，不能删除");
        }
    }

    /** 先删后插：同步第二批名额分配子表。 */
    private void syncQuota(Long planId, Integer batch, List<QuotaAllocationDTO> allocations) {
        quotaAllocationMapper.delete(new LambdaQueryWrapper<QuotaAllocation>()
                .eq(QuotaAllocation::getPlanId, planId));
        if (!isQuotaPlan(batch) || allocations == null) {
            return;
        }
        for (QuotaAllocationDTO dto : allocations) {
            if (dto == null || !StringUtils.hasText(dto.getJuniorId()) || dto.getAllocatedQuota() == null) {
                throw new BizException(ErrorCode.BAD_REQUEST, "名额分配数据不完整");
            }
            QuotaAllocation entity = new QuotaAllocation();
            entity.setPlanId(planId);
            entity.setJuniorId(dto.getJuniorId());
            entity.setAllocatedQuota(dto.getAllocatedQuota());
            try {
                quotaAllocationMapper.insert(entity);
            } catch (DuplicateKeyException e) {
                throw new BizException(ErrorCode.INVALID_PLAN,
                        "无效计划：初中 " + dto.getJuniorId() + " 的名额分配重复");
            } catch (DataIntegrityViolationException e) {
                throw new BizException(ErrorCode.INVALID_PLAN,
                        "无效计划：初中不存在 " + dto.getJuniorId());
            }
        }
    }

    private void fillQuota(List<PlanDTO> plans) {
        List<Long> planIds = plans.stream()
                .filter(p -> isQuotaPlan(p.getBatch()))
                .map(PlanDTO::getPlanId)
                .toList();
        if (planIds.isEmpty()) {
            return;
        }
        List<QuotaAllocation> rows = quotaAllocationMapper.selectList(
                new LambdaQueryWrapper<QuotaAllocation>()
                        .in(QuotaAllocation::getPlanId, planIds)
                        .orderByAsc(QuotaAllocation::getId));
        Map<Long, List<QuotaAllocationDTO>> grouped = rows.stream()
                .map(this::toQuotaDto)
                .collect(Collectors.groupingBy(QuotaAllocationDTO::getPlanId));
        plans.forEach(p -> {
            if (isQuotaPlan(p.getBatch())) {
                p.setQuotaAllocations(grouped.getOrDefault(p.getPlanId(), List.of()));
            }
        });
    }

    private boolean isQuotaPlan(Integer batch) {
        return batch != null && batch == 2;
    }

    private AdmissionPlan requireExisting(Long planId) {
        AdmissionPlan entity = admissionPlanMapper.selectById(planId);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "招生计划不存在：" + planId);
        }
        return entity;
    }

    private AdmissionPlan toEntity(PlanDTO dto) {
        AdmissionPlan entity = new AdmissionPlan();
        entity.setPlanId(dto.getPlanId());
        entity.setYear(dto.getYear());
        entity.setHighSchoolId(dto.getHighSchoolId());
        entity.setBatch(dto.getBatch());
        entity.setCategory(dto.getCategory());
        entity.setInitialQuota(dto.getInitialQuota());
        entity.setControlLine(dto.getControlLine());
        return entity;
    }

    private PlanDTO toDto(AdmissionPlan entity) {
        PlanDTO dto = new PlanDTO();
        dto.setPlanId(entity.getPlanId());
        dto.setYear(entity.getYear());
        dto.setHighSchoolId(entity.getHighSchoolId());
        dto.setBatch(entity.getBatch());
        dto.setCategory(entity.getCategory());
        dto.setInitialQuota(entity.getInitialQuota());
        dto.setControlLine(entity.getControlLine());
        return dto;
    }

    private QuotaAllocationDTO toQuotaDto(QuotaAllocation entity) {
        QuotaAllocationDTO dto = new QuotaAllocationDTO();
        dto.setId(entity.getId());
        dto.setPlanId(entity.getPlanId());
        dto.setJuniorId(entity.getJuniorId());
        dto.setAllocatedQuota(entity.getAllocatedQuota());
        return dto;
    }
}
