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
 * 友链服务实现类
 * 处理访客申请、后台审核和公开展示，保存友链时同步维护头像引用。
 */
@Service
@RequiredArgsConstructor
public class FriendLinkServiceImpl implements IFriendLinkService {

    /**
     * 友链申请每日限额统计使用的固定时区
     */
    private static final ZoneId APPLICATION_ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 单个账号每日允许提交友链申请的最大次数
     */
    private static final int DAILY_APPLICATION_LIMIT = 3;

    /**
     * 通用手动排序服务，用于查询和保存友链展示顺序
     */
    private final ManualOrderService manualOrderService;

    /**
     * 友链数据访问层，负责友链及申请记录的持久化操作
     */
    private final FriendLinkMapper friendLinkMapper;

    /**
     * 用户数据访问层，用于在后台创建或改绑友链时查询申请人账号
     */
    private final UserMapper userMapper;

    /**
     * 用户服务，用于校验并获取当前登录用户 ID
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取当前登录 Token 并校验会话活跃状态
     */
    private final SessionUtils sessionUtils;

    /**
     * 后台权限守卫，用于校验友链各项后台管理权限（SELF 权限也可管理全站友链）
     */
    private final AdminGuard adminGuard;

    /**
     * 系统时钟，用于计算当日申请次数及次日零点重试等待时长
     */
    private final Clock clock;

    /**
     * 文件引用工具类，用于登记、替换和清理友链头像对应的站内文件引用
     */
    private final FileUrlUtils fileUrls;

    /**
     * 分页查询公开展示中的友情链接并写入缓存
     * 排序相同时按友链 ID 升序排列，不返回后台审核状态和时间字段
     *
     * @param query 分页查询条件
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
     * 查询当前登录账号提交的友链申请记录
     * 无论申请处于待审、通过还是驳回状态均可查看
     *
     * @return 当前账号的友链申请记录，未提交申请时返回 null
     */
    @Override
    public BlogFriendLink ownApplication() {
        return friendLinkMapper.findApplication(userService.requireCurrent());
    }

