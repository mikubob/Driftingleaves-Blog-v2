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
 * 文件数据访问接口
 */
@Mapper
public interface FileMapper extends BaseMapper<BlogFile> {

    /** 按路径中的文章和文件编号匹配同一条引用。 */
    record ArticleFile(long articleId, long fileId) {
    }

    /** 返回当前存储空间的文件，只有文章附件需要携带文章编号。 */
    record PublicFile(long fileId, String objectKey, Long articleId) {
    }

    /** 批量读取展示图候选文件，公开目录由调用方检查。 */
    List<PublicFile> displayImages(@Param("ids") List<Long> ids, @Param("bucket") String bucket);

    /** 批量读取指定公开文章实际引用的附件。 */
    List<PublicFile> publicArticleFiles(@Param("pairs") List<ArticleFile> pairs, @Param("bucket") String bucket,
            @Param("now") LocalDateTime now);

    /** 批量读取至少有一首启用曲目引用的文件。 */
    List<PublicFile> publicMusicFiles(@Param("ids") List<Long> ids, @Param("bucket") String bucket);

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
     * 按上传者权限范围删除文件记录，调用方须已持有文件行锁。
     *
     * @param id 文件 ID
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @return 受影响行数
     */
    int deleteScoped(@Param("id") long id, @Param("uploader") Long uploader);

    /**
     * 加行锁查询文件记录，调用方按文件 ID 升序锁定且早于文章锁。
     *
     * @param id 文件 ID
     * @return 文件记录，不存在时返回 null
     */
    BlogFile lockFile(@Param("id") long id);

    /**
     * 按上传者权限范围查询文件记录
     *
     * @param id 文件 ID
     * @param uploader SELF 范围上传者 ID，ALL 范围为 null
     * @return 范围内的文件记录，不存在或越界时返回 null
     */
    BlogFile scopedFile(@Param("id") long id, @Param("uploader") Long uploader);

    /** 按id顺序锁定一批文件。 */
    List<BlogFile> lockFiles(@Param("ids") List<Long> ids);

    /** 按文件id检查站内引用。 */
    boolean hasReference(@Param("fileId") long fileId);

    /** 清空指定业务记录的文件引用。 */
    void clearReferences(@Param("type") String type, @Param("key") String key);

    /** 批量记录同一来源的文件引用。 */
    void addReferences(@Param("type") String type, @Param("key") String key, @Param("ids") List<Long> ids);

    /** 记录已删除元数据的存储对象，允许物理删除失败后重试。 */
    void addPendingDeletion(BlogFile file);

    /** 按文件id和上传者范围查找待删除的存储对象。 */
    BlogFile pendingDeletion(@Param("id") long id, @Param("uploader") Long uploader);

    /** 清理已成功删除的存储对象记录。 */
    void removePendingDeletion(@Param("id") long id);

    /**
     * 检查指定文章是否引用了指定文件，走 blog_file_reference 主键查询。
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @return 是否存在引用关系
     */
    boolean hasArticleFileReference(@Param("articleId") long articleId, @Param("fileId") long fileId);
}
