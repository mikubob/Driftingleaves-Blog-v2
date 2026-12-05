package com.xuan.mapper.mobile;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.vo.MobileReviewItemVO;
import com.xuan.vo.MobileSummaryVO.PendingItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 查询手机后台的待审列表和提醒窗口。 */
@Mapper
public interface MobileReviewMapper {

    /** 分页查询待审评论，author 为空时查询全部文章。 */
    IPage<MobileReviewItemVO> pendingCommentPage(IPage<MobileReviewItemVO> page, @Param("author") Long author);

    /** 查询待审评论总数及最近记录，author 为空时查询全部文章。 */
    IPage<PendingItem> pendingCommentWindow(IPage<PendingItem> page, @Param("author") Long author);

    /** 分页查询待审留言，私密留言只返回标记。 */
    IPage<MobileReviewItemVO> pendingMessagePage(IPage<MobileReviewItemVO> page);

    /** 查询待审留言总数及最近记录的标识和创建时间。 */
    IPage<PendingItem> pendingMessageWindow(IPage<PendingItem> page);
}
