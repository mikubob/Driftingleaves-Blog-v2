package com.xuan.service;

import com.xuan.dto.KeywordPageQueryDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.result.PageResult;
import com.xuan.vo.TagPublicDetailVO;

import java.util.List;

/**
 * 标签服务接口 - 定义文章标签公开检索及后台字典管理相关的业务操作方法
 * 涵盖公开标签列表、按路径标识详情查询以及后台增删改，标签全站共用且文章关联由文章服务统一维护
 */
public interface ITagService {

    /**
     * 分页查询前台公开标签列表
     * 返回全部标签及其公开文章计数，尚未关联任何公开文章的空标签同样予以返回
     *
     * @param query 分页查询条件
     * @return 公开标签详情分页结果
     */
    PageResult<TagPublicDetailVO> publicTags(PageQueryDTO query);

    /**
     * 根据路径标识查询公开标签详情
     * 按大小写敏感的 slug 精确匹配标签，空标签返回的公开文章数量为零
     *
     * @param slug 标签唯一路径标识
     * @return 公开标签详情视图
     */
    TagPublicDetailVO publicDetail(String slug);

    /**
     * 分页查询后台标签列表
     * 支持按标签名称字面模糊筛选，返回完整标签实体分页结果
     *
     * @param query 关键词及分页查询条件
     * @return 后台标签实体分页结果
     */
    PageResult<BlogTag> listTags(KeywordPageQueryDTO query);

    /**
     * 根据标签 ID 查询后台标签详情
     * 在只读事务中读取单条标签资料，目标标签不存在时返回 404
     *
     * @param id 目标标签 ID
     * @return 标签实体详情
     */
    BlogTag detail(long id);

    /**
     * 新增一条文章标签记录
     * 校验名称与路径标识唯一性后落库，创建时不自动关联任何已有文章
     *
     * @param request 标签创建写入参数
     * @return 创建成功后的标签实体
     */
    BlogTag create(TagWriteDTO request);

    /**
     * 根据标签 ID 更新标签资料
     * 校验唯一性约束后替换标签名称与路径标识，保留既有文章标签关联关系
     *
     * @param id 目标标签 ID
     * @param request 标签更新写入参数
     * @return 更新后的标签实体
     */
    BlogTag update(long id, TagWriteDTO request);

    /**
     * 批量删除标签并清理文章标签关联
     * 在同一事务中移除所有关联的文章标签中间记录并删除标签本体，保留文章数据，失败则整批回滚
     *
     * @param items 待删除的标签 ID 字符串列表
     */
    void deleteBatch(List<String> items);
}
