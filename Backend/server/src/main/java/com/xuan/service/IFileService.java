package com.xuan.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.model.FileContent;
import com.xuan.model.ResourceVersion;
import com.xuan.result.PageResult;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;

/**
 * 文件业务接口，检查上传者范围、文章和音乐引用，处理存储失败后的清理，不返回存储直链。
 */
public interface IFileService extends IService<BlogFile> {

    /**
     * 分页查询文件，按文件查询权限限定范围，文件资料和总数在同一个只读事务中查询。
     */
    PageResult<FileVO> listFiles(FileQueryDTO query);

    /**
     * 根据id查询文件资料，按文件查询权限限定范围；文件资料不能编辑，不生成版本。
     */
    FileVO detail(long id);

    /**
     * 上传文件，先临时保存并检查图片、音频或歌词，存储成功后保存文件资料；事务失败时删除新上传的文件。
     */
    FileVO upload(MultipartFile file, boolean publicImage, String usage);

    /**
     * 在短写事务内复核上传权限、落库文件元数据并记录操作日志，供 upload 通过代理调用。
     *
     * @param file 上传文件（用于记录脱敏审计元数据）
     * @param row 已写入存储的文件元数据
     * @param metadata 音频解析结果，其他文件为空
     * @param derived 已保存的派生文件
     * @return 保存后的文件响应视图
     */
    FileVO commitUpload(MultipartFile file, BlogFile row, BlogAudioMetadata metadata, List<BlogFile> derived);

    /** 在文件查询范围内读取音频缓存和版本。 */
    ResourceVersion<AudioMetadataVO> audioMetadata(long id);

    /** 在事务外重新读取音频并保存新派生文件。 */
    ResourceVersion<AudioMetadataVO> reparse(long id, String revision);

    /** 通过事务代理锁定原文件，复核权限和版本后替换缓存和引用。 */
    ResourceVersion<AudioMetadataVO> commitReparse(long id, String revision,
            BlogAudioMetadata metadata, List<BlogFile> derived);

    /**
     * 上传公开展示图片并返回可直接访问的展示地址。
     *
     * @param file 上传图片文件
     * @param usage 使用场景标识
     * @return 公开展示图片访问地址
     */
    URI uploadDisplayImage(MultipartFile file, String usage);

    /**
     * 根据id读取原文件，按文件查询权限限定范围，与文章是否公开无关。
     */
    FileContent original(long id);

    /**
     * 根据id读取公开上传的展示图片。
     */
    FileContent displayImage(long id);

    /**
     * 根据id删除无人引用的文件，先提交元数据删除，再清理存储对象；清理失败可按原id重试。
     */
    void delete(long id);

    /**
     * 读取文章附件，先锁文件再锁文章；公开接口只允许公开文章，后台分别检查文章和文件的查询权限范围。
     */
    FileContent attachment(long articleId, long fileId, boolean admin);

    /**
     * 读取当前展示曲目实际引用的文件，仅 GET 允许音频跳转。
     */
    FileContent musicAttachment(long fileId, boolean allowRedirect);
    /**
     * 批量删除文件，每个文件独立提交，按输入顺序返回结果，部分失败时不能把整批标为成功。
     */
    BatchFileResultsVO deleteBatch(List<String> ids);
}
