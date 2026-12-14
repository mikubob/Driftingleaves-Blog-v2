package com.xuan.service.impl;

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
 * 明细与文章累计阅读独立，清理不会修改文章。
 */
@Service
@RequiredArgsConstructor
public class PageViewServiceImpl extends ServiceImpl<PageViewMapper, BlogPageView> implements IPageViewService {

    private final PageViewMapper pageViewMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;

    /** 删除访客时保留浏览记录并清空访客id。 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearVisitor(long visitorId) {
        pageViewMapper.clearVisitor(visitorId);
    }

    /** 永久删除文章时保留浏览记录并清空文章id。 */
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
        requireAdmin("query");
        LocalDateTime begin = QueryTimeUtils.parse(query.getBegin());
        LocalDateTime end = QueryTimeUtils.parse(query.getEnd());
        QueryTimeUtils.requireRange(begin, end);
        if (query.getPagePath() != null && !query.getPagePath().equals(SitePathUtils.path(query.getPagePath()))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, TrafficMessages.INVALID_PAGE_VIEW_PATH);
        }
        return PageResult.from(
                pageViewMapper.viewPage(new Page<>(query.getPage(), query.getPageSize()), query, IdUtils.parse(query.getVisitorId()),
                        IdUtils.parse(query.getUserId()), IdUtils.parse(query.getArticleId()), begin, end));
    }

    /**
     * 查询与清理分别使用自己的ALL，不能借另一项权限扩大范围。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "blog:view:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 批量删除浏览记录，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:view", permission = "blog:view:delete")
    @CacheEvict(cacheNames = CacheNames.STATISTICS, allEntries = true)
    public void deleteBatch(List<String> ids) {
        List<Long> sorted = BatchUtils.ids(ids);
        for (long id : sorted) {
            userMapper.lockById(sessionManager.currentUserId());
            requireAdmin("delete");
            BlogPageView row = pageViewMapper.lockById(id);
            requireAdmin("delete");
            if (row == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, TrafficMessages.PAGE_VIEW_NOT_FOUND);
            }
        }
        for (long id : sorted) {
            pageViewMapper.deleteById(id);
        }
    }

}
