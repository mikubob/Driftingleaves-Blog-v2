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

/**
 * 移动端管理服务实现类
 * 按账号权限查询待审评论和留言，为工作台与桌面小组件提供摘要。
 */
@Service
@RequiredArgsConstructor
public class MobileAdminServiceImpl implements IMobileAdminService {

    /**
     * 移动端首页摘要展示的待审队列窗口大小
     */
    private static final int WINDOW_SIZE = 20;

    /**
     * 用户服务，用于获取并校验当前登录账号 ID
     */
    private final IUserService userService;

    /**
     * 权限提供器，用于查询当前账号具备的各类数据权限范围
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * 统计数据访问层，用于查询全站当日页面访问量
     */
    private final StatisticsMapper statisticsMapper;

    /**
     * 移动端审核数据访问层，用于查询待审评论与待审留言窗口及分页列表
     */
    private final MobileReviewMapper mobileReviewMapper;

    /**
     * 系统时钟，用于以统一 UTC 时间确定统计日期快照
     */
    private final Clock clock;

    /**
     * 查询移动端首页工作台摘要
     * 在同一个只读事务中按当前账号权限范围统计 UTC 当日访问量、待审总数与待审队列首页窗口，无权限项返回 null
     *
     * @return UTC 当日访问量及可审核队列摘要视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MobileSummaryVO summary() {
        // 1. 获取当前账号权限范围，并以同一 UTC 时刻确定统计基准日期
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        LocalDateTime asOf = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate statisticsDate = asOf.toLocalDate();

        // 2. 仅具备全站统计查询权限时才统计当天访问量
        String pageViewCount = null;
        if (AuthConstant.SCOPE_ALL.equals(scopes.get("blog:statistics:query"))) {
            pageViewCount = statisticsMapper.pageViewCount(
                    statisticsDate.atStartOfDay(),
                    statisticsDate.plusDays(1).atStartOfDay(), null);
        }

        // 3. 按评论可审核范围查询待审窗口，范围为 SELF 时仅筛选当前账号所写文章的评论
        String commentScope = MobileReviewScope.comments(scopes);
        IPage<MobilePendingItemVO> comments = null;
        if (commentScope != null) {
            Long author = AuthConstant.SCOPE_SELF.equals(commentScope) ? userId : null;
            comments = mobileReviewMapper.pendingCommentWindow(new Page<>(1, WINDOW_SIZE), author);
        }

        // 4. 仅当留言查询和审核权限均覆盖全站时，才加载待审留言窗口
        boolean canReviewMessages = MobileReviewScope.canReviewMessages(scopes);
        IPage<MobilePendingItemVO> messages = null;
        if (canReviewMessages) {
            messages = mobileReviewMapper.pendingMessageWindow(new Page<>(1, WINDOW_SIZE));
        }

        // 5. 组装摘要视图，无权查看的项目保留为 null 以区分真实待审数量为 0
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
     * 分页查询待审评论列表
     * 无审核权限但具备查询权限时，按查询范围返回只读队列并标记不可审核
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 可见待审评论分页结果、实际数据范围与审核能力标识
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QueuePage comments(int page, int pageSize) {
        // 1. 校验评论查询权限，缺失时直接拒绝访问
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        String queryScope = scopes.get("blog:comment:query");
        if (queryScope == null) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(),
                    ErrorCodeConstant.FORBIDDEN, MessageConstant.REVIEW_COMMENT_QUERY_FORBIDDEN);
        }

        // 2. 具备审核权限时取查询与审核范围的交集，否则沿用查询范围仅作只读展示
        String reviewScope = MobileReviewScope.comments(scopes);
        String scope = reviewScope == null ? queryScope : reviewScope;
        Long author = AuthConstant.SCOPE_SELF.equals(scope) ? userId : null;

        // 3. 范围为 SELF 时按文章作者过滤待审评论，连同审核能力一并返回
        IPage<MobileReviewItemVO> items = mobileReviewMapper.pendingCommentPage(
                new Page<>(page, pageSize), author);
        return new QueuePage(scope, reviewScope != null, PageResult.from(items));
    }

    /**
     * 分页查询待审留言列表
     * 留言无作者隔离范围，要求账号具备全站留言查询权限，审核能力单独判定
     *
     * @param page 页码，从 1 开始
     * @param pageSize 每页记录数
     * @return 全站待审留言分页结果及审核能力标识
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public QueuePage messages(int page, int pageSize) {
        // 1. 校验当前账号是否具备全站留言查询权限
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        if (!AuthConstant.SCOPE_ALL.equals(scopes.get("blog:message:query"))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(),
                    ErrorCodeConstant.FORBIDDEN, MessageConstant.REVIEW_MESSAGE_QUERY_FORBIDDEN);
        }

        // 2. 独立判断审核权限后分页查询待审留言，允许仅具查询权限的账号只读浏览
        boolean canReview = MobileReviewScope.canReviewMessages(scopes);
        IPage<MobileReviewItemVO> items = mobileReviewMapper.pendingMessagePage(
                new Page<>(page, pageSize));
        return new QueuePage(AuthConstant.SCOPE_ALL, canReview, PageResult.from(items));
    }
}
