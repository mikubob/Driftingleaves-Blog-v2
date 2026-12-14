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
import com.xuan.constant.TrafficMessages;
import com.xuan.dto.PageViewQueryDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.PageViewMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IPageViewService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.QueryTimeUtils;
import com.xuan.utils.SitePathUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 浏览记录服务实现类，负责查询和清理浏览明细。
 * 批量删除后清除公开统计缓存，文章累计阅读量保持不变。
 */
@Service
@RequiredArgsConstructor
public class PageViewServiceImpl extends ServiceImpl<PageViewMapper, BlogPageView> implements IPageViewService {

    private final PageViewMapper pageViewMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;

    /** 在删除访客的事务内清空访客 ID，保留浏览记录。 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearVisitor(long visitorId) {
        pageViewMapper.clearVisitor(visitorId);
    }

    /** 在永久删除文章的事务内清空文章 ID，保留浏览记录。 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearArticle(long articleId) {
        pageViewMapper.clearArticle(articleId);
    }

    /**
     * 分页查询后台浏览记录。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogPageView> listViews(PageViewQueryDTO query) {
        // 1. 检查查询权限、时间范围和页面路径。
        requireAdmin("query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        if (query.getPagePath() != null && !query.getPagePath().equals(SitePathUtils.path(query.getPagePath()))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    TrafficMessages.INVALID_PAGE_VIEW_PATH);
        }

        // 2. 解析筛选条件，分页查询浏览记录。
        Page<BlogPageView> page = new Page<>(query.getPage(), query.getPageSize());
        Long visitorId = IdUtils.parse(query.getVisitorId());
        Long userId = IdUtils.parse(query.getUserId());
        Long articleId = IdUtils.parse(query.getArticleId());
        IPage<BlogPageView> result = pageViewMapper.viewPage(page, query,
                visitorId, userId, articleId, begin, end);
        return PageResult.from(result);
    }

    /**
     * 批量删除浏览记录，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:view", permission = "blog:view:delete")
    @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> ids) {
        // 1. 按 ID 升序处理，每次锁住操作者和目标记录后都要复核删除权限。
        List<Long> sorted = BatchUtils.ids(ids);
        for (long id : sorted) {
            userMapper.lockById(sessionManager.currentUserId());
            requireAdmin("delete");
            BlogPageView row = pageViewMapper.lockById(id);
            requireAdmin("delete");
            if (row == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                        TrafficMessages.PAGE_VIEW_NOT_FOUND);
            }
        }

        // 2. 确认所有目标都存在后再批量删除浏览记录。
        for (long id : sorted) {
            pageViewMapper.deleteById(id);
        }
    }

    /**
     * 检查本次操作的全站权限，查询权限不能代替删除权限。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "blog:view:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN,
                    AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }
}
