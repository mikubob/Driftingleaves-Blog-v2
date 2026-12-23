package com.xuan.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.vo.MobilePendingItemVO;
import com.xuan.vo.MobileReviewItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 移动端待审内容数据访问接口 - 定义手机后台待审列表与提醒窗口数据的持久化查询方法
 * 提供按作者权限范围过滤的待审评论分页与窗口汇总，以及隐藏私密正文的待审留言分页与窗口汇总查询
 */
@Mapper
public interface MobileReviewMapper {

    /**
     * 分页查询待审评论，author 为空时查询全部文章。
     *
     * @param page 分页参数
     * @param author 文章作者 ID，为空时不限作者
     * @return 待审评论卡片分页
     */
    IPage<MobileReviewItemVO> pendingCommentPage(IPage<MobileReviewItemVO> page, @Param("author") Long author);

    /**
     * 查询待审评论总数及最近记录，author 为空时查询全部文章。
     *
     * @param page 分页参数
     * @param author 文章作者 ID，为空时不限作者
     * @return 评论总数和窗口内的评论 ID、创建时间
     */
    IPage<MobilePendingItemVO> pendingCommentWindow(IPage<MobilePendingItemVO> page, @Param("author") Long author);

    /**
     * 分页查询待审留言，私密留言隐藏正文预览。
     *
     * @param page 分页参数
     * @return 待审留言卡片分页，私密留言不返回正文预览
     */
    IPage<MobileReviewItemVO> pendingMessagePage(IPage<MobileReviewItemVO> page);

    /**
     * 查询待审留言总数及最近记录的标识和创建时间。
     *
     * @param page 分页参数
     * @return 留言总数和窗口内的留言 ID、创建时间
     */
    IPage<MobilePendingItemVO> pendingMessageWindow(IPage<MobilePendingItemVO> page);
}
