package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.TagQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.result.PageResult;
import com.xuan.vo.TagPublicDetailVO;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 标签业务接口，标签全站共用，文章标签关联仍由文章接口保存。
 */
public interface ITagService extends IService<BlogTag> {

    /**
     * 获取前台标签列表，没有关联文章的标签也会返回。
     *
     * @param query 分页及筛选条件
     */
    PageResult<TagPublicDetailVO> publicTags(PageQueryDTO query);

    /**
     * 按大小写敏感 slug 查询标签，空标签的公开文章数为零。
     *
     * @param slug 标签路径标识
     */
    TagPublicDetailVO publicDetail(String slug);

    /**
     * 获取后台标签列表，按名称字面筛选。
     *
     * @param query 分页及筛选条件
     */
    PageResult<BlogTag> listTags(TagQueryDTO query);

    /**
     * 获取标签详情，不存在就返回 404。
     *
     * @param id 标签 ID
     */
    BlogTag detail(long id);

    /**
     * 新增标签，不自动关联文章。
     *
     * @param request 标签写入参数
     */
    BlogTag create(TagWriteDTO request);

    /**
     * 按 ID 升序锁定仍存在的标签，返回已锁定的id。调用方须在写事务中。
     *
     * @param tagIds 文章涉及的标签 ID
     */
    Set<Long> lockExistingTagsForArticle(Collection<Long> tagIds);

    /**
     * 根据 ID 更新标签，先锁住标签，再替换名称和 slug。
     *
     * @param id 标签 ID
     * @param request 标签写入参数
     */
    BlogTag update(long id, TagWriteDTO request);

    /**
     * 整批删除标签和文章标签关联，保留文章。
     *
     * @param items 选中的记录 ID
     */
    void deleteBatch(List<String> items);
}
