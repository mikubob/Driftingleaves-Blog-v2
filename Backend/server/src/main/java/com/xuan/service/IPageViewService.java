package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.PageViewQueryDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.result.PageResult;

import java.util.List;

/**
 * 浏览记录业务接口，只提供查询和清理，不允许编辑。
 */
public interface IPageViewService extends IService<BlogPageView> {

    /**
     * 分页查询后台浏览记录，需要 ALL 范围，按指定字段筛选。
     *
     * @param query 分页与筛选条件
     * @return 浏览记录分页结果
     */
    PageResult<BlogPageView> listViews(PageViewQueryDTO query);

    /**
     * 批量删除浏览记录，单条也走此入口，所有数据库修改一起提交。
     *
     * @param ids 浏览记录 ID 列表
     */
    void deleteBatch(List<String> ids);

    /**
     * 永久删除文章时保留浏览记录并清空文章 ID。调用方须已锁定目标记录。
     *
     * @param articleIds 文章 ID
     */
    void clearArticle(List<Long> articleIds);

    /**
     * 删除访客时保留浏览记录并清空访客 ID。调用方须已锁定目标记录。
     *
     * @param visitorId 访客 ID
     */
    void clearVisitor(long visitorId);
}
