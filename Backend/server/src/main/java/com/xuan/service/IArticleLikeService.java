package com.xuan.service;

import com.xuan.vo.LikeStateVO;

import java.util.List;

/**
 * 文章点赞服务接口 - 定义文章点赞状态查询及增删管理相关的业务操作方法
 * 涵盖本人点赞状态查询、幂等点赞与取消点赞以及文章永久删除时的关联点赞清理
 */
public interface IArticleLikeService {

    /**
     * 查询当前登录用户对指定文章的点赞状态
     * 要求用户已登录且目标文章处于公开状态，不额外校验点赞操作权限
     *
     * @param article 目标文章 ID
     * @return 当前用户的点赞状态及文章点赞总数
     */
    LikeStateVO state(long article);

    /**
     * 为指定公开文章执行点赞操作
     * 校验原会话有效性、点赞权限及文章公开状态，重复点赞保持幂等并返回已点赞结果
     *
     * @param article 目标文章 ID
     * @return 点赞操作后的点赞状态及文章点赞总数
     */
    LikeStateVO like(long article);

    /**
     * 取消当前用户对指定公开文章的点赞
     * 仅允许操作公开文章且未点赞时保持幂等成功，非公开文章的历史点赞记录予以保留
     *
     * @param article 目标文章 ID
     * @return 取消点赞后的点赞状态及文章点赞总数
     */
    LikeStateVO unlike(long article);

    /**
     * 批量清理指定文章的全部点赞记录
     * 供文章永久删除事务内同步调用，确保文章关联点赞数据一并清除
     *
     * @param articleIds 待清理点赞记录的文章 ID 列表
     */
    void deleteByArticle(List<Long> articleIds);
}
