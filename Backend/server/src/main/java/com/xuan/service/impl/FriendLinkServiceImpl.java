package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.LinkApplicationDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.entity.SysUser;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.FriendLinkMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.UserMapper;
import com.xuan.model.LinkApplicationRow;
import com.xuan.model.ManualOrderRow;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.IFriendLinkService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.support.FileReferences;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.LinkPublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 友链服务实现类，管理申请、审核和展示顺序。
 * 后台 SELF 权限也可管理全站友链。修改时按 ID 升序锁操作者和所选申请人，再锁友链。友链资料和头像引用在同一事务内更新。
 */
@Service
@RequiredArgsConstructor
public class FriendLinkServiceImpl extends ServiceImpl<FriendLinkMapper, BlogFriendLink> implements IFriendLinkService {

    private static final ZoneId APPLICATION_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int DAILY_APPLICATION_LIMIT = 3;

    private final ManualOrderService manualOrderService;
    private final FriendLinkMapper friendLinkMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AdminGuard adminGuard;
    private final Clock clock;
    private final FileReferences fileReferences;

    /**
     * 获取展示中的友链，排序相同时按 ID 排，不返回后台状态和时间。
     *
     * @param query 分页及筛选条件
     * @return 公开友链分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.LINKS,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<LinkPublicVO> publicLinks(PageQueryDTO query) {
        Page<BlogFriendLink> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogFriendLink> result = friendLinkMapper.publicLinkPage(pagination);
        IPage<LinkPublicVO> records = result.convert(row -> LinkPublicVO.builder()
                .linkId(row.getLinkId())
                .linkName(row.getLinkName())
                .url(row.getUrl())
                .avatar(row.getAvatar())
                .description(row.getDescription())
                .sortOrder(row.getSortOrder())
                .build());
        return PageResult.from(records);
    }

    /**
     * 从当前账号查询申请，各审核状态均可查看。
     *
     * @return 当前申请，没有申请时返回 null
     */
    @Override
    public BlogFriendLink ownApplication() {
        return friendLinkMapper.findApplication(userService.requireCurrent());
    }

