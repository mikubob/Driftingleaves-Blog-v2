package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.constant.AuthConstant;
import com.xuan.mapper.MobileReviewMapper;
import com.xuan.mapper.MobileStatisticsMapper;
import com.xuan.security.MobileReviewScope;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IMobileSummaryService;
import com.xuan.service.IUserService;
import com.xuan.vo.MobileSummaryVO.PendingItem;
import com.xuan.vo.MobileSummaryVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** 查询当前手机账号的访问量和待审摘要。 */
@Service
@RequiredArgsConstructor
public class MobileSummaryServiceImpl implements IMobileSummaryService {

    private static final int WINDOW_SIZE = 20;

    private final IUserService userService;
    private final AuthorizationProvider authorizationProvider;
    private final MobileStatisticsMapper mobileStatisticsMapper;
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
            pageViewCount = mobileStatisticsMapper.pageViewCount(
                    statisticsDate.atStartOfDay(),
                    statisticsDate.plusDays(1).atStartOfDay(), null);
        }

        // 3. 评论按可审核范围查询，仅限本人时按文章作者筛选。
        String commentScope = MobileReviewScope.comments(scopes);
        IPage<PendingItem> comments = null;
        if (commentScope != null) {
            Long author = AuthConstant.SCOPE_SELF.equals(commentScope) ? userId : null;
            comments = mobileReviewMapper.pendingCommentWindow(new Page<>(1, WINDOW_SIZE), author);
        }

        // 4. 留言查询和审核权限都覆盖全部留言时才读取待审记录。
        boolean canReviewMessages = MobileReviewScope.canReviewMessages(scopes);
        IPage<PendingItem> messages = null;
        if (canReviewMessages) {
            messages = mobileReviewMapper.pendingMessageWindow(new Page<>(1, WINDOW_SIZE));
        }

        // 5. 无权查看的统计项保留空值，与待审数量为零区分。
        return new MobileSummaryVO(userId, asOf, statisticsDate, pageViewCount,
                commentScope,
                comments == null ? null : Long.toString(comments.getTotal()),
                comments == null ? null : comments.getRecords(),
                canReviewMessages ? AuthConstant.SCOPE_ALL : null,
                messages == null ? null : Long.toString(messages.getTotal()),
                messages == null ? null : messages.getRecords());
    }
}
