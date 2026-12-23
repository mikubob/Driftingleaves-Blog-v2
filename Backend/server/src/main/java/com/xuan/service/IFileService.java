package com.xuan.service;

import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.handler.FileContent;
import com.xuan.result.PageResult;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.List;

/**
 * 文件服务接口 - 定义文件上传、音频解析、访问分发及引用清理管理相关的业务操作方法
 * 涵盖上传者数据范围校验、文章与音乐附件鉴权、事务失败存储回滚清理以及本站或 CDN 访问路由
 */
public interface IFileService {

    /**
     * 分页查询后台文件列表
     * 严格按当前账号的文件查询权限限定上传者范围，列表与总数在同一只读事务中一致读取
     *
     * @param query 文件分页与筛选条件
     * @return 权限范围内的文件分页结果
     */
    PageResult<FileVO> listFiles(FileQueryDTO query);

    /**
     * 根据文件 ID 查询文件元数据详情
     * 按当前账号的文件查询权限范围校验可见性，文件元数据创建后不支持编辑
     *
     * @param id 目标文件 ID
     * @return 权限范围内的文件资料视图
     */
    FileVO detail(long id);

    /**
     * 上传文件并完成格式校验与存储落库
     * 先在事务外暂存并校验图片、音频或歌词内容，对象存储写入成功后落库元数据，事务失败时自动清理新上传对象
     *
     * @param file 客户端上传的多部分文件对象
     * @param publicImage 是否作为公开展示图片保存
     * @param usage 文件业务用途标识
     * @return 已落库的文件资料视图
     */
    FileVO upload(MultipartFile file, boolean publicImage, String usage);

    /**
     * 在短写事务内提交文件上传元数据与派生记录
     * 供 upload 通过代理调用，在事务内复核上传权限、持久化文件与音频元数据并记录脱敏操作日志
     *
     * @param file 原始上传文件（用于提取脱敏审计元数据）
     * @param row 已写入对象存储的主文件元数据实体
     * @param metadata 解析得到的音频元数据实体，非音频文件为空
     * @param derived 同步生成的封面或歌词等派生文件实体列表
     * @return 提交成功后的文件响应视图
     */
    FileVO commitUpload(MultipartFile file, BlogFile row, BlogAudioMetadata metadata, List<BlogFile> derived);

    /**
     * 查询指定音频文件的元数据缓存
     * 校验当前账号的文件查询权限范围后读取已解析的音频标签、时长及派生文件信息
     *
     * @param id 目标音频文件 ID
     * @return 音频元数据解析视图
     */
    AudioMetadataVO audioMetadata(long id);

    /**
     * 重新解析指定音频文件的元信息及内嵌资源
     * 在数据库事务外重新读取音频内容并上传新派生文件，随后通过事务提交方法替换旧缓存
     *
     * @param id 目标音频文件 ID
     * @return 重新解析后的音频元数据视图
     */
    AudioMetadataVO reparse(long id);

    /**
     * 在事务内提交音频重解析后的元数据与派生文件引用
     * 复核原文件存在性与操作权限后替换音频元数据缓存及派生关联，避免并发脏写
     *
     * @param id 目标音频文件 ID
     * @param metadata 重新解析得到的音频元数据实体
     * @param derived 新生成的派生文件实体列表
     * @return 更新后的音频元数据视图
     */
    AudioMetadataVO commitReparse(long id,
            BlogAudioMetadata metadata, List<BlogFile> derived);

    /**
     * 上传公开展示图片并生成可直接访问的展示 URI
     * 执行图片格式校验与公开存储流程，返回对应的本站访问路径或 CDN 地址
     *
     * @param file 客户端上传的图片文件
     * @param usage 图片展示场景用途标识
     * @return 公开展示图片的可访问 URI
     */
    URI uploadDisplayImage(MultipartFile file, String usage);

    /**
     * 根据文件 ID 读取原始文件内容
     * 按当前账号的文件查询权限限定可访问范围，与文件是否关联公开文章无关
     *
     * @param id 目标文件 ID
     * @return 原始文件的流式读取或跳转封装对象
     */
    FileContent original(long id);

    /**
     * 根据文件 ID 读取公开展示图片内容
     * 仅允许读取标记为公开展示的图片资源，返回文件读取流或跳转信息
     *
     * @param id 目标公开图片文件 ID
     * @return 公开展示图片的读取或跳转封装对象
     */
    FileContent displayImage(long id);

    /**
     * 根据文件 ID 删除未被引用的文件
     * 先校验引用关系并提交元数据删除，再异步或同步清理底层存储对象，清理失败可按原 ID 重试
     *
     * @param id 待删除的文件 ID
     */
    void delete(long id);

    /**
     * 读取指定文章关联的附件内容
     * 在同一只读事务中依次校验文件与文章关联，公开模式仅放行公开文章，后台模式分别校验文章与文件权限范围
     *
     * @param articleId 所属文章 ID
     * @param fileId 目标附件文件 ID
     * @param admin 是否按后台文章及文件查询权限执行鉴权
     * @return 文章附件的读取或跳转封装对象
     */
    FileContent attachment(long articleId, long fileId, boolean admin);

    /**
     * 读取公开展示曲目所引用的音乐或派生附件
     * 校验文件确被当前公开展示曲目实际引用，仅在允许重定向时返回 CDN 跳转地址
     *
     * @param fileId 目标音乐相关文件 ID
     * @param allowRedirect 是否允许返回 CDN 重定向地址（仅 GET 请求允许）
     * @return 音乐附件的读取或跳转封装对象
     */
    FileContent musicAttachment(long fileId, boolean allowRedirect);

    /**
     * 批量删除多个文件并返回逐条执行结果
     * 每个文件在独立事务中提交删除，严格按输入顺序汇总成功与失败状态，部分失败时不将整批标为成功
     *
     * @param ids 待删除的文件 ID 字符串列表
     * @return 按输入顺序排列的批量文件删除结果视图
     */
    BatchFileResultsVO deleteBatch(List<String> ids);
}
