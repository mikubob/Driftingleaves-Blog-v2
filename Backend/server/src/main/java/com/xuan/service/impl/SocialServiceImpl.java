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
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.entity.HomeSocialLink;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.SocialMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.UrlPolicy;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.ISocialService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.SocialPublicVO;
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
 * 社交链接业务实现，公开展示和后台管理读同一张表，成功日志写入失败时资料一起回滚。
 */
@Service
@RequiredArgsConstructor
public class SocialServiceImpl extends ServiceImpl<SocialMapper, HomeSocialLink> implements ISocialService {
    private final ManualOrderService manualOrderService;
    private final SocialMapper socialMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 查询公开社交链接列表。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.SOCIAL, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public List<SocialPublicVO> publicItems() {
        return socialMapper.publicItems().stream().map(row -> SocialPublicVO.builder()
                .socialId(row.getSocialId())
                .name(row.getName())
                .icon(row.getIcon())
                .url(row.getUrl())
                .sortOrder(row.getSortOrder())
                .build()).toList();
    }

    /**
     * 分页查询后台社交链接。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<HomeSocialLink> listItems(DisplayQueryDTO query) {
        requireAdmin("query");
        return PageResult.from(socialMapper.resourcePage(new Page<>(query.getPage(), query.getPageSize()), query, false));
    }

    /**
     * 根据id查询社交链接详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<HomeSocialLink> detail(long id) {
        requireAdmin("query");
        return profile(requireItem(socialMapper.selectById(id)));
    }

    /**
     * 新增社交链接。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "home:social", permission = "home:social:create")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public ResourceVersion<HomeSocialLink> create(SocialCreateDTO request) {
        validate(request);
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");
        HomeSocialLink row = new HomeSocialLink();
        assign(row, request);
        row.setStatus(request.getStatus());
        socialMapper.insert(row);
        fileReferences.images("SOCIAL", row.getSocialId(), row.getIcon());
        return profile(socialMapper.selectById(row.getSocialId()));
    }

    /**
     * 根据id更新社交链接。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "home:social", permission = "home:social:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public ResourceVersion<HomeSocialLink> update(long id, SocialWriteDTO request, String revision) {
        validate(request);
        HomeSocialLink row = lock(id, "update");
        RevisionUtils.check(profile(row).getRevision(), revision);
        assign(row, request);
        socialMapper.replace(row);
        fileReferences.images("SOCIAL", row.getSocialId(), row.getIcon());
        return profile(socialMapper.selectById(id));
    }

    /**
     * 地址只检查和保存，不下载媒体或删除外部对象。
     */
    private void validate(SocialWriteDTO request) {

        if (!UrlPolicy.validIcon(request.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_PROFILE_ICON);
        }
        if (!UrlPolicy.validSocial(request.getUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, SiteMessages.INVALID_SOCIAL_URL);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     */
    private void assign(HomeSocialLink row, SocialWriteDTO request) {
        row.setName(request.getName());
        row.setIcon(request.getIcon());
        row.setUrl(request.getUrl());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     */
    private HomeSocialLink lock(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        HomeSocialLink row = socialMapper.lockById(id);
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
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "home:social:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     */
    private HomeSocialLink requireItem(HomeSocialLink row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     */
    private ResourceVersion<HomeSocialLink> profile(HomeSocialLink row) {
        return new ResourceVersion<>(row, "\"" + TokenUtils.digest(jsonMapper.writeValueAsString(Arrays.asList(row.getSocialId(), row.getName(), row.getIcon(), row.getUrl(), row.getSortOrder(), row.getStatus()))) + "\"");
    }

    /**
     * 批量删除社交链接，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "home:social", permission = "home:social:delete")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            HomeSocialLink row = lock(id, "delete");
            RevisionUtils.check(profile(row).getRevision(), revision);
        }
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            this.socialMapper.deleteById(id);
            fileReferences.clear("SOCIAL", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标和版本，再仅写状态，新版本按请求顺序返回。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        List<HomeSocialLink> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            HomeSocialLink row = lock(IdUtils.parse(item.getId()), "update");
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            rows.add(row);
        }
        Map<Long, String> versions = new HashMap<>();
        for (HomeSocialLink row : rows) {
            if (row.getStatus() != status) {
                this.socialMapper.updateStatus(row.getSocialId(), status);
                row.setStatus(status);
            }
            versions.put(row.getSocialId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /** 查询完整排序。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.SOCIAL, null);
    }

    /** 保存排序，沿用现有写入权限、审计和缓存。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        manualOrderService.save(ManualOrderScope.SOCIAL, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }
}
