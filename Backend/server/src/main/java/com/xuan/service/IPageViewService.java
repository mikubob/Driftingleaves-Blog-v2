package com.xuan.service;

import com.xuan.dto.PageViewQueryDTO;
import com.xuan.entity.BlogPageView;
import com.xuan.result.PageResult;

import java.util.List;

/**
 * 浏览记录服务接口 - 定义页面浏览日志查询、清理及关联引用解绑管理相关的业务操作方法
 * 涵盖后台全量分页查询、批量删除以及文章或访客删除时的历史浏览记录保留与外键置空，不支持编辑历史流水
 */
public interface IPageViewService {

    /**
     * 分页查询后台页面浏览记录列表
     * 要求当前账号具备 ALL 数据范围，支持按站点、时间范围与访客等条件组合筛选
     *
     * @param query 浏览记录分页与多维筛选条件
     * @return 页面浏览记录实体分页结果
     */
    PageResult<BlogPageView> listViews(PageViewQueryDTO query);

    /**
     * 批量删除后台页面浏览记录
     * 单条与批量操作统一走此入口，所有删除操作在同一事务中原子提交，失败则整批回滚
     *
     * @param ids 待删除的浏览记录 ID 字符串列表
     */
    void deleteBatch(List<String> ids);

    /**
     * 批量清空浏览记录中对已删除文章的关联引用
     * 供文章永久删除事务内调用，保留历史浏览统计记录并将对应的文章 ID 字段置空
     *
     * @param articleIds 已永久删除的文章 ID 列表
     */
    void clearArticle(List<Long> articleIds);

    /**
     * 清空浏览记录中对已删除访客的关联引用
     * 供访客删除事务内调用，保留历史浏览统计记录并将对应的访客 ID 字段置空
     *
     * @param visitorId 待删除的访客 ID
     */
    void clearVisitor(long visitorId);
}
