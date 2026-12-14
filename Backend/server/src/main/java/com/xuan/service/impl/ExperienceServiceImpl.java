package com.xuan.service.impl;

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
 * 经历业务实现，公开展示和后台管理读同一张表，成功日志写入失败时资料一起回滚。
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
        return PageResult.from(experienceMapper.resourcePage(new Page<>(query.getPage(), query.getPageSize()), query, true)
                .convert(row -> ExperiencePublicVO.builder()
                        .experienceId(row.getExperienceId())
                        .experienceType(row.getExperienceType())
                        .title(row.getTitle())
                        .subtitle(row.getSubtitle())
                        .logoUrl(row.getLogoUrl())
                        .startDate(row.getStartDate())
                        .endDate(row.getEndDate())
                        .sortOrder(row.getSortOrder())
                        .htmlContent(MarkdownUtils.toHtml(row.getContent()))
                        .build()));
    }

    /**
     * 分页查询后台经历。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<CvExperience> listItems(ExperienceQueryDTO query) {
        requireAdmin("query");
        return PageResult.from(experienceMapper.resourcePage(new Page<>(query.getPage(), query.getPageSize()), query, false));
    }

    /**
     * 根据id查询经历详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<CvExperience> detail(long id) {
        requireAdmin("query");
        return profile(requireItem(experienceMapper.selectById(id)));
    }

    /**
     * 新增经历。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "cv:experience", permission = "cv:experience:create")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> create(ExperienceCreateDTO request) {
        validate(request);
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");
        CvExperience row = new CvExperience();
        assign(row, request);
        row.setStatus(request.getStatus());
        experienceMapper.insert(row);
        fileReferences.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return profile(experienceMapper.selectById(row.getExperienceId()));
    }

    /**
     * 根据id更新经历。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "cv:experience", permission = "cv:experience:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public ResourceVersion<CvExperience> update(long id, ExperienceWriteDTO request, String revision) {
        validate(request);
        CvExperience row = lock(id, "update");
        RevisionUtils.check(profile(row).getRevision(), revision);
        assign(row, request);
        experienceMapper.replace(row);
        fileReferences.images("EXPERIENCE", row.getExperienceId(), row.getLogoUrl(), row.getContent());
        return profile(experienceMapper.selectById(id));
    }

    /**
     * 地址只检查和保存，不下载媒体或删除外部对象。
     */
    private void validate(ExperienceWriteDTO request) {
        if (!UrlPolicy.valid(request.getLogoUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_EXPERIENCE_MEDIA_URL);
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
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     */
    private CvExperience requireItem(CvExperience row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     */
    private ResourceVersion<CvExperience> profile(CvExperience row) {
        return new ResourceVersion<>(row, "\"" + TokenUtils.digest(jsonMapper.writeValueAsString(
                Arrays.asList(row.getExperienceId(), row.getExperienceType(), row.getTitle(), row.getSubtitle(),
                        row.getLogoUrl(), row.getContent(), row.getStartDate(), row.getEndDate(), row.getSortOrder(),
                        row.getStatus()))) + "\"");
    }

    /**
     * 批量删除经历，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "cv:experience", permission = "cv:experience:delete")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            CvExperience row = lock(id, "delete");
            RevisionUtils.check(profile(row).getRevision(), revision);
        }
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
        List<CvExperience> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            CvExperience row = lock(IdUtils.parse(item.getId()), "update");
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            rows.add(row);
        }
        Map<Long, String> versions = new HashMap<>();
        for (CvExperience row : rows) {
            if (row.getStatus() != status) {
                this.experienceMapper.updateStatus(row.getExperienceId(), status);
                row.setStatus(status);
            }
            versions.put(row.getExperienceId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /** 查询完整排序。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.EXPERIENCE, null);
    }

    /** 保存排序，沿用现有写入权限、审计和缓存。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "cv:experience", permission = "cv:experience:update")
    @CacheEvict(cacheNames = CacheNames.EXPERIENCES, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        manualOrderService.save(ManualOrderScope.EXPERIENCE, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }
}
