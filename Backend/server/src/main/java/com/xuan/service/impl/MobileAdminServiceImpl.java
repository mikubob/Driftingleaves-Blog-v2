package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.handler.MobileReviewScope;
import com.xuan.mapper.MobileReviewMapper;
import com.xuan.mapper.StatisticsMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IMobileAdminService;
import com.xuan.service.IUserService;
import com.xuan.vo.MobilePendingItemVO;
import com.xuan.vo.MobileReviewItemVO;
import com.xuan.vo.MobileSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** 查询当前手机账号的访问量、待审摘要和分页列表。 */
@Service
@RequiredArgsConstructor
public class MobileAdminServiceImpl implements IMobileAdminService {

    private static final int WINDOW_SIZE = 20;

    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final StatisticsMapper statisticsMapper;
    private final MobileReviewMapper mobileReviewMapper;
    private final Clock clock;

    /**
     * 在同一只读事务中查询当天访问量、待审总数和待审队列首页记录。
     *
     * @return UTC 当日访问量和可审核队列摘要，无权限的项目为空
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MobileSummaryVO summary() {
        // 1. 获取当前账号的权限，以同一个 UTC 时间确定统计日期。
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        LocalDateTime asOf = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate statisticsDate = asOf.toLocalDate();

        // 2. 只有能查询全站统计的账号才返回当天访问量。
        String pageViewCount = null;
        if (AuthConstant.SCOPE_ALL.equals(scopes.get("blog:statistics:query"))) {
            pageViewCount = statisticsMapper.pageViewCount(
                    statisticsDate.atStartOfDay(),
                    statisticsDate.plusDays(1).atStartOfDay(), null);
        }

        // 3. 评论按可审核范围查询，仅限本人时按文章作者筛选。
        String commentScope = MobileReviewScope.comments(scopes);
        IPage<MobilePendingItemVO> comments = null;
        if (commentScope != null) {
            Long author = AuthConstant.SCOPE_SELF.equals(commentScope) ? userId : null;
            comments = mobileReviewMapper.pendingCommentWindow(new Page<>(1, WINDOW_SIZE), author);
        }

        // 4. 留言查询和审核权限都覆盖全部留言时才读取待审记录。
        boolean canReviewMessages = MobileReviewScope.canReviewMessages(scopes);
        IPage<MobilePendingItemVO> messages = null;
        if (canReviewMessages) {
            messages = mobileReviewMapper.pendingMessageWindow(new Page<>(1, WINDOW_SIZE));
        }

        // 5. 无权查看的统计项保留空值，与待审数量为零区分。
        return MobileSummaryVO.builder()
                .userId(userId)
                .asOf(asOf)
                .statisticsDate(statisticsDate)
                .pageViewCount(pageViewCount)
                .commentReviewScope(commentScope)
                .pendingCommentCount(comments == null ? null : Long.toString(comments.getTotal()))
                .pendingComments(comments == null ? null : comments.getRecords())
                .messageReviewScope(canReviewMessages ? AuthConstant.SCOPE_ALL : null)
                .pendingMessageCount(messages == null ? null : Long.toString(messages.getTotal()))
                .pendingMessages(messages == null ? null : messages.getRecords())
                .build();
    }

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
