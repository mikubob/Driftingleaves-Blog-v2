package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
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
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.ISocialService;
import com.xuan.service.ManualOrderService;
import com.xuan.store.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.UrlPolicy;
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
 * 社交链接服务实现类，提供公开展示和后台管理。
 * 写入社交链接时在同一事务内同步图标引用，成功后清除公开列表缓存。
 */
@Service
@RequiredArgsConstructor
public class SocialServiceImpl extends ServiceImpl<SocialMapper, HomeSocialLink> implements ISocialService {

    private final ManualOrderService manualOrderService;
    private final SocialMapper socialMapper;
    private final AdminGuard adminGuard;
    private final JsonMapper jsonMapper;
    private final FileReferences fileReferences;

    /**
     * 查询公开社交链接列表。
     *
     * @return 公开社交链接分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.SOCIAL, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public List<SocialPublicVO> publicItems() {
        List<HomeSocialLink> links = socialMapper.publicItems();
        return links.stream().map(row -> SocialPublicVO.builder()
                .socialId(row.getSocialId())
                .name(row.getName())
                .icon(row.getIcon())
                .url(row.getUrl())
                .sortOrder(row.getSortOrder())
                .build()).toList();
    }

    /**
     * 分页查询后台社交链接。
     *
     * @param query 分页及筛选条件
     * @return 后台社交链接分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<HomeSocialLink> listItems(DisplayQueryDTO query) {
        adminGuard.requireAll("home:social:query");
        Page<HomeSocialLink> page = new Page<>(query.getPage(), query.getPageSize());
        IPage<HomeSocialLink> rows = socialMapper.resourcePage(page, query, false);
        return PageResult.from(rows);
    }

    /**
     * 根据 ID 查询社交链接详情及版本。
     *
     * @param id 社交链接 ID
     * @return 社交链接详情及当前版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<HomeSocialLink> detail(long id) {
        adminGuard.requireAll("home:social:query");
        HomeSocialLink row = requireItem(socialMapper.selectById(id));
        return profile(row);
    }

    /**
     * 新增社交链接并返回保存后的资料和版本。
     *
     * @param request 社交链接写入参数
     * @return 创建后的社交链接及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "home:social", permission = "home:social:create")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public ResourceVersion<HomeSocialLink> create(SocialCreateDTO request) {
        // 1. 校验图标和跳转地址。
        validate(request);

        // 2. 锁住操作者后复核新增权限。
        adminGuard.lockActorAndRequireAll("home:social:create");

        // 3. 保存社交链接和初始状态。
        HomeSocialLink row = new HomeSocialLink();
        assign(row, request);
        row.setStatus(request.getStatus());
        socialMapper.insert(row);

        // 4. 同步图标引用，再回查保存后的资料和版本。
        fileReferences.images("SOCIAL", row.getSocialId(), row.getIcon());
        HomeSocialLink saved = socialMapper.selectById(row.getSocialId());
        return profile(saved);
    }

    /**
     * 更新社交链接，版本不一致时拒绝覆盖。
     *
     * @param id 社交链接 ID
     * @param request 社交链接写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的社交链接及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "home:social", permission = "home:social:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public ResourceVersion<HomeSocialLink> update(long id, SocialWriteDTO request, String revision) {
        // 1. 校验图标和跳转地址。
        validate(request);

        // 2. 依次锁住操作者和社交链接，复核权限后检查版本。
        HomeSocialLink row = lockSocial(id, "update");
        RevisionUtils.check(profile(row).getRevision(), revision);

        // 3. 替换允许编辑的字段，保留当前状态。
        assign(row, request);
        socialMapper.replace(row);

        // 4. 同步图标引用，再回查保存后的资料和版本。
        fileReferences.images("SOCIAL", row.getSocialId(), row.getIcon());
        HomeSocialLink saved = socialMapper.selectById(id);
        return profile(saved);
    }

    /**
     * 批量删除社交链接，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "home:social", permission = "home:social:delete")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按 ID 升序加锁，逐条复核删除权限和版本。
        List<HomeSocialLink> rows = lockBatch(items, "delete");

        // 2. 全部校验通过后删除社交链接并清理文件引用。
        for (HomeSocialLink row : rows) {
            long id = row.getSocialId();
            socialMapper.deleteById(id);
            fileReferences.clear("SOCIAL", id);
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
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 按 ID 升序加锁，逐条复核更新权限和版本。
        List<HomeSocialLink> rows = lockBatch(items, "update");

        // 2. 只写入发生变化的状态，计算每条记录的当前版本。
        Map<Long, String> versions = new HashMap<>();
        for (HomeSocialLink row : rows) {
            if (row.getStatus() != status) {
                socialMapper.updateStatus(row.getSocialId(), status);
                row.setStatus(status);
            }
            versions.put(row.getSocialId(), profile(row).getRevision());
        }

        // 3. 按请求顺序返回版本。
        return BatchUtils.versions(items, versions);
    }

    /**
     * 查询全部社交链接的排序和版本，需要查询与更新权限。
     *
     * @return 完整顺序和排序版本
     */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        adminGuard.requireAll("home:social:query");
        adminGuard.requireAll("home:social:update");
        return manualOrderService.snapshot(ManualOrderScope.SOCIAL, null);
    }

    /**
     * 保存社交链接排序，拒绝覆盖已变更的顺序。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "home:social", permission = "home:social:update")
    @CacheEvict(cacheNames = CacheNames.SOCIAL, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者后复核更新权限。
        adminGuard.lockActorAndRequireAll("home:social:update");

        // 2. 排序服务锁住全部记录后再次检查权限和版本，再保存顺序。
        manualOrderService.save(ManualOrderScope.SOCIAL, null, orderedIds, revision,
                () -> adminGuard.requireAll("home:social:update"));
    }

    /**
     * 校验图标和跳转地址，不访问外部资源。
     *
     * @param request 社交链接写入参数
     */
    private void validate(SocialWriteDTO request) {

        if (!UrlPolicy.validIcon(request.getIcon())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_PROFILE_ICON);
        }
        if (!UrlPolicy.validSocial(request.getUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    SiteMessages.INVALID_SOCIAL_URL);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     *
     * @param row 社交链接记录
     * @param request 社交链接写入参数
     */
    private void assign(HomeSocialLink row, SocialWriteDTO request) {
        row.setName(request.getName());
        row.setIcon(request.getIcon());
        row.setUrl(request.getUrl());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 按 ID 升序锁定并检查整批记录，全部通过后才允许写入。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param operation 操作权限后缀
     * @return 按 ID 升序锁定并通过版本校验的记录
     */
    private List<HomeSocialLink> lockBatch(List<BatchItemDTO> items, String operation) {
        List<HomeSocialLink> rows = new ArrayList<>(items.size());
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            HomeSocialLink row = lockSocial(id, operation);
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     *
     * @param id 社交链接 ID
     * @param operation 操作权限后缀
     * @return 已锁定的社交链接记录
     */
    private HomeSocialLink lockSocial(long id, String operation) {
        return adminGuard.lockResource("home:social:" + operation, true,
                () -> socialMapper.lockById(id), SiteMessages.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 社交链接记录
     * @return 已确认存在的社交链接记录
     */
    private HomeSocialLink requireItem(HomeSocialLink row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                    SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     *
     * @param row 社交链接记录
     * @return 社交链接详情及版本
     */
    private ResourceVersion<HomeSocialLink> profile(HomeSocialLink row) {
        String json = jsonMapper.writeValueAsString(Arrays.asList(
                row.getSocialId(), row.getName(), row.getIcon(),
                row.getUrl(), row.getSortOrder(), row.getStatus()));
        String revision = RevisionUtils.formatDigest(json);
        return new ResourceVersion<>(row, revision);
    }
}
