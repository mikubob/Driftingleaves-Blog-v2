package com.xuan.service.impl.mobile;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.constant.DataScope;
import com.xuan.mapper.mobile.MobileReviewMapper;
import com.xuan.mapper.mobile.MobileStatisticsMapper;
import com.xuan.policy.MobileReviewScope;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.service.mobile.IMobileSummaryService;
import com.xuan.vo.MobileSummaryVO;
import com.xuan.vo.MobileSummaryVO.PendingItem;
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

    /** 使用同一数据库快照读取待审总数和提醒窗口。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MobileSummaryVO summary() {
        long userId = userService.requireCurrent();
        Map<String, String> scopes = authorizationProvider.capabilities(userId).getDataScopes();
        LocalDateTime asOf = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate statisticsDate = asOf.toLocalDate();

        String pageViewCount = null;
        if (DataScope.ALL.equals(scopes.get("blog:statistics:query"))) {
            pageViewCount = mobileStatisticsMapper.pageViewCount(
                    statisticsDate.atStartOfDay(), statisticsDate.plusDays(1).atStartOfDay(), null);
        }

        String commentScope = MobileReviewScope.comments(scopes);
        IPage<PendingItem> comments = null;
        if (commentScope != null) {
            Long author = DataScope.SELF.equals(commentScope) ? userId : null;
            comments = mobileReviewMapper.pendingCommentWindow(new Page<>(1, WINDOW_SIZE), author);
        }

        boolean canReviewMessages = MobileReviewScope.canReviewMessages(scopes);
        IPage<PendingItem> messages = null;
        if (canReviewMessages) {
            messages = mobileReviewMapper.pendingMessageWindow(new Page<>(1, WINDOW_SIZE));
        }

        return new MobileSummaryVO(userId, asOf, statisticsDate, pageViewCount,
                commentScope, comments == null ? null : Long.toString(comments.getTotal()),
                comments == null ? null : comments.getRecords(),
                canReviewMessages ? DataScope.ALL : null, messages == null ? null : Long.toString(messages.getTotal()),
                messages == null ? null : messages.getRecords());
    }
}
