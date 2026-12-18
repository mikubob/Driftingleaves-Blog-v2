package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.dto.TagQueryDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.entity.BlogTag;
import com.xuan.result.PageResult;
import com.xuan.vo.TagProfileVO;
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
     * @return 公开标签分页结果
     */
    PageResult<TagPublicDetailVO> publicTags(PageQueryDTO query);

    /**
     * 按大小写敏感 slug 查询标签，空标签的公开文章数为零。
     *
     * @param slug 标签路径标识
     * @return 公开标签详情
     */
    TagPublicDetailVO publicDetail(String slug);

    /**
     * 获取后台标签列表，按名称字面筛选。
     *
     * @param query 分页及筛选条件
     * @return 后台标签分页结果
     */
    PageResult<BlogTag> listTags(TagQueryDTO query);

    /**
     * 获取标签详情和当前版本，不存在就返回 404。
     *
     * @param id 标签 ID
     * @return 标签详情及当前版本
     */
    TagProfileVO detail(long id);

    /**
     * 新增标签，不自动关联文章。
     *
     * @param request 标签写入参数
     * @return 创建后的标签
     */
    BlogTag create(TagWriteDTO request);

    /**
     * 按 ID 升序锁定仍存在的标签，返回已锁定的id。调用方须在写事务中。
     *
     * @param tagIds 文章涉及的标签 ID
     * @return 实际锁定的标签 ID 集合
     */
    Set<Long> lockExistingTagsForArticle(Collection<Long> tagIds);

    /**
     * 根据 ID 更新标签，先锁住标签并检查版本，再替换名称和 slug。
     *
     * @param id 标签 ID
     * @param request 标签写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的标签及版本
     */
    TagProfileVO update(long id, TagWriteDTO request, String revision);

    /**
     * 整批核对版本后删除标签和文章标签关联，保留文章。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    void deleteBatch(List<BatchItemDTO> items);
}
