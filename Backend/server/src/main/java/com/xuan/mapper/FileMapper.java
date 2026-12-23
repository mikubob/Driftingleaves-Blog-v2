package com.xuan.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogFile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 文件数据访问接口 - 定义站内文件元数据及引用关系的持久化操作方法
 * 继承自 MyBatis-Plus 的 BaseMapper，提供权限范围过滤查询与删除、站内文件引用维护、待清理对象记录管理及公开附件检索操作
 */
@Mapper
public interface FileMapper extends BaseMapper<BlogFile> {

    /**
     * 按当前 OSS 存储桶和对象键批量查找文件记录，供保存引用时校验与映射
     *
     * @param bucket OSS 存储桶名称
     * @param keys OSS 对象键列表
     * @return 匹配的文件记录列表
     */
    List<BlogFile> ossFiles(@Param("bucket") String bucket, @Param("keys") List<String> keys);

    /**
     * 分页查询文件列表，并在 SQL 中限制上传者权限范围。
     *
     * @param page 分页参数
     * @param query 查询条件
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @param filterUploader 筛选条件中的上传者 ID，可为空
     * @return 文件分页结果
     */
    IPage<BlogFile> filePage(IPage<BlogFile> page,
            @Param("query") FileQueryDTO query,
            @Param("uploader") Long uploader,
            @Param("filterUploader") Long filterUploader);

    /**
     * 按上传者权限范围删除文件记录。
     *
     * @param id 文件 ID
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int deleteScoped(@Param("id") long id, @Param("uploader") Long uploader);

    /**
     * 按上传者权限范围查询文件记录。
     *
     * @param id 文件 ID
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @return 范围内的文件记录，不存在或越界时返回 null
     */
    BlogFile scopedFile(@Param("id") long id, @Param("uploader") Long uploader);

    /**
     * 按文件 ID 升序查询一批文件。
     *
     * @param ids 文件 ID 列表
     * @return 按 ID 升序文件记录
     */
    List<BlogFile> loadFiles(@Param("ids") List<Long> ids);

    /**
     * 按文件 ID 检查站内引用。
     *
     * @param fileId 文件 ID
     * @return 是否存在站内引用
     */
    boolean hasReference(@Param("fileId") long fileId);

    /**
     * 清空指定业务记录的文件引用。
     *
     * @param type 引用来源类型
     * @param key 来源记录标识
     */
    void clearReferences(@Param("type") String type, @Param("key") String key);

    /**
     * 批量记录同一来源的文件引用。
     *
     * @param type 引用来源类型
     * @param key 来源记录标识
     * @param ids 文件 ID 列表
     */
    void addReferences(@Param("type") String type, @Param("key") String key, @Param("ids") List<Long> ids);

    /**
     * 记录已删除元数据的存储对象，允许物理删除失败后重试。
     *
     * @param file 文件资料和存储位置
     */
    void addPendingDeletion(BlogFile file);

    /**
     * 按文件 ID 和上传者范围查询待删除的存储对象。
     *
     * @param id 原文件 ID
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @return 待清理记录，不存在或越界时为 null
     */
    BlogFile pendingDeletion(@Param("id") long id, @Param("uploader") Long uploader);

    /**
     * 清理已成功删除的存储对象记录。
     *
     * @param id 文件 ID
     */
    void removePendingDeletion(@Param("id") long id);

    /**
     * 检查指定文章是否引用了指定文件，走 blog_file_reference 主键查询。
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @return 是否存在引用关系
     */
    boolean hasArticleFileReference(@Param("articleId") long articleId, @Param("fileId") long fileId);

    /**
     * 查询当前公开文章实际引用的附件文件信息
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @param now 当前 UTC 时间
     * @return 附件文件记录，文章未公开或未引用该文件时返回 null
     */
    BlogFile publicAttachment(@Param("articleId") long articleId, @Param("fileId") long fileId,
            @Param("now") LocalDateTime now);

    /**
     * 按引用来源类型和来源标识列表批量清理文件引用记录
     *
     * @param type 引用来源类型
     * @param keys 来源记录标识列表
     */
    void clearSources(@Param("type") String type, @Param("keys") List<String> keys);
}