    /**
     * 提交前台友链申请
     * 校验站点与头像地址、是否已有申请及当日申请次数上限，在同一事务内写入待审记录、头像引用和当日计数
     *
     * @param request 友链申请参数
     * @return 新提交的待审核友链记录
     */
    @Override
    @Transactional
    public BlogFriendLink submitApplication(LinkApplicationDTO request) {
        // 1. 校验站点地址和头像地址格式，核验当前登录申请人并检查是否已存在申请
        validateUrls(request);
        long userId = loadApplicant();
        if (friendLinkMapper.findApplication(userId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT, MessageConstant.DELETE_EXISTING_LINK_APPLICATION);
        }

        // 2. 按上海时区检查当日申请次数上限，超限时计算距次日零点的重试秒数并返回限流异常
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(APPLICATION_ZONE));
        LocalDate date = now.toLocalDate();
        Integer savedCount = friendLinkMapper.applicationCount(userId, date);
        int used = savedCount == null ? 0 : savedCount;
        if (used >= DAILY_APPLICATION_LIMIT) {
            long nextMidnight = date.plusDays(1).atStartOfDay(APPLICATION_ZONE).toEpochSecond();
            int retryAfter = Math.toIntExact(nextMidnight - now.toEpochSecond());
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS.value(), ErrorCodeConstant.RATE_LIMITED, MessageConstant.LINK_APPLICATION_LIMIT, retryAfter);
        }

        // 3. 保存待审核友链记录，登记头像文件引用并递增当日申请计数
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(0);
        row.setStatus(StatusConstant.FRIEND_LINK_PENDING);
        friendLinkMapper.insertLink(row, userId, "APPLICATION");
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());
        friendLinkMapper.saveApplicationCount(userId, date, used + 1);

        // 4. 回查数据库返回包含自动生成字段的申请记录
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 删除当前登录账号名下的友链申请并清除公开友链缓存
     * 删除时同步清理头像文件引用，保留当日已消耗的申请次数
     *
     * @param id 待删除的友链 ID
     */
    @Override
    @Transactional
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteOwnApplication(long id) {
        // 1. 校验当前登录会话与账号状态，按账号归属删除本人友链申请
        long userId = loadApplicant();
        int deleted = friendLinkMapper.deleteApplication(id, userId);
        if (deleted == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }

        // 2. 清理关联的头像文件引用，保留当日申请次数防刷
        fileUrls.clear("LINK", id);
    }

    /**
     * 分页查询后台友链列表
     * 支持按申请人 ID 与站点关键字等条件筛选
     *
     * @param query 分页及后台筛选条件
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
     * 根据 ID 查询后台友链详情
     *
     * @param id 友链 ID
     * @return 后台友链详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminLinkVO detail(long id) {
        adminGuard.requireScope("blog:link:query");
        return requireLink(friendLinkMapper.adminLinkDetail(id));
    }

    /**
     * 后台创建友情链接并清除公开友链缓存
     * 站点名称与地址允许重复，操作日志写入失败时随事务一并回滚
     *
     * @param request 友链创建参数
     * @return 创建后的友链实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:link", permission = "blog:link:create")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink create(LinkCreateDTO request) {
        // 1. 校验链接地址格式、创建权限以及可选绑定申请人的可用性
        validateUrls(request);
        Long applicantId = request.getApplicantId();
        SysUser applicant = applicant("create", applicantId);
        if (applicantId != null) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 2. 以后台录入来源组装并插入友链记录
        BlogFriendLink row = new BlogFriendLink();
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        row.setStatus(request.getStatus());
        friendLinkMapper.insertLink(row, applicantId, "ADMIN");

        // 3. 登记头像文件引用并回查保存后的完整友链记录
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());
        return friendLinkMapper.selectById(row.getLinkId());
    }

    /**
     * 后台更新友情链接资料与绑定申请人并清除公开友链缓存
     *
     * @param id 友链 ID
     * @param request 友链更新参数
     * @return 更新后的友链实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:link", permission = "blog:link:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public BlogFriendLink update(long id, LinkWriteDTO request) {
        // 1. 校验链接地址、更新权限并加载现有友链记录
        validateUrls(request);
        SysUser applicant = applicant("update", request.getApplicantId());
        LinkApplicationRow row = requireLink(friendLinkMapper.applicationById(id));

        // 2. 确定目标绑定申请人：未显式传参时沿用原绑定，改绑新账号时校验其可用性
        Long applicantId = request.hasApplicantId() ? request.getApplicantId() : row.getApplicantId();
        if (applicantId != null && !Objects.equals(applicantId, row.getApplicantId())) {
            requireAvailableApplicant(applicantId, applicant);
        }

        // 3. 更新站点资料与申请人绑定关系，同步替换头像文件引用
        setSiteFields(row, request);
        row.setSortOrder(request.getSortOrder());
        friendLinkMapper.updateLink(row, applicantId);
        fileUrls.images("LINK", row.getLinkId(), row.getAvatar());

        // 4. 回查更新后的完整友链记录返回
        return friendLinkMapper.selectById(id);
    }

    /**
     * 校验当前登录账号及其会话活跃状态并返回申请人 ID
     *
     * @return 当前登录申请人用户 ID
     */
    private long loadApplicant() {
        long userId = sessionUtils.currentUserId();
        userService.requireCurrent();
        sessionUtils.requireActive(sessionUtils.currentToken(), userId);
        return userId;
    }

    /**
     * 填充友链的名称、链接、头像和简介四个站点基础字段
     *
     * @param row 待填充的友链实体
     * @param request 友链写入参数
     */
    private void setSiteFields(BlogFriendLink row, LinkApplicationDTO request) {
        row.setLinkName(request.getLinkName());
        row.setUrl(request.getUrl());
        row.setAvatar(request.getAvatar());
        row.setDescription(request.getDescription());
    }

    /**
     * 按公开 URL 规则校验友链地址与头像地址
     * 仅做静态格式与协议校验并入库，禁止由服务端发起远端抓取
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
     * 校验后台友链操作权限，并在指定申请人时加载对应用户记录
     *
     * @param operation 操作权限后缀（如 create、update）
     * @param applicantId 待绑定的申请人 ID，可为 null
     * @return 申请人用户实体，未指定时返回 null
     */
    private SysUser applicant(String operation, Long applicantId) {
        adminGuard.requireScope("blog:link:" + operation);
        return applicantId == null ? null : userMapper.selectById(applicantId);
    }

    /**
     * 校验目标账号是否允许绑定友链
     * 要求账号存在且已启用，并与前台申请共用同一账号最多一条申请的限制
     *
     * @param applicantId 待绑定的申请人 ID
     * @param applicant 查询到的申请人用户实体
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
     * 校验批量操作权限并按升序加载全部目标友链
     * 全部目标均存在后才允许继续写入，任一缺失即抛出异常
     *
     * @param items 选中的友链 ID 字符串列表
     * @param operation 操作权限后缀
     * @return 已核对数量的友链记录列表
     */
    private List<BlogFriendLink> loadBatch(List<String> items, String operation) {
        adminGuard.requireScope("blog:link:" + operation);
        List<Long> ids = BatchUtils.ids(items);
        List<BlogFriendLink> rows = friendLinkMapper.selectByIds(ids);
        BatchUtils.requireCount(ids, rows.size(), MessageConstant.LINK_NOT_FOUND);
        return rows;
    }

    /**
     * 校验友链记录是否存在
     * 必须在权限校验之后调用，避免将无权限误报为资源不存在
     *
     * @param row 查询到的友链记录或视图
     * @return 非空的友链记录或视图
     */
    private <T> T requireLink(T row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.LINK_NOT_FOUND);
        }
        return row;
    }

    /**
     * 批量删除友情链接并清除公开友链缓存
     * 先校验全部目标记录，随后逐条删除友链并清理头像引用，任一失败整批回滚
     *
     * @param items 待删除的友链 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:link", permission = "blog:link:delete")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 校验删除权限并核对全部目标友链存在
        List<BlogFriendLink> rows = loadBatch(items, "delete");

        // 2. 逐条删除友链记录并同步清理头像文件引用
        for (BlogFriendLink row : rows) {
            long id = row.getLinkId();
            friendLinkMapper.deleteById(id);
            fileUrls.clear("LINK", id);
        }
    }

    /**
     * 批量修改友情链接状态并清除公开友链缓存
     * 先检查全部目标记录，再仅对状态发生变化的记录执行更新
     *
     * @param items 选中的友链 ID 列表
     * @param status 目标状态值
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:link", permission = "blog:link:update")
    @CacheEvict(cacheNames = CacheConstant.LINKS, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验修改权限并核对全部目标友链存在
        List<BlogFriendLink> rows = loadBatch(items, "update");

        // 2. 仅更新当前状态与目标状态不一致的友链记录
        for (BlogFriendLink row : rows) {
            if (row.getStatus() != status) {
                friendLinkMapper.updateStatus(row.getLinkId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 查询全部友链的当前手动排序快照
     * 要求同时具备友链查询和修改权限
     *
     * @return 完整友链排序项列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireScope("blog:link:query");
        adminGuard.requireScope("blog:link:update");
        return manualOrderService.snapshot(ManualOrderScope.LINK, null);
    }

    /**
     * 保存全部友链的手动排序结果并清除公开友链缓存
     *
     * @param orderedIds 按新顺序排列的完整友链 ID 列表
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
