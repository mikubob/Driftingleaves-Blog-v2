package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.KeywordPageQueryDTO;
import com.xuan.entity.BlogTag;
import com.xuan.vo.TagPublicDetailVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文章标签数据访问接口 - 定义文章标签数据的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供公开标签详情与文章数统计、后台条件分页查询、名称别名更新及文章关联清理操作
 */
@Mapper
public interface TagMapper extends BaseMapper<BlogTag> {

    /**
     * 根据 slug 查询标签详情及关联公开文章数
     *
     * @param slug 标签 slug
     * @param now 当前 UTC 时间
     * @return 公开标签详情，不存在时返回 null
     */
    TagPublicDetailVO publicBySlug(@Param("slug") String slug, @Param("now") LocalDateTime now);

    /**
     * 分页查询标签及关联公开文章数
     *
     * @param page 分页参数
     * @param now 当前 UTC 时间
     * @return 公开标签分页结果
     */
    IPage<TagPublicDetailVO> publicPage(IPage<TagPublicDetailVO> page, @Param("now") LocalDateTime now);

    /**
     * 分页查询后台标签列表，按标签 ID 升序排列。
     *
     * @param page 分页参数
     * @param query 查询条件
     * @return 标签分页结果
     */
    IPage<BlogTag> tagPage(IPage<BlogTag> page, @Param("query") KeywordPageQueryDTO query);

    /**
     * 更新已有标签的名称和别名，更新时间由数据库维护
     *
     * @param id 标签 ID
     * @param tagName 标签名称
     * @param slug 标签别名
     * @return 受影响行数
     */
    int updateTag(@Param("id") long id, @Param("tagName") String tagName, @Param("slug") String slug);

    /**
     * 根据标签 ID 删除文章关联。
     *
     * @param ids 标签 ID 集合
     */
    void deleteArticleTags(@Param("ids") List<Long> ids);

}
