package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.MobileReviewMapper;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.security.MobileReviewScope;
import com.xuan.service.IMobileReviewService;
import com.xuan.service.IUserService;
import com.xuan.vo.MobileReviewItemVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** 查询手机待审列表，列表与摘要共用审核权限规则。 */
@Service
@RequiredArgsConstructor
public class MobileReviewServiceImpl implements IMobileReviewService {

    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final MobileReviewMapper mobileReviewMapper;

    /**
     * 分页查询待审评论，没有审核权限时按查询范围返回只读列表。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 可见评论分页、实际范围和审核能力
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QueuePage comments(int page, int pageSize) {
        // 1. 缺少评论查询权限时拒绝访问。
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        String queryScope = scopes.get("blog:comment:query");
        if (queryScope == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(),
                    ErrorCodeConstant.FORBIDDEN, MessageConstant.REVIEW_COMMENT_QUERY_FORBIDDEN);
        }

        // 2. 有审核权限时取查询与审核范围的交集，否则只允许查看。
        String reviewScope = MobileReviewScope.comments(scopes);
        String scope = reviewScope == null ? queryScope : reviewScope;
        Long author = AuthConstant.SCOPE_SELF.equals(scope) ? userId : null;

        // 3. 仅限本人时按文章作者筛选，同时返回是否可审核。
        IPage<MobileReviewItemVO> items = mobileReviewMapper.pendingCommentPage(
                new Page<>(page, pageSize), author);
        return new QueuePage(scope, reviewScope != null, PageResult.from(items));
    }

    /**
     * 分页读取待审留言，查询权限须覆盖全部留言。
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 全部待审留言分页及审核能力
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QueuePage messages(int page, int pageSize) {
        // 1. 留言没有按作者筛选的范围，查询权限必须覆盖全部留言。
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        if (!AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:query"))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(),
                    ErrorCodeConstant.FORBIDDEN, MessageConstant.REVIEW_MESSAGE_QUERY_FORBIDDEN);
        }

        // 2. 单独判断审核权限，允许只有查询权限的账号查看列表。
        boolean canReview = MobileReviewScope.canReviewMessages(scopes);
        IPage<MobileReviewItemVO> items = mobileReviewMapper.pendingMessagePage(
                new Page<>(page, pageSize));
        return new QueuePage(AuthConstant.SCOPE_ALL, canReview, PageResult.from(items));
    }
}
