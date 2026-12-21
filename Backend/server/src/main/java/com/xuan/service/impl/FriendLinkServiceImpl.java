package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.LinkApplicationDTO;
import com.xuan.dto.LinkApplicationRow;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkQueryDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogFriendLink;
import com.xuan.entity.SysUser;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.mapper.FriendLinkMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IFriendLinkService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.UrlUtils;
import com.xuan.vo.AdminLinkVO;
import com.xuan.vo.LinkPublicVO;
import com.xuan.vo.ManualOrderVO;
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
import java.util.List;
import java.util.Objects;

/**
 * 友链服务实现类，管理申请、审核和展示顺序。
 * 后台 SELF 权限也可管理全站友链。友链资料和头像引用在同一事务内更新。
 */
@Service
@RequiredArgsConstructor
public class FriendLinkServiceImpl implements IFriendLinkService {

    private static final ZoneId APPLICATION_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int DAILY_APPLICATION_LIMIT = 3;

    private final ManualOrderService manualOrderService;
    private final FriendLinkMapper friendLinkMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final AdminGuard adminGuard;
    private final Clock clock;
    private final FileUrlUtils fileUrls;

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
     * 提交友链申请，检查已有申请和当日次数，申请、头像引用和次数一起提交。
     *
     * @param request 友链写入参数
     * @return 待审核的申请记录
     */
    @Override
    @Transactional
    public BlogFriendLink submitApplication(LinkApplicationDTO request) {
        validateUrls(request);
        long userId = loadApplicant();
        if (friendLinkMapper.findApplication(userId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.DELETE_EXISTING_LINK_APPLICATION);
        }

        // 检查当日申请次数上限，超限时计算距次日零点的重试秒数。
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(APPLICATION_ZONE));
        LocalDate date = now.toLocalDate();
        Integer savedCount = friendLinkMapper.applicationCount(userId, date);
        int used = savedCount == null ? 0 : savedCount;
        if (used >= DAILY_APPLICATION_LIMIT) {
            long nextMidnight = date.plusDays(1).atStartOfDay(APPLICATION_ZONE).toEpochSecond();
            int retryAfter = Math.toIntExact(nextMidnight - now.toEpochSecond());
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS.value(), ErrorCodeConstant.RATE_LIMITED, MessageConstant.LINK_APPLICATION_LIMIT, retryAfter);
        }

        // 保存待审核友链，登记头像引用并递增当日申请次数。
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(0);
        row.setStatus(StatusConstant.FRIEND_LINK_PENDING);
        friendLinkMapper.insertLink(row, userId, "APPLICATION");
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());
        friendLinkMapper.saveApplicationCount(userId, date, used + 1);
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 按账号串行删除本人申请，成功后清除公开列表缓存。
     *
     * @param id 友链 ID
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteOwnApplication(long id) {
        long userId = loadApplicant();
        int deleted = friendLinkMapper.deleteApplication(id, userId);
        if (deleted == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }

        // 删除成功后清理头像引用，保留当日申请次数。
        fileUrls.clear("LINK", id);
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
     * 检查权限后创建友链，名称和 URL 允许重复，写日志失败就回滚。
     *
     * @param request 友链写入参数
     * @return 创建后的友链
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:link", permission = "blog:link:create")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink create(LinkCreateDTO request) {
        validateUrls(request);
        Long applicantId = request.getApplicantId();
        SysUser applicant = applicant("create", applicantId);
        if (applicantId != null) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 以后台录入来源保存友链和申请人。
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        row.setStatus(request.getStatus());
        friendLinkMapper.insertLink(row, applicantId, "ADMIN");

        // 登记头像引用并回查友链。
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 更新友链资料和绑定账号。
     *
     * @param id 友链 ID
     * @param request 友链写入参数
     * @return 更新后的友链
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:link", permission = "blog:link:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink update(long id, LinkWriteDTO request) {
        validateUrls(request);
        SysUser applicant = applicant("update", request.getApplicantId());
        LinkApplicationRow row = requireLink(friendLinkMapper.applicationById(id));

        // 未传申请人时保留原绑定，改绑时检查新账号是否可用。
        Long applicantId = request.hasApplicantId() ? request.getApplicantId() : row.getApplicantId();
        if (applicantId != null && !Objects.equals(applicantId, row.getApplicantId())) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 更新站点资料和绑定关系，同步替换头像引用。
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        friendLinkMapper.updateLink(row, applicantId);
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());

        // 回查保存后的资料、申请人。
        return friendLinkMapper.selectById(id);
    }

    /**
     * 检查当前会话和账号状态。
     *
     * @return 当前申请人 ID
     */
    private long loadApplicant() {
        long userId = sessionUtils.currentUserId();
        userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), userId);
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

    /** 检查管理权限，并按需读取申请人。 */
    private SysUser applicant(String operation, Long applicantId) {
        adminGuard.requireScope("blog:link:" + operation);
        return applicantId == null ? null : userMapper.selectById(applicantId);
    }

    /**
     * 检查能否绑定，与博客提交共用一条申请的限制。
     *
     * @param applicantId 待绑定的账号 ID
     * @param applicant 申请账号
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
     * 按 ID 升序检查整批记录，全部通过后才允许写入。
     *
     * @param items 选中的记录 ID
     * @param operation 操作权限后缀
     * @return 已核对数量的友链记录
     */
    private List<BlogFriendLink> loadBatch(List<String> items, String operation) {
        adminGuard.requireScope("blog:link:" + operation);
        List<Long> ids = BatchUtils.ids(items);
        List<BlogFriendLink> rows = friendLinkMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.LINK_NOT_FOUND);
        return rows;
    }

    /**
     * 已经检查权限后再报友链不存在，不把缺权限误报为找不到。
     *
     * @param row 友链记录
     * @return 已确认存在的友链记录
     */
    private <T> T requireLink(T row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除友情链接，先检查全部目标，任一失败则整批回滚。
     *
     * @param items 选中的记录 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:link", permission = "blog:link:delete")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteBatch(List<String> items) {
        List<BlogFriendLink> rows = loadBatch(items, "delete");

        // 删除友链并清理头像引用。
        for (BlogFriendLink row : rows) {
            long id = row.getLinkId();
            friendLinkMapper.deleteById(id);
            fileUrls.clear("LINK", id);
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
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:link", permission = "blog:link:update")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        List<BlogFriendLink> rows = loadBatch(items, "update");

        // 整批校验通过后只更新状态。
        for (BlogFriendLink row : rows) {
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
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireScope("blog:link:query");
        adminGuard.requireScope("blog:link:update");
        return manualOrderService.snapshot(ManualOrderScope.LINK, null);
    }

    /**
     * 保存友链顺序，校验修改权限和排序范围。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:link", permission = "blog:link:update")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireScope("blog:link:update");

        manualOrderService.save(ManualOrderScope.LINK, null, orderedIds);
    }
}
