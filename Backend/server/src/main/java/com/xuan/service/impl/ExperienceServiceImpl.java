package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteMessages;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperienceQueryDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.entity.CvExperience;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ExperienceMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.IExperienceService;
import com.xuan.service.ManualOrderService;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.UrlPolicy;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.ExperiencePublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 经历服务实现类，提供公开展示和后台管理。
 * 写入经历时在同一事务内同步标志和正文图片引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class ExperienceServiceImpl extends ServiceImpl<ExperienceMapper, CvExperience> implements IExperienceService {

    private final ManualOrderService manualOrderService;
    private final ExperienceMapper experienceMapper;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 查询公开经历列表。
     *
     * @param query 分页及筛选条件
     * @return 公开经历分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.EXPERIENCES,
            key = "'page:' + #p0.page + ':' + #p0.pageSize + ':' + (#p0.experienceType ?: '')",
            unless = "#result == null")
    public PageResult<ExperiencePublicVO> publicItems(ExperienceQueryDTO query) {
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page, query, true);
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
     * 根据 ID 查询经历详情及版本。
     *
     * @param id 经历 ID
     * @return 经历详情及当前版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<CvExperience> detail(long id) {
        adminGuard.requireAll("cv:experience:query");
        CvExperience row = requireItem(experienceMapper.selectById(id));
        return profile(row);
    }

    /**
     * 新增经历并返回保存后的资料和版本。
     *
     * @param request 经历写入参数
     * @return 创建后的经历及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "cv:experience", permission = "cv:experience:create")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> create(ExperienceCreateDTO request) {
        // 1. 校验标志地址。
        validate(request);

        // 2. 锁住操作者后复核新增权限。
        adminGuard.lockActorAndRequireAll("cv:experience:create");

        // 3. 保存经历和初始状态。
        CvExperience row = new CvExperience();
        assign(row, request);
        row.setStatus(request.getStatus());
        experienceMapper.insert(row);

        // 4. 同步标志和正文图片引用，再回查保存后的资料和版本。
        fileReferences.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        CvExperience saved = experienceMapper.selectById(row.getExperienceId());
        return profile(saved);
    }

    /**
     * 更新经历，版本不一致时拒绝覆盖。
     *
     * @param id 经历 ID
     * @param request 经历写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的经历及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:experience", permission = "cv:experience:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> update(long id, ExperienceWriteDTO request, String revision) {
        // 1. 校验标志地址。
        validate(request);

        // 2. 依次锁住操作者和经历，复核权限后检查版本。
        CvExperience row = lockExperience(id, "update");
        RevisionUtils.check(profile(row).getRevision(), revision);

        // 3. 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        experienceMapper.replace(row);

        // 4. 同步标志和正文图片引用，再回查保存后的资料和版本。
        fileReferences.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        CvExperience saved = experienceMapper.selectById(id);
        return profile(saved);
    }

    /**
     * 批量删除经历，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:experience", permission = "cv:experience:delete")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按 ID 升序加锁，逐条复核删除权限和版本。
        List<CvExperience> rows = lockBatch(items, "delete");

        // 2. 全部校验通过后删除经历并清理文件引用。
        for (CvExperience row : rows) {
            long id = row.getExperienceId();
            experienceMapper.deleteById(id);
            fileReferences.clear("EXPERIENCE", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标和版本，再仅写状态，新版本按请求顺序返回。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 目标状态
     * @return 按请求顺序返回的最新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按 ID 升序加锁，逐条复核更新权限和版本。
        List<CvExperience> rows = lockBatch(items, "update");

        // 2. 只写入发生变化的状态，计算每条记录的当前版本。
        Map<Long, String> versions = new HashMap<>();
        for (CvExperience row : rows) {
            if (row.getStatus() != status) {
                experienceMapper.updateStatus(row.getExperienceId(), status);
                row.setStatus(status);
            }
            versions.put(row.getExperienceId(), profile(row).getRevision());
        }

        // 3. 按请求顺序返回版本。
        return BatchUtils.versions(items, versions);
    }

    /**
     * 查询全部经历的排序和版本，需要查询与更新权限。
     *
     * @return 完整顺序和排序版本
     */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        adminGuard.requireAll("cv:experience:query");
        adminGuard.requireAll("cv:experience:update");
        return manualOrderService.snapshot(ManualOrderScope.EXPERIENCE, null);
    }

    /**
     * 保存经历排序，拒绝覆盖已变更的顺序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者后复核更新权限。
        adminGuard.lockActorAndRequireAll("cv:experience:update");

        // 2. 排序服务锁住全部记录后再次检查权限和版本，再保存顺序。
        manualOrderService.save(ManualOrderScope.EXPERIENCE, null, orderedIds, revision,
                () -> adminGuard.requireAll("cv:experience:update"));
    }

    /**
     * 校验标志地址，不访问外部资源。
     *
     * @param request 经历写入参数
     */
    private void validate(ExperienceWriteDTO request) {
        if (!UrlPolicy.valid(request.getLogoUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_EXPERIENCE_MEDIA_URL);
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
     * 按 ID 升序锁定并检查整批记录，全部通过后才允许写入。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param operation 操作权限后缀
     * @return 按 ID 升序锁定并通过版本校验的记录
     */
    private List<CvExperience> lockBatch(List<BatchItemDTO> items, String operation) {
        List<CvExperience> rows = new ArrayList<>(items.size());
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            CvExperience row = lockExperience(id, operation);
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     *
     * @param id 经历 ID
     * @param operation 操作权限后缀
     * @return 已锁定的经历记录
     */
    private CvExperience lockExperience(long id, String operation) {
        return adminGuard.lockResource("cv:experience:" + operation, true,
                () -> experienceMapper.lockById(id), SiteMessages.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 经历记录
     * @return 已确认存在的经历记录
     */
    private CvExperience requireItem(CvExperience row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                    SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     *
     * @param row 经历记录
     * @return 经历详情及版本
     */
    private ResourceVersion<CvExperience> profile(CvExperience row) {
        String json = jsonMapper.writeValueAsString(Arrays.asList(
                row.getExperienceId(), row.getExperienceType(), row.getTitle(),
                row.getSubtitle(), row.getLogoUrl(), row.getContent(),
                row.getStartDate(), row.getEndDate(), row.getSortOrder(),
                row.getStatus()));
        String revision = RevisionUtils.formatDigest(json);
        return new ResourceVersion<>(row, revision);
    }
}
