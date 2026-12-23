package com.xuan.service.impl;

import cn.dev33.satoken.exception.NotLoginException;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.dto.ArticleRow;
import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.FileContent;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.properties.ImageProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.PageResult;
import com.xuan.service.IFileService;
import com.xuan.utils.AudioMetadataUtils;
import com.xuan.utils.AudioMetadataUtils.Attachment;
import com.xuan.utils.AudioMetadataUtils.Extraction;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUploadUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.FileUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.ImageCompressUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * 文件服务实现类
 * 管理文件上传、下载和音频解析，入库失败时清理上传对象，删除前核对文件引用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl implements IFileService {

    /**
     * 文件服务自身延迟代理，用于跨事务边界调用短写事务落库与逐条独立删除方法
     */
    private final ObjectProvider<IFileService> fileService;

    /**
     * 文件数据访问层，负责文件记录、引用检查与待删除队列持久化操作
     */
    private final FileMapper fileMapper;

    /**
     * 文章数据访问层，用于在读取后台文章附件时核对文章访问权限范围
     */
    private final ArticleMapper articleMapper;

    /**
     * 音乐数据访问层，用于在读取公开音乐附件时核对公开曲目引用关系
     */
    private final MusicMapper musicMapper;

    /**
     * 后台权限守卫，用于校验文件查询、上传和删除权限范围
     */
    private final AdminGuard adminGuard;

    /**
     * 会话工具类，用于获取当前登录操作人的用户 ID
     */
    private final SessionUtils sessionUtils;

    /**
     * 文件上传校验工具类，用于校验文件名、扩展名、大小限制、图片内容及歌词内容
     */
    private final FileUploadUtils fileUploadUtils;

    /**
     * 文件存储工具类，负责临时文件管理、对象存储写入、CDN 地址生成、流式读取与对象清理
     */
    private final FileStorageUtils fileStorageUtils;

    /**
     * 图片压缩配置属性，控制是否启用压缩及输出格式
     */
    private final ImageProperties imageProperties;

    /**
     * 公开站点配置属性，用于拼接无 CDN 场景下的公开展示图片访问地址
     */
    private final PublicSiteProperties publicSiteProperties;

    /**
     * Spring 事务管理器，用于开启短只读事务和事务提交后的独立清理事务
     */
    private final PlatformTransactionManager transactionManager;

    /**
     * 音频元数据提取工具，用于从歌曲文件中解析标签信息及内嵌封面、歌词
     */
    private final AudioMetadataUtils extractor;

    /**
     * 音频元数据数据访问层，用于保存、查询和替换歌曲解析缓存
     */
    private final AudioMetadataMapper metadataMapper;

    /**
     * 文件引用工具类，用于维护音频元数据与派生封面、歌词之间的引用关系
     */
    private final FileUrlUtils references;

    /**
     * 分页查询后台文件列表
     * 在同一个只读事务中查询文件数据与总数，筛选上传者参数不能突破当前账号的 SELF 数据权限范围
     *
     * @param query 分页与筛选条件
     * @return 文件视图分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<FileVO> listFiles(FileQueryDTO query) {
        Long filter = query.getUploaderId() == null ? null : IdUtils.parse(query.getUploaderId());
        Page<BlogFile> pagination = new Page<>(query.getPage(), query.getPageSize());
        Long scope = ownerScope("blog:file:query");
        IPage<BlogFile> files = fileMapper.filePage(pagination, query, scope, filter);
        IPage<FileVO> result = files.convert(this::view);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询文件详情与可用的 CDN 访问地址
     *
     * @param id 文件 ID
     * @return 文件详情视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FileVO detail(long id) {
        Long scope = ownerScope("blog:file:query");
        BlogFile file = requireFile(fileMapper.scopedFile(id, scope));
        return view(file);
    }

    /**
     * 上传公开展示图片并返回可直接引用的访问地址
     * 复用统一文件上传校验与事务提交流程，配置了 CDN 时优先返回 CDN 地址，否则拼接接口展示地址
     *
     * @param file 上传的图片文件
     * @param usage 上传用途标识
     * @return 公开展示图片访问 URI
     */
    @Override
    public URI uploadDisplayImage(MultipartFile file, String usage) {
        FileVO value = fileService.getObject().upload(file, true, usage);
        if (value.getUrl() != null) {
            return URI.create(value.getUrl());
        }
        return URI.create(publicSiteProperties.base("api") + "/blog/display-images/" + value.getFileId());
    }

    /**
     * 上传文件并落库文件资料
     * 在事务外完成流式写临时文件、内容校验/压缩、音频元数据解析与底层存储写入，最后进入短写事务提交；任一步失败均补偿清理新文件
     *
     * @param upload 客户端上传的文件
     * @param publicImage 是否按公开展示图片方式存储
     * @param usage 显式指定的上传用途，为空时按 MIME 类型推导默认用途
     * @return 上传完成后的文件详情视图
     */
    @Override
    public FileVO upload(MultipartFile upload, boolean publicImage, String usage) {
        // 1. 提前检查上传权限、文件名、扩展名、大小上限及用途匹配性，避免无效大文件占用磁盘与带宽
        adminGuard.requireScope("blog:file:upload");
        var input = fileUploadUtils.check(upload, publicImage);
        String extension = input.extension();
        String mime = input.mime();
        String targetUsage = resolveUsage(usage, mime);
        Path temporary = fileStorageUtils.temporary();
        BlogFile row = new BlogFile();
        List<BlogFile> derived = new ArrayList<>();
        boolean committed = false;
        try {
            // 2. 在事务外限量流式写入临时文件，并按文件类型执行图片校验压缩或歌词格式校验
            long sizeBytes = copyBounded(upload.getInputStream(), temporary, input.limit(), false);
            if (mime.startsWith("image/")) {
                byte[] originalBytes = Files.readAllBytes(temporary);
                BufferedImage image = fileUploadUtils.validateImage(originalBytes, extension);
                byte[] compressed = ImageCompressUtils.compress(originalBytes, image, extension, imageProperties);
                if (imageProperties.isEnabled()) {
                    extension = imageProperties.getOutputFormat().toLowerCase(Locale.ROOT);
                    mime = FileUtils.mimeType(extension);
                }
                if (compressed != originalBytes) {
                    Files.write(temporary, compressed);
                    sizeBytes = compressed.length;
                }
            } else if (!mime.startsWith("audio/")) {
                fileUploadUtils.validateLyrics(Files.readAllBytes(temporary), extension);
            }

            // 3. 填充文件元数据，歌曲类文件同步提取音频标签与内嵌封面/歌词，再将主文件写入底层存储
            row.setUploaderId(sessionUtils.currentUserId());
            row.setOriginalName(input.name());
            row.setMimeType(mime);
            row.setUploadUsage(targetUsage);
            row.setSizeBytes(BigInteger.valueOf(sizeBytes));
            BlogAudioMetadata metadata = null;
            if ("SONG".equals(row.getUploadUsage())) {
                metadata = extractAndStore(temporary, extension, row.getUploaderId(), derived);
            }
            fileStorageUtils.store(temporary, extension, row, publicImage);

            // 4. 通过服务代理进入短写事务，复核上传权限、保存文件及元数据记录并记入操作日志
            FileVO result = fileService.getObject().commitUpload(upload, row, metadata, derived);
            committed = true;
            return result;
        } catch (IOException exception) {
            throw unavailable();
        } finally {
            // 5. 始终清理本地临时文件；若写事务未成功提交，同时补偿删除本次新写入的对象存储文件
            cleanupUpload(temporary, row, derived, committed);
        }
    }

    /**
     * 在短写事务内复核上传权限并落库文件与音频元数据记录，同时由切面记录上传操作审计日志
     *
     * @param upload 原始上传文件（供操作日志切面提取审计上下文）
     * @param row 待落库的主文件实体
     * @param metadata 歌曲文件解析出的音频元数据，非歌曲文件为 null
     * @param derived 同步提取并已上传存储的派生封面与歌词文件列表
     * @return 落库后的文件详情视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPLOAD, target = "blog:file", permission = "blog:file:upload")
    public FileVO commitUpload(MultipartFile upload, BlogFile row, BlogAudioMetadata metadata,
            List<BlogFile> derived) {
        // 1. 进入短写事务后再次复核上传权限，防止并发权限回收
        adminGuard.requireScope("blog:file:upload");

        // 2. 插入主文件及可选音频元数据与派生引用，回查返回（若审计日志写入失败则整体回滚）
        fileMapper.insert(row);
        if (metadata != null) {
            insertMetadata(row.getFileId(), metadata, derived);
        }
        BlogFile created = fileMapper.selectById(row.getFileId());
        return view(created);
    }

    /**
     * 从本地音频临时文件中提取标签元数据，并将内嵌封面与歌词转存为派生文件
     * 供首次上传和重新解析共用，若任一存储步骤抛错，由外层调用方统一清理本次新写入对象
     *
     * @param path 音频本地临时文件路径
     * @param extension 音频文件扩展名
     * @param uploader 归属上传者用户 ID
     * @param derived 用于收集本次新生成派生文件的列表
     * @return 解析出的音频元数据实体
     */
    private BlogAudioMetadata extractAndStore(Path path, String extension, long uploader,
            List<BlogFile> derived) throws IOException {
        Extraction result = extractor.extract(path, extension);
        storeAttachment(result.cover(), "MUSIC_COVER", uploader, derived);
        storeAttachment(result.lyric(), "LYRIC", uploader, derived);
        return result.metadata();
    }

    /**
     * 将音频内嵌的单个附件（封面或歌词）写入私有存储目录并登记到派生文件列表
     * 派生文件统一继承原音频上传者并使用固定安全文件名，避免采信标签中的不可信文件名
     *
     * @param attachment 提取出的附件字节与扩展名，为空时直接跳过
     * @param usage 派生文件上传用途（MUSIC_COVER 或 LYRIC）
     * @param uploader 原音频上传者用户 ID
     * @param derived 派生文件收集列表
     */
    private void storeAttachment(Attachment attachment, String usage, long uploader,
            List<BlogFile> derived) throws IOException {
        if (attachment == null) {
            return;
        }
        String extension = attachment.extension();
        BlogFile file = BlogFile.builder()
                .uploaderId(uploader)
                .originalName(("LYRIC".equals(usage) ? "lyrics." : "cover.") + extension)
                .uploadUsage(usage)
                .mimeType(FileUtils.mimeType(extension))
                .sizeBytes(BigInteger.valueOf(attachment.bytes().length))
                .build();
        // 先写入本地临时文件再提交存储，结束后立即清理临时文件
        Path temporary = fileStorageUtils.temporary();
        try {
            Files.write(temporary, attachment.bytes());
            derived.add(file);
            fileStorageUtils.store(temporary, extension, file, false);
        } finally {
            fileStorageUtils.cleanup(temporary, null);
        }
    }

    /**
     * 落库派生封面与歌词文件、绑定音频元数据并写入引用关系
     * 必须在原音频文件已入库后调用，保证派生文件 ID 严格大于原文件 ID
     *
     * @param id 原音频文件 ID
     * @param metadata 待保存的音频元数据
     * @param derived 本次解析生成的派生文件列表
     */
    private void insertMetadata(long id, BlogAudioMetadata metadata, List<BlogFile> derived) {
        // 1. 关联原音频文件 ID，并逐条入库派生封面与歌词文件
        metadata.setAudioFileId(id);
        Set<Long> ids = new TreeSet<>();
        for (BlogFile file : derived) {
            fileMapper.insert(file);
            ids.add(file.getFileId());
            if ("LYRIC".equals(file.getUploadUsage())) {
                metadata.setLyricFileId(file.getFileId());
            } else {
                metadata.setCoverFileId(file.getFileId());
            }
        }

        // 2. 插入音频元数据记录并刷新元数据对派生文件的引用关系
        metadataMapper.insert(metadata);
        references.replace(FileUrlUtils.AUDIO_METADATA, id, ids);
    }

    /**
     * 读取指定歌曲文件已解析缓存的音频元数据
     * 在同一只读事务快照下查询文件与元数据缓存，纯查询操作不会触发重新解析或生成派生文件
     *
     * @param id 音频文件 ID
     * @return 音频元数据视图
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AudioMetadataVO audioMetadata(long id) {
        requireAudio(id, ownerScope("blog:file:query"));
        return metadataView(id, metadataMapper.selectById(id));
    }

    /**
     * 批量加载派生封面与歌词文件记录并组装音频元数据视图
     * 封面与歌词各自按其存储类型生成对应的访问地址
     *
     * @param id 原音频文件 ID
     * @param row 音频元数据记录，未解析时可为 null
     * @return 音频元数据视图
     */
    private AudioMetadataVO metadataView(long id, BlogAudioMetadata row) {
        Set<Long> ids = derivedIds(row);
        Map<Long, String> urls = new HashMap<>();
        if (!ids.isEmpty()) {
            for (BlogFile file : fileMapper.selectByIds(ids)) {
                urls.put(file.getFileId(), fileStorageUtils.cdnUrl(file));
            }
        }
        return AudioMetadataVO.from(id, row, urls::get);
    }

    /**
     * 校验重新解析音频元数据所需的联合权限与文件归属
     * 同时要求文件查询和上传权限，任一权限范围为 SELF 时仅允许操作本人上传的歌曲文件
     *
     * @param id 音频文件 ID
     * @param queryScope 已校验的文件查询权限范围
     * @return 已确认存在且归属合法的歌曲文件记录
     */
    private BlogFile requireReparse(long id, String queryScope) {
        String uploadScope = adminGuard.requireScope("blog:file:upload");
        boolean all = AuthConstant.SCOPE_ALL.equals(queryScope) && AuthConstant.SCOPE_ALL.equals(uploadScope);
        return requireAudio(id, all ? null : sessionUtils.currentUserId());
    }

    /**
     * 在上传者权限范围内确认目标文件存在且用途为歌曲音频
     *
     * @param id 文件 ID
     * @param scope 上传者归属限制，ALL 范围时传 null
     * @return 校验通过的歌曲文件实体
     */
    private BlogFile requireAudio(long id, Long scope) {
        BlogFile row = requireFile(fileMapper.scopedFile(id, scope));
        if (!"SONG".equals(row.getUploadUsage()) || !row.getMimeType().startsWith("audio/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_UPLOAD_USAGE);
        }
        return row;
    }

    /**
     * 重新下载并解析指定歌曲文件的音频元数据
     * 在事务外按原记录字节数严格等长复制到临时文件并提取新派生附件，提交失败时仅补偿清理本次新对象
     *
     * @param id 音频文件 ID
     * @return 重新解析后的最新音频元数据视图
     */
    @Override
    public AudioMetadataVO reparse(long id) {
        // 1. 在短只读事务内提前校验查询、上传权限与歌曲归属，拒绝无权请求后再读取存储内容
        BlogFile audio = readOnly(() -> requireReparse(id, adminGuard.requireScope("blog:file:query")));
        FileContent source = content(audio);
        String key = audio.getObjectKey();
        String extension = key.substring(key.lastIndexOf('.') + 1);
        Path temporary = fileStorageUtils.temporary();
        List<BlogFile> derived = new ArrayList<>();
        boolean committed = false;
        try {
            // 2. 无论本地存储还是对象存储，均按登记字节数严格等长复制，防止截断或篡改文件发布新缓存
            InputStream input = source.open();
            copyBounded(input, temporary, source.getSizeBytes(), true);

            // 3. 重新解析音频标签并转存新派生附件，通过代理进入写事务原子替换缓存
            BlogAudioMetadata metadata = extractAndStore(temporary, extension, audio.getUploaderId(), derived);
            AudioMetadataVO result = fileService.getObject()
                    .commitReparse(id, metadata, derived);
            committed = true;
            return result;
        } catch (IOException failure) {
            throw unavailable();
        } finally {
            // 4. 始终清理本地临时文件；未成功提交时仅补偿删除本次新生成的派生对象
            cleanupUpload(temporary, null, derived, committed);
        }
    }

    /**
     * 清理上传或重解析流程产生的临时文件，并在事务未提交时补偿删除新写入的存储对象
     *
     * @param temporary 本地临时文件路径
     * @param original 本次新上传的原文件记录，重解析场景传 null
     * @param derived 本次新生成的派生文件列表
     * @param committed 数据库事务是否已成功提交
     */
    private void cleanupUpload(Path temporary, BlogFile original, List<BlogFile> derived, boolean committed) {
        fileStorageUtils.cleanup(temporary, committed ? null : original);
        if (!committed) {
            derived.forEach(file -> fileStorageUtils.cleanup(null, file));
        }
    }

    /**
     * 在写事务内整行替换音频元数据缓存与派生文件引用，并回收不再被引用的旧派生文件
     * 仅更新文件自身的解析缓存，不改动已关联该音频的曲目记录
     *
     * @param id 原音频文件 ID
     * @param metadata 新解析的音频元数据实体
     * @param derived 新生成的派生封面与歌词文件列表
     * @return 更新后的音频元数据视图
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:file", permission = "blog:file:upload",
            targetIdArgument = 0)
    public AudioMetadataVO commitReparse(long id,
            BlogAudioMetadata metadata, List<BlogFile> derived) {
        // 1. 在事务内复核查询与上传权限，读取旧元数据及对应的旧派生文件记录
        String queryScope = adminGuard.requireScope("blog:file:query");
        requireReparse(id, queryScope);
        BlogAudioMetadata old = metadataMapper.selectById(id);
        Map<Long, BlogFile> records = loadDerived(old);

        // 2. 整行删旧插新以彻底清空失效标签字段，随后回收无人引用的旧派生文件
        metadataMapper.deleteById(id);
        insertMetadata(id, metadata, derived);
        recycleDerived(records);
        return metadataView(id, metadataMapper.selectById(id));
    }

    /**
     * 根据旧音频元数据加载对应的旧派生封面和歌词文件记录
     *
     * @param old 旧音频元数据记录
     * @return 派生文件 ID 到文件实体的映射
     */
    private Map<Long, BlogFile> loadDerived(BlogAudioMetadata old) {
        return references.loadFiles(derivedIds(old));
    }

    /**
     * 提取音频元数据中记录的封面与歌词派生文件 ID 集合
     *
     * @param old 音频元数据记录
     * @return 有序派生文件 ID 集合
     */
    private Set<Long> derivedIds(BlogAudioMetadata old) {
        if (old == null) {
            return Set.of();
        }
        Set<Long> ids = new TreeSet<>();
        if (old.getCoverFileId() != null) {
            ids.add(old.getCoverFileId());
        }
        if (old.getLyricFileId() != null) {
            ids.add(old.getLyricFileId());
        }
        return ids;
    }

    /**
     * 回收失去音频元数据引用的旧派生文件
     * 先检查全站所有业务引用，仍被曲目等资源引用的文件必须保留；无引用文件则登记待删除并安排提交后清理对象
     *
     * @param records 待检查回收的旧派生文件映射
     */
    private void recycleDerived(Map<Long, BlogFile> records) {
        for (BlogFile file : records.values()) {
            if (!fileMapper.hasReference(file.getFileId())) {
                fileMapper.addPendingDeletion(file);
                fileMapper.deleteScoped(file.getFileId(), file.getUploaderId());
                deleteAfterCommit(file, true);
            }
        }
    }

    /**
     * 读取后台原文件内容流
     * 不依赖任何文章关系，先在短只读事务内校验会话、文件查询权限与归属范围，释放数据库连接后再流式打开存储
     *
     * @param id 文件 ID
     * @return 可流式读取的文件内容描述符
     */
    @Override
    public FileContent original(long id) {
        BlogFile file = readOnly(() -> {
            Long scope = ownerScope("blog:file:query");
            return requireFile(fileMapper.scopedFile(id, scope));
        });
        return content(file);
    }

    /**
     * 读取公开展示图片内容流
     * 仅允许读取公开上传的图片，响应使用固定安全文件名隐藏原始文件名，在只读事务外流式打开存储
     *
     * @param id 图片文件 ID
     * @return 公开展示图片内容描述符
     */
    @Override
    public FileContent displayImage(long id) {
        // 1. 在短只读事务内查询文件记录，并确认其为公开展示图片
        BlogFile file = readOnly(() -> requireFile(fileMapper.scopedFile(id, null)));
        if (!fileStorageUtils.isPublicImage(file)) {
            throw missing();
        }

        // 2. 按 MIME 类型映射固定下载文件名，在事务外流式打开存储对象
        String name = switch (file.getMimeType()) {
            case "image/webp" -> "image.webp";
            case "image/png" -> "image.png";
            default -> "image.jpg";
        };
        return fileStorageUtils.open(file, name);
    }

    /**
     * 删除无人引用的文件并安排事务提交后清理底层存储对象
     * 若文件主记录已被删除但上次存储对象清理失败，支持按同一文件 ID 走待删除队列重试
     *
     * @param id 待删除的文件 ID
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.DELETE, target = "blog:file", permission = "blog:file:delete", targetIdArgument = 0)
    public void delete(long id) {
        // 1. 校验删除权限范围，优先查主记录，主记录已删时回退查待删除队列以支持失败重试
        Long scope = ownerScope("blog:file:delete");
        BlogFile row = fileMapper.scopedFile(id, scope);
        boolean retry = row == null;
        if (retry) {
            row = requireFile(fileMapper.pendingDeletion(id, scope));
        }

        // 2. 无论首次删除还是重试均须确认无业务引用；重试模式直接注册提交后对象删除即可返回
        if (fileMapper.hasReference(id)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE,
                    MessageConstant.FILE_IN_USE);
        }
        if (retry) {
            deleteAfterCommit(row, false);
            return;
        }

        // 3. 若删除的是歌曲文件，先清理音频元数据与引用关系，并回收无引用的派生封面和歌词
        if ("SONG".equals(row.getUploadUsage())) {
            Map<Long, BlogFile> records = loadDerived(metadataMapper.selectById(id));
            metadataMapper.deleteById(id);
            references.clear(FileUrlUtils.AUDIO_METADATA, id);
            recycleDerived(records);
        }

        // 4. 登记待删除队列并删除文件主记录，注册事务提交后再物理删除底层存储对象
        fileMapper.addPendingDeletion(row);
        if (fileMapper.deleteScoped(id, scope) != 1) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.FILE_NOT_FOUND);
        }
        deleteAfterCommit(row, false);
    }

    /**
     * 注册事务提交后的底层存储对象清理回调
     * 对象删除成功后通过独立新事务移除待删除队列；删除失败时保留待删除记录供后续按同一文件 ID 重试
     *
     * @param file 待清理存储对象的文件记录
     * @param derived 是否为重解析/删除歌曲时附带回收的派生文件
     */
    private void deleteAfterCommit(BlogFile file, boolean derived) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

            /**
             * 在数据库事务提交后先删除底层存储对象，成功后再开启独立事务清除待删除记录
             */
            @Override
            public void afterCommit() {
                try {
                    // 1. 删除底层本地或对象存储中的物理文件
                    fileStorageUtils.delete(file);

                    // 2. 开启 REQUIRES_NEW 独立事务移除待删除队列记录
                    TransactionTemplate cleanup = new TransactionTemplate(transactionManager);
                    cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    cleanup.executeWithoutResult(status -> fileMapper.removePendingDeletion(file.getFileId()));
                } catch (RuntimeException failure) {
                    if (!derived) {
                        throw failure;
                    }
                    // 3. 音频缓存已提交，旧派生对象清理失败仅记录告警并保留待删除记录，不能反向影响新对象
                    log.warn("派生文件等待重新清理，文件id={}，原因={}", file.getFileId(), failure.getClass().getName());
                }
            }
        });
    }

    /**
     * 读取文章附件内容流
     * 在短只读事务内校验公开可见性，或按后台权限分别校验文件、文章与引用关系，释放数据库连接后再流式打开存储
     *
     * @param articleId 所属文章 ID
     * @param fileId 附件文件 ID
     * @param admin 是否为后台管理预览请求
     * @return 可流式读取的附件内容描述符
     */
    @Override
    public FileContent attachment(long articleId, long fileId, boolean admin) {
        // 1. 在短只读事务内核对文章、文件权限范围及两者之间的附件引用关系
        BlogFile file = readOnly(() -> {
            if (!admin) {
                return requireFile(fileMapper.publicAttachment(articleId, fileId, LocalDateTime.now(ZoneOffset.UTC)));
            }
            Long scope = ownerScope("blog:file:query");
            BlogFile candidate = requireFile(fileMapper.scopedFile(fileId, scope));
            ArticleRow article = articleMapper.scoped(articleId, ownerScope("blog:article:query"));
            if (article == null) {
                throw missing();
            }
            if (!fileMapper.hasArticleFileReference(articleId, fileId)) {
                throw missing();
            }
            return candidate;
        });

        // 2. 释放数据库连接后再流式打开底层存储对象
        return content(file);
    }

    /**
     * 读取公开音乐关联的媒体附件内容流
     * 在短只读事务内确认存在公开曲目引用后，于事务外按需重定向或流式打开存储对象
     *
     * @param fileId 音乐附件文件 ID
     * @param allowRedirect 是否允许在支持时返回公开重定向访问方式
     * @return 音乐附件内容描述符
     */
    @Override
    public FileContent musicAttachment(long fileId, boolean allowRedirect) {
        // 1. 在短只读事务内确认该文件已被公开曲目引用
        BlogFile file = readOnly(() -> requireFile(musicMapper.publicFile(fileId)));

        // 2. 事务外按调用模式选择公开重定向或服务端流式读取
        return allowRedirect ? fileStorageUtils.openPublicMusic(file) : content(file);
    }

    /**
     * 将输入流限量复制到本地临时文件
     * 上传时校验不超过上限且非空，重解析时额外要求实际字节数与登记大小严格一致
     *
     * @param input 源输入流（方法内自动关闭）
     * @param temporary 目标本地临时文件路径
     * @param limit 允许的最大字节数（或精确预期字节数）
     * @param exact 是否要求字节数与 limit 严格相等
     * @return 实际写入临时文件的字节总数
     */
    private long copyBounded(InputStream input, Path temporary, long limit, boolean exact) throws IOException {
        // 1. 分块流式复制并实时检查累计大小，超过限制立即中断
        byte[] buffer = new byte[8192];
        long total = 0;
        try (input; OutputStream output = Files.newOutputStream(temporary)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw exact ? unavailable() : tooLarge();
                }
                output.write(buffer, 0, read);
            }
        }

        // 2. 校验严格等长约束以及文件非空约束
        if (exact && total != limit) {
            throw unavailable();
        }
        if (total == 0) {
            throw fileUploadUtils.invalid();
        }
        return total;
    }

    /**
     * 解析指定权限对应的数据归属范围
     * 权限范围为 ALL 时返回 null（不限上传者），为 SELF 时返回当前登录用户 ID
     *
     * @param permission 权限编码
     * @return 允许访问的上传者 ID 限制，ALL 范围返回 null
     */
    private Long ownerScope(String permission) {
        String scope = adminGuard.requireScope(permission);
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionUtils.currentUserId();
    }

    /**
     * 将文件实体转换为接口响应视图，补充存储文件名、CDN 地址与预览地址
     *
     * @param row 文件数据库实体
     * @return 文件响应视图
     */
    private FileVO view(BlogFile row) {
        String objectKey = row.getObjectKey();
        String storedName = objectKey.substring(objectKey.lastIndexOf('/') + 1);
        return FileVO.builder()
                .fileId(row.getFileId())
                .uploaderId(row.getUploaderId())
                .originalName(row.getOriginalName())
                .storedName(storedName)
                .mimeType(row.getMimeType())
                .sizeBytes(row.getSizeBytes())
                .storageType(row.getStorageType())
                .createTime(row.getCreateTime())
                .url(fileStorageUtils.cdnUrl(row))
                .previewUrl("/api/v1/admin/files/" + row.getFileId() + "/content")
                .publicImage(fileStorageUtils.isPublicImage(row))
                .usage(row.getUploadUsage())
                .build();
    }

    /**
     * 校验文件记录是否存在，调用前须先完成权限和归属范围过滤
     * 文件不存在或超出权限范围时统一返回 404，避免暴露私密资源状态
     *
     * @param row 查询到的文件记录
     * @return 非空的文件实体
     */
    private BlogFile requireFile(BlogFile row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 在短只读事务内执行权限与引用校验
     * 事务提交并释放数据库连接后，再由调用方在事务外流式打开底层存储
     *
     * @param action 需在只读事务内执行的查询逻辑
     * @return 查询结果
     */
    private <T> T readOnly(Supplier<T> action) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(status -> action.get());
    }

    /**
     * 在事务外按原始文件名流式打开存储文件
     *
     * @param row 文件记录
     * @return 本地路径或远端输入流对应的文件内容描述符
     */
    private FileContent content(BlogFile row) {
        return fileStorageUtils.open(row, row.getOriginalName());
    }

    /**
     * 构造文件超过大小上限的业务异常
     *
     * @return 413 文件过大业务异常
     */
    private BusinessException tooLarge() {
        return new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCodeConstant.PAYLOAD_TOO_LARGE,
                MessageConstant.FILE_TOO_LARGE);
    }

    /**
     * 构造统一的文件或引用不存在业务异常，避免泄露私密文件状态
     *
     * @return 404 文件或引用不存在业务异常
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                MessageConstant.FILE_OR_REFERENCE_NOT_FOUND);
    }

    /**
     * 构造底层文件存储不可用的业务异常
     *
     * @return 503 文件存储不可用业务异常
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.FILE_STORAGE_UNAVAILABLE);
    }

    /**
     * 批量删除文件并返回逐项执行结果
     * 因外部对象存储无法整批回滚，每个文件通过服务代理在独立事务中提交；若中途登录失效或权限被收回则短路余下文件
     *
     * @param ids 待删除的文件 ID 字符串列表
     * @return 按请求顺序汇总的逐项删除结果视图
     */
    @Override
    public BatchFileResultsVO deleteBatch(List<String> ids) {
        // 1. 预先校验批量删除权限，未通过时不处理任何文件
        adminGuard.requireScope("blog:file:delete");
        List<BatchFileResultsVO.Item> results = new ArrayList<>();
        BusinessException stopped = null;

        // 2. 按请求顺序逐个通过代理独立提交删除，分别记录每项成功或失败结果
        for (String value : ids) {
            long id = IdUtils.parse(value);
            // 若前序处理中已触发未登录或权限被收回，余下文件直接沿用同一错误不再重复调用
            if (stopped != null) {
                results.add(new BatchFileResultsVO.Item(id, stopped.getStatus(), stopped.getCode(), stopped.getMessage()));
                continue;
            }
            try {
                fileService.getObject().delete(id);
                results.add(new BatchFileResultsVO.Item(id, 200, ErrorCodeConstant.OK, MessageConstant.SUCCESS));
            } catch (BusinessException error) {
                results.add(new BatchFileResultsVO.Item(id, error.getStatus(), error.getCode(), error.getMessage()));
                if (error.getStatus() == HttpStatus.UNAUTHORIZED.value()
                        || error.getStatus() == HttpStatus.FORBIDDEN.value()) {
                    stopped = error;
                }
            } catch (NotLoginException error) {
                stopped = new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCodeConstant.UNAUTHENTICATED,
                        MessageConstant.LOGIN_REQUIRED);
                results.add(new BatchFileResultsVO.Item(id, 401, stopped.getCode(), stopped.getMessage()));
            } catch (DataAccessException | TransactionException error) {
                results.add(new BatchFileResultsVO.Item(id, 503,
                        ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.FILE_SERVICE_UNAVAILABLE));
            } catch (RuntimeException error) {
                results.add(new BatchFileResultsVO.Item(id, 500,
                        ErrorCodeConstant.INTERNAL_ERROR, MessageConstant.FILE_CLEANUP_FAILED));
            }
        }
        return new BatchFileResultsVO(results);
    }

    /**
     * 校验指定上传用途与文件 MIME 类型是否匹配，未指定用途时返回该类型对应的默认用途
     *
     * @param usage 请求显式指定的上传用途，可为 null
     * @param mimeType 文件规范化后的 MIME 类型
     * @return 校验通过的最终上传用途标识
     */
    private static String resolveUsage(String usage, String mimeType) {
        // 1. 按 MIME 类型推导对应的默认上传用途
        String defaultUsage;
        if (mimeType.startsWith("image/")) {
            defaultUsage = "IMAGE";
        } else if (mimeType.startsWith("audio/")) {
            defaultUsage = "SONG";
        } else if ("text/plain".equals(mimeType) || "application/json".equals(mimeType)) {
            defaultUsage = "LYRIC";
        } else {
            defaultUsage = "ATTACHMENT";
        }

        // 2. 显式指定用途时核对其与默认类型分组是否兼容，不兼容则拒绝上传
        if (usage == null) {
            return defaultUsage;
        }
        boolean allowed = switch (usage) {
            case "ARTICLE_COVER", "ARTICLE_IMAGE", "MUSIC_COVER", "AVATAR", "LINK_AVATAR",
                 "EXPERIENCE_LOGO", "ICON" -> "IMAGE".equals(defaultUsage);
            default -> defaultUsage.equals(usage);
        };
        if (!allowed) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_UPLOAD_USAGE);
        }
        return usage;
    }
}
