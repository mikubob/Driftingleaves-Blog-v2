package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperiencePublicQueryDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.entity.CvExperience;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.ExperienceMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IExperienceService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.ExperiencePublicVO;
import com.xuan.vo.ManualOrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 经历服务实现类，提供公开展示和后台管理。
 * 写入经历时在同一事务内同步标志和正文图片引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class ExperienceServiceImpl implements IExperienceService {

    private final ManualOrderService manualOrderService;
    private final ExperienceMapper experienceMapper;
    private final AdminGuard adminGuard;
    private final FileUrlUtils fileUrls;

    /**
     * 查询公开经历列表。
     *
     * @param query 分页及筛选条件
     * @return 公开经历分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.EXPERIENCES,
            key = "'page:' + #p0.page + ':' + #p0.pageSize + ':' + (#p0.experienceType ?: '')",
            unless = "#result == null")
    public PageResult<ExperiencePublicVO> publicItems(ExperiencePublicQueryDTO query) {
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page,
                ExperienceQueryDTO.builder().experienceType(query.getExperienceType()).build(), true);
        IPage<ExperiencePublicVO> result = rows.convert(row -> ExperiencePublicVO.builder()
                .experienceId(row.getExperienceId())
                .experienceType(row.getExperienceType())
                .title(row.getTitle())
                .subtitle(row.getSubtitle())
                .logoUrl(row.getLogoUrl())
                .startDate(row.getStartDate())
                .endDate(row.getEndDate())
                .sortOrder(row.getSortOrder())
                .htmlContent(MarkdownUtils.toHtml(row.getContent()))
                .build());
        return PageResult.from(result);
    }

    /**
     * 分页查询后台经历。
     *
     * @param query 分页及筛选条件
     * @return 后台经历分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CvExperience> listItems(ExperienceQueryDTO query) {
        adminGuard.requireAll("cv:experience:query");
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询经历详情。
     *
     * @param id 经历 ID
     * @return 经历详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CvExperience detail(long id) {
        adminGuard.requireAll("cv:experience:query");
        return requireItem(experienceMapper.selectById(id));
    }

    /**
     * 新增经历并返回保存后的资料。
     *
     * @param request 经历写入参数
     * @return 创建后的经历
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "cv:experience", permission = "cv:experience:create")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public CvExperience create(ExperienceCreateDTO request) {
        // 校验标志地址。
        validate(request);

        adminGuard.requireAll("cv:experience:create");

        // 保存经历和初始状态。
        CvExperience row = new CvExperience();
        assign(row, request);
        row.setStatus(request.getStatus());
        experienceMapper.insert(row);

        // 同步标志和正文图片引用，再回查保存后的资料。
        fileUrls.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return experienceMapper.selectById(row.getExperienceId());
    }

    /**
     * 更新经历。
     *
     * @param id 经历 ID
     * @param request 经历写入参数
     * @return 更新后的经历
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:experience", permission = "cv:experience:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public CvExperience update(long id, ExperienceWriteDTO request) {
        // 校验标志地址。
        validate(request);

        CvExperience row = loadExperience(id, "update");

        // 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        experienceMapper.replace(row);

        // 同步标志和正文图片引用，再回查保存后的资料。
        fileUrls.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return experienceMapper.selectById(id);
    }

    /**
     * 批量删除经历，先检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:experience", permission = "cv:experience:delete")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void deleteBatch(List<String> items) {
        adminGuard.requireAll("cv:experience:delete");
        List<Long> ids = BatchUtils.ids(items);
        List<CvExperience> rows = experienceMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 全部校验通过后删除经历并清理文件引用。
        for (CvExperience row : rows) {
            long id = row.getExperienceId();
            experienceMapper.deleteById(id);
            fileUrls.clear("EXPERIENCE", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标，再仅写状态。
     *
     * @param items 选中的记录 ID
     * @param status 目标状态
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        adminGuard.requireAll("cv:experience:update");
        List<Long> ids = BatchUtils.ids(items);
        List<CvExperience> rows = experienceMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 只写入发生变化的状态。
        for (CvExperience row : rows) {
            if (row.getStatus() != status) {
                experienceMapper.updateStatus(row.getExperienceId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部经历的排序，需要查询与更新权限。
     *
     * @return 完整顺序
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("cv:experience:query");
        adminGuard.requireAll("cv:experience:update");
        return manualOrderService.snapshot(ManualOrderScope.EXPERIENCE, null);
    }

    /**
     * 保存经历排序，提交的 ID 必须与当前范围完全一致。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheConstant.EXPERIENCES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("cv:experience:update");

        manualOrderService.save(ManualOrderScope.EXPERIENCE, null, orderedIds);
    }

    /**
     * 校验标志地址，不访问外部资源。
     *
     * @param request 经历写入参数
     */
    private void validate(ExperienceWriteDTO request) {
        if (!UrlUtils.valid(request.getLogoUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_EXPERIENCE_MEDIA_URL);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     *
     * @param row 经历记录
     * @param request 经历写入参数
     */
    private void assign(CvExperience row, ExperienceWriteDTO request) {
        row.setExperienceType(request.getExperienceType());
        row.setTitle(request.getTitle());
        row.setSubtitle(request.getSubtitle());
        row.setLogoUrl(request.getLogoUrl());
        row.setContent(request.getContent());
        row.setStartDate(request.getStartDate());
        row.setEndDate(request.getEndDate());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 确认操作权限后读取目标记录。
     *
     * @param id 经历 ID
     * @param operation 操作权限后缀
     * @return 经历记录
     */
    private CvExperience loadExperience(long id, String operation) {
        return adminGuard.requireResource("cv:experience:" + operation, true,
                () -> experienceMapper.selectById(id), MessageConstant.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 经历记录
     * @return 已确认存在的经历记录
     */
    private CvExperience requireItem(CvExperience row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                    MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }
}
