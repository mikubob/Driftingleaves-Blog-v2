package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.DataScope;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.PermissionCodes;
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
import com.xuan.mapper.UserMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.UrlPolicy;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IExperienceService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.MarkdownUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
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
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 查询公开经历列表。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.EXPERIENCES, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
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
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CvExperience> listItems(ExperienceQueryDTO query) {
        requireAdmin("query");
        Page<CvExperience> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<CvExperience> rows = experienceMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询经历详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<CvExperience> detail(long id) {
        requireAdmin("query");
        CvExperience row = experienceMapper.selectById(id);
        row = requireItem(row);
        return profile(row);
    }

    /**
     * 新增经历并返回保存后的资料和版本。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "cv:experience", permission = "cv:experience:create")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> create(ExperienceCreateDTO request) {
        // 1. 校验标志地址。
        validate(request);

        // 2. 锁住操作者后复核新增权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");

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
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:experience", permission = "cv:experience:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> update(long id, ExperienceWriteDTO request, String revision) {
        // 1. 校验标志地址。
        validate(request);

        // 2. 依次锁住操作者和经历，复核权限后检查版本。
        CvExperience row = lock(id, "update");
        String currentRevision = profile(row).getRevision();
        RevisionUtils.check(currentRevision, revision);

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
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:experience", permission = "cv:experience:delete")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按 ID 升序加锁，逐条复核删除权限和版本。
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            CvExperience row = lock(id, "delete");
            String currentRevision = profile(row).getRevision();
            RevisionUtils.check(currentRevision, revision);
        }

        // 2. 全部校验通过后删除经历并清理文件引用。
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            this.experienceMapper.deleteById(id);
            fileReferences.clear("EXPERIENCE", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标和版本，再仅写状态，新版本按请求顺序返回。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按 ID 升序加锁，逐条复核更新权限和版本。
        List<CvExperience> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            CvExperience row = lock(id, "update");
            String currentRevision = profile(row).getRevision();
            RevisionUtils.check(currentRevision, item.getRevision());
            rows.add(row);
        }

        // 2. 只写入发生变化的状态，计算每条记录的当前版本。
        Map<Long, String> versions = new HashMap<>();
        for (CvExperience row : rows) {
            if (row.getStatus() != status) {
                this.experienceMapper.updateStatus(row.getExperienceId(), status);
                row.setStatus(status);
            }
            String currentRevision = profile(row).getRevision();
            versions.put(row.getExperienceId(), currentRevision);
        }

        // 3. 按请求顺序返回版本。
        return BatchUtils.versions(items, versions);
    }

    /** 查询全部经历的排序和版本，需要查询与更新权限。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.EXPERIENCE, null);
    }

    /** 保存经历排序，拒绝覆盖已变更的顺序。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者后复核更新权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");

        // 2. 排序服务锁住全部记录后再次检查权限和版本，再保存顺序。
        manualOrderService.save(ManualOrderScope.EXPERIENCE, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }

    /**
     * 校验标志地址，不访问外部资源。
     */
    private void validate(ExperienceWriteDTO request) {
        if (!UrlPolicy.valid(request.getLogoUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_EXPERIENCE_MEDIA_URL);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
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
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     */
    private CvExperience lock(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        CvExperience row = experienceMapper.lockById(id);
        requireAdmin(operation);
        return requireItem(row);
    }

    /**
     * 检查本次操作的 ALL 权限，此类资料全站共用，不支持只操作本人的范围。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "cv:experience:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN,
                    AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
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
     */
    private ResourceVersion<CvExperience> profile(CvExperience row) {
        String json = jsonMapper.writeValueAsString(Arrays.asList(
                row.getExperienceId(), row.getExperienceType(), row.getTitle(),
                row.getSubtitle(), row.getLogoUrl(), row.getContent(),
                row.getStartDate(), row.getEndDate(), row.getSortOrder(),
                row.getStatus()));
        String revision = "\"" + TokenUtils.digest(json) + "\"";
        return new ResourceVersion<>(row, revision);
    }
}