    /**
     * 提交友链申请，锁住账号后检查已有申请和当日次数，申请、头像引用和次数一起提交。
     *
     * @param request 友链写入参数
     * @return 待审核的申请记录
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BlogFriendLink submitApplication(LinkApplicationDTO request) {
        // 1. 校验申请站点地址，锁定当前账号并确认无未清理的已有申请。
        validateUrls(request);
        long userId = lockApplicant();
        if (friendLinkMapper.findApplication(userId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.DELETE_EXISTING_LINK_APPLICATION);
        }

        // 2. 检查当日申请次数上限，超限时计算距次日零点的重试秒数。
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(APPLICATION_ZONE));
        LocalDate date = now.toLocalDate();
        Integer savedCount = friendLinkMapper.applicationCount(userId, date);
        int used = savedCount == null ? 0 : savedCount;
        if (used >= DAILY_APPLICATION_LIMIT) {
            long nextMidnight = date.plusDays(1).atStartOfDay(APPLICATION_ZONE).toEpochSecond();
            int retryAfter = Math.toIntExact(nextMidnight - now.toEpochSecond());
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS.value(), ErrorCodeConstant.RATE_LIMITED, MessageConstant.LINK_APPLICATION_LIMIT, retryAfter);
        }

        // 3. 保存待审核友链，登记头像引用并递增当日申请次数。
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(0);
        row.setStatus(StatusConstant.FRIEND_LINK_PENDING);
        friendLinkMapper.insertLink(row, userId, "APPLICATION");
        fileReferences.images("LINK", row.getLinkId(), row.getAvatar());
        friendLinkMapper.saveApplicationCount(userId, date, used + 1);
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 按账号串行删除本人申请，成功后清除公开列表缓存。
     *
     * @param id 友链 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteOwnApplication(long id) {
        // 1. 锁住当前账号，只删除本人申请，等锁后再次确认会话。
        long userId = lockApplicant();
        int deleted = friendLinkMapper.deleteApplication(id, userId);
        sessionManager.requireActive(sessionManager.currentToken(), userId);
        if (deleted == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }

        // 2. 删除成功后清理头像引用，保留当日申请次数。
        fileReferences.clear("LINK", id);
    }

    /**
     * 分页查询后台友链，按申请人和站点资料筛选。
     *
     * @param query 分页及筛选条件
     * @return 后台友链分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<AdminLinkVO> listLinks(LinkQueryDTO query) {
        adminGuard.requireScope("blog:link:query");
        Long applicantId = IdUtils.parse(query.getApplicantId());
        Page<AdminLinkVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<AdminLinkVO> result = friendLinkMapper.adminLinkPage(pagination, query, applicantId);
        return PageResult.from(result);
    }

    /**
     * 查询详情，在同一个只读事务中读取。
     *
     * @param id 友链 ID
     * @return 友链详情
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminLinkVO detail(long id) {
        adminGuard.requireScope("blog:link:query");
        return requireLink(friendLinkMapper.adminLinkDetail(id));
    }

    /**
     * 锁住操作者并重新检查权限后创建友链，名称和 URL 允许重复，写日志失败就回滚。
     *
     * @param request 友链写入参数
     * @return 创建后的友链
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:link", permission = "blog:link:create")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink create(LinkCreateDTO request) {
        // 1. 校验地址，按 ID 升序锁账号并检查申请人能否绑定。
        validateUrls(request);
        Long applicantId = request.getApplicantId();
        SysUser applicant = lockWriteAccounts("create", applicantId);
        if (applicantId != null) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 2. 以后台录入来源保存友链和申请人。
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        row.setStatus(request.getStatus());
        friendLinkMapper.insertLink(row, applicantId, "ADMIN");

        // 3. 登记头像引用并回查友链。
        fileReferences.images("LINK", row.getLinkId(), row.getAvatar());
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 更新友链资料和绑定账号，等到友链锁后复核权限。
     *
     * @param id 友链 ID
     * @param request 友链写入参数
     * @return 更新后的友链
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:link", permission = "blog:link:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink update(long id, LinkWriteDTO request) {
        // 1. 校验地址，先锁账号再锁友链，复核权限。
        validateUrls(request);
        SysUser applicant = lockWriteAccounts("update", request.getApplicantId());
        LinkApplicationRow row = lockLink(id, "update");

        // 2. 未传申请人时保留原绑定，改绑时检查新账号是否可用。
        Long applicantId = request.hasApplicantId() ? request.getApplicantId() : row.getApplicantId();
        if (applicantId != null && !Objects.equals(applicantId, row.getApplicantId())) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 3. 更新站点资料和绑定关系，同步替换头像引用。
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        friendLinkMapper.updateLink(row, applicantId);
        fileReferences.images("LINK", row.getLinkId(), row.getAvatar());

        // 4. 回查保存后的资料、申请人。
        return friendLinkMapper.selectById(id);
    }

    /**
     * 锁住当前账号，等锁后重新检查原会话和账号状态。
     *
     * @return 当前申请人 ID
     */
    private long lockApplicant() {
        long userId = sessionManager.currentUserId();
        userMapper.lockById(userId);
        userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), userId);
        return userId;
    }

    /**
     * 填写友链的四个站点资料字段。
     *
     * @param row 友链记录
     * @param request 友链写入参数
     */
    private void setSiteFields(BlogFriendLink row, LinkApplicationDTO request) {
        row.setLinkName(request.getLinkName());
        row.setUrl(request.getUrl());
        row.setAvatar(request.getAvatar());
        row.setDescription(request.getDescription());
    }

    /**
     * 两个地址共用现有公开 URL 规则，只校验和保存，不能触发服务器抓取。
     *
     * @param request 友链写入参数
     */
    private void validateUrls(LinkApplicationDTO request) {
        if (!UrlUtils.valid(request.getUrl())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_LINK_URL);
        }
        if (!UrlUtils.valid(request.getAvatar())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_LINK_AVATAR_URL);
        }
    }

    /**
     * 按 ID 升序锁操作者和所选账号，避免与用户管理的加锁顺序相反。
     *
     * @param operation 操作权限后缀
     * @param applicantId 申请人账号 ID，未绑定时为空
     * @return 所选申请人记录，未指定或不存在时返回 null
     */
    private SysUser lockWriteAccounts(String operation, Long applicantId) {
        // 1. 合并操作人和申请人编号
        Set<Long> ids = new TreeSet<>();
        ids.add(sessionManager.currentUserId());
        if (applicantId != null) {
            ids.add(applicantId);
        }
        // 2. 按固定顺序锁定账号
        SysUser applicant = null;
        for (Long id : ids) {
            SysUser user = userMapper.lockById(id);
            if (id.equals(applicantId)) {
                applicant = user;
            }
        }
        // 3. 锁定后复核操作范围
        adminGuard.requireScope("blog:link:" + operation);
        return applicant;
    }

    /**
     * 持有账号锁时检查能否绑定，与博客提交共用一条申请的限制。
     *
     * @param applicantId 待绑定的账号 ID
     * @param applicant 锁定的申请账号
     */
    private void requireAvailableApplicant(long applicantId, SysUser applicant) {
        if (applicant == null || applicant.getStatus() != StatusConstant.ENABLED) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.LINK_APPLICANT_UNAVAILABLE);
        }
        if (friendLinkMapper.findApplication(applicantId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.LINK_APPLICATION_EXISTS);
        }
    }

    /**
     * 按 ID 升序锁定并检查整批记录，全部通过后才允许写入。
     *
     * @param items 选中的记录 ID
     * @param operation 操作权限后缀
     * @return 按 ID 升序锁定的记录
     */
    private List<LinkApplicationRow> lockBatch(List<String> items, String operation) {
        lockWriteAccounts(operation, null);
        List<LinkApplicationRow> rows = new ArrayList<>(items.size());
        for (long item : BatchUtils.ids(items)) {
            long id = item;
            LinkApplicationRow row = lockLink(id, operation);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 等到友链锁后再查权限，不能沿用旧授权。
     *
     * @param id 友链 ID
     * @param operation 操作权限后缀
     * @return 已锁定的友链记录
     */
    private LinkApplicationRow lockLink(long id, String operation) {
        LinkApplicationRow row = friendLinkMapper.lockById(id);
        adminGuard.requireScope("blog:link:" + operation);
        return requireLink(row);
    }

    /**
     * 已经检查权限后再报友链不存在，不把缺权限误报为找不到。
     *
     * @param row 友链记录
     * @return 已确认存在的友链记录
     */
    private <T extends BlogFriendLink> T requireLink(T row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除友情链接，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:link", permission = "blog:link:delete")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 锁住操作者，再按 ID 升序锁友链并复核权限。
        List<LinkApplicationRow> rows = lockBatch(items, "delete");

        // 2. 删除友链并清理头像引用。
        for (LinkApplicationRow row : rows) {
            long id = row.getLinkId();
            friendLinkMapper.deleteById(id);
            fileReferences.clear("LINK", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标，再仅写状态。
     *
     * @param items 选中的记录 ID
     * @param status 目标状态
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:link", permission = "blog:link:update")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 锁住操作者，再按 ID 升序锁友链，复核权限。
        List<LinkApplicationRow> rows = lockBatch(items, "update");

        // 2. 整批校验通过后只更新状态。
        for (LinkApplicationRow row : rows) {
            if (row.getStatus() != status) {
                friendLinkMapper.updateStatus(row.getLinkId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部友链的顺序，需同时具备查询和修改权限。
     *
     * @return 完整顺序
     */
    @Override
    public List<ManualOrderRow> manualOrder() {
        adminGuard.requireScope("blog:link:query");
        adminGuard.requireScope("blog:link:update");
        return manualOrderService.snapshot(ManualOrderScope.LINK, null);
    }

    /**
     * 保存友链顺序，锁定排序记录后复核修改权限。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:link", permission = "blog:link:update")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        // 1. 锁住操作者，确认仍有修改权限。
        adminGuard.lockActorAndRequireScope("blog:link:update");

        // 2. 锁定排序记录后通过回调复核权限，再更新顺序。
        manualOrderService.save(ManualOrderScope.LINK, null, orderedIds,
                () -> adminGuard.requireScope("blog:link:update"));
    }
}
