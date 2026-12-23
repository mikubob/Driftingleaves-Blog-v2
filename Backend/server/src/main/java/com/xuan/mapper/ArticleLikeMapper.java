package com.xuan.mapper;

import com.xuan.vo.LikeStateVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 文章点赞数据访问接口 - 定义文章点赞数据的持久化操作方法
 * 提供点赞状态统计查询、单条点赞记录增删以及文章删除时的关联点赞批量清理操作
 */
@Mapper
public interface ArticleLikeMapper {

    /**
     * 查询当前用户对文章的点赞状态及真实点赞总数
     *
     * @param article 文章 ID
     * @param user 用户 ID
     * @return 点赞状态与总数
     */
    LikeStateVO state(@Param("article") long article, @Param("user") long user);

    /**
     * 新增一条文章点赞记录
     *
     * @param article 文章 ID
     * @param user 用户 ID
     */
    void add(@Param("article") long article, @Param("user") long user);

    /**
     * 删除指定用户对文章的点赞记录
     *
     * @param article 文章 ID
     * @param user 用户 ID
     */
    void remove(@Param("article") long article, @Param("user") long user);

    /**
     * 根据文章 ID 列表批量删除关联点赞记录
     *
     * @param ids 文章 ID 列表
     */
    void deleteByArticle(@Param("ids") List<Long> ids);
}
