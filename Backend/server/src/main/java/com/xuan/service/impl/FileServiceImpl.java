package com.xuan.service.impl;

import cn.dev33.satoken.exception.NotLoginException;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.RequestMessages;
import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.model.ArticleRow;
import com.xuan.model.FileContent;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.AudioMetadataExtractor.Attachment;
import com.xuan.policy.AudioMetadataExtractor.Extraction;
import com.xuan.policy.AudioMetadataExtractor;
import com.xuan.policy.FileContentPolicy;
import com.xuan.policy.FileUploadUsagePolicy;
import com.xuan.properties.ImageProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.service.IFileService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.store.FileStore;
import com.xuan.utils.FileUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.ImageCompressUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.BatchFileResultVO;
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
import tools.jackson.databind.json.JsonMapper;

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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/**
 * 文件服务实现类，管理上传、下载和删除。
 * 上传先存文件再提交资料，提交失败时清理新文件。删除先锁操作者再锁文件，事务提交后才删除存储对象。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl extends ServiceImpl<FileMapper, BlogFile> implements IFileService {

    private final ObjectProvider<IFileService> fileService;
    private final FileMapper fileMapper;
    private final ArticleMapper articleMapper;
    private final MusicMapper musicMapper;
    private final AdminGuard adminGuard;
    private final SessionManager sessionManager;
    private final FileContentPolicy fileContentPolicy;
    private final FileStore fileStore;
    private final ImageProperties imageProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final PlatformTransactionManager transactionManager;
    private final AudioMetadataExtractor extractor;
    private final AudioMetadataMapper metadataMapper;
    private final FileReferences references;
    private final JsonMapper jsonMapper;

    /**
     * 分页查询文件，在同一个只读事务中查询文件资料和总数，筛选上传者不能扩大查询权限的 SELF 范围。
     *
     * @param query 分页与筛选条件
     * @return 权限范围内的文件页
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
     * 根据 ID 查询文件详情，不返回编辑版本或存储目录。
     *
     * @param id 文件 ID
     * @return 权限范围内的文件资料
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FileVO detail(long id) {
        Long scope = ownerScope("blog:file:query");
        BlogFile file = requireFile(fileMapper.scopedFile(id, scope));
        return view(file);
    }

    /**
     * 上传公开展示图片，复用文件上传校验与事务，成功后拼接公开访问地址返回。
     *
     * @param file 上传图片文件
     * @param usage 使用场景标识
     * @return 公开展示图片访问地址
     */
    @Override
    public URI uploadDisplayImage(MultipartFile file, String usage) {
        URI publicApi = publicSiteProperties.base("api");
        FileVO value = fileService.getObject().upload(file, true, usage);
        return URI.create(publicApi + "/blog/display-images/" + value.getFileId());
    }

    /**
     * 上传文件，在事务外流式写入临时文件、校验内容并上传存储，最后进入短写事务落库；任一步失败清理新文件。
     *
     * @param upload 上传文件
     * @param publicImage 是否作为公开展示图保存
     * @param usage 文件用途
     * @return 已保存的文件资料
     */
    @Override
    public FileVO upload(MultipartFile upload, boolean publicImage, String usage) {
        // 1. 提前检查上传权限、文件名、扩展名及文件大小上限，避免无效大文件占用磁盘与带宽。
        adminGuard.requireScope("blog:file:upload");
        String name = upload.getOriginalFilename();
        name = name == null ? "" : name.replaceAll("[/\\\\\\p{Cc}]", "").strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || upload.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    FileMessages.INVALID_FILENAME_OR_EMPTY_FILE);
        }
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        int limit = FileUtils.maxBytes(extension);
        if (name.lastIndexOf('.') < 0 || limit == 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    FileMessages.UNSUPPORTED_FILE_TYPE);
        }
        String mime = FileUtils.mimeType(extension);
        if (publicImage && !mime.startsWith("image/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    FileMessages.PNG_OR_JPEG_REQUIRED);
        }
        if (upload.getSize() > limit) {
            throw tooLarge();
        }

        // 2. 在事务外限量写入临时文件，按类型检查内容，避免长时间占用数据库连接。
        Path temporary = fileStore.temporary();
        BlogFile row = new BlogFile();
        List<BlogFile> derived = new ArrayList<>();
        boolean committed = false;
        try {
            long sizeBytes = copyBounded(upload.getInputStream(), temporary, limit, false);
            if (mime.startsWith("image/")) {
                BufferedImage image = fileContentPolicy.validateImage(temporary, extension);
                byte[] originalBytes = Files.readAllBytes(temporary);
                byte[] compressed = ImageCompressUtils.compress(originalBytes, image, extension, imageProperties);
                if (imageProperties.isEnabled()) {
                    extension = imageProperties.getOutputFormat().toLowerCase(Locale.ROOT);
                    mime = FileUtils.mimeType(extension);
                }
                if (compressed != originalBytes) {
                    Files.write(temporary, compressed);
                    sizeBytes = compressed.length;
                }
            } else if (mime.startsWith("audio/")) {
                fileContentPolicy.validateAudio(temporary, sizeBytes, extension);
            } else {
                fileContentPolicy.validateLyrics(Files.readAllBytes(temporary), extension);
            }

            // 3. 用当前账号和处理后的文件信息写入存储。
            row.setUploaderId(sessionManager.currentUserId());
            row.setOriginalName(name);
            row.setMimeType(mime);
            row.setUploadUsage(FileUploadUsagePolicy.resolve(usage, mime));
            row.setSizeBytes(BigInteger.valueOf(sizeBytes));
            BlogAudioMetadata metadata = null;
            if ("SONG".equals(row.getUploadUsage())) {
                metadata = extractAndStore(temporary, extension, row.getUploaderId(), derived);
            }
            fileStore.store(temporary, extension, row, publicImage);

            // 4. 通过代理进入短事务，复核权限并保存文件资料和成功日志。
            FileVO result = fileService.getObject().commitUpload(upload, row, metadata, derived);
            committed = true;
            return result;
        } catch (IOException exception) {
            throw unavailable();
        } finally {
            // 5. 始终清理临时文件，事务未成功提交时还要清理新上传的对象。
            cleanupUpload(temporary, row, derived, committed);
        }
    }

    /**
     * 在短写事务内锁住操作者、复核上传权限并保存文件元数据，同时由切面记录操作审计日志。
     *
     * @param upload 供操作审计切面提取原文件名、类型和大小
     * @param row 已写入存储的文件资料
     * @param metadata 音频解析结果
     * @param derived 已保存的派生文件
     * @return 入库后的文件资料
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPLOAD, target = "blog:file", permission = "blog:file:upload")
    public FileVO commitUpload(MultipartFile upload, BlogFile row, BlogAudioMetadata metadata,
            List<BlogFile> derived) {
        // 1. 存储操作可能耗时，锁住操作者后复核原会话和上传权限。
        adminGuard.lockActorAndRequireScope("blog:file:upload");

        // 2. 保存文件资料并回查，成功日志写入失败时一并回滚。
        fileMapper.insert(row);
        if (metadata != null) {
            insertMetadata(row.getFileId(), metadata, derived);
        }
        BlogFile created = fileMapper.selectById(row.getFileId());
        return view(created);
    }

    /** 上传和重解析共用同一个处理流程，存储错误必须让调用方清理本次写入。 */
    private BlogAudioMetadata extractAndStore(Path path, String extension, long uploader,
            List<BlogFile> derived) throws IOException {
        Extraction result = extractor.extract(path, extension);
        storeAttachment(result.cover(), "MUSIC_COVER", uploader, derived);
        storeAttachment(result.lyric(), "LYRIC", uploader, derived);
        return result.metadata();
    }

    /** 派生文件使用原上传者和私有目录，不使用标签中的文件名。 */
    private void storeAttachment(Attachment attachment, String usage, long uploader,
            List<BlogFile> derived) throws IOException {
        if (attachment == null) {
            return;
        }
        // 1. 按提取出的附件信息创建文件记录
        String extension = attachment.extension();
        BlogFile file = BlogFile.builder()
                .uploaderId(uploader)
                .originalName(("LYRIC".equals(usage) ? "lyrics." : "cover.") + extension)
                .uploadUsage(usage)
                .mimeType(FileUtils.mimeType(extension))
                .sizeBytes(BigInteger.valueOf(attachment.bytes().length))
                .build();
        // 2. 通过临时文件入库，结束后清理临时文件
        Path temporary = fileStore.temporary();
        try {
            Files.write(temporary, attachment.bytes());
            derived.add(file);
            fileStore.store(temporary, extension, file, false);
        } finally {
            fileStore.cleanup(temporary, null);
        }
    }

    /** 原文件先入库，保证派生文件 ID 更大，后续按相同顺序加锁。 */
    private void insertMetadata(long id, BlogAudioMetadata metadata, List<BlogFile> derived) {
        // 1. 关联原音频和本次生成的附件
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
        // 2. 保存元数据并同步文件引用
        metadataMapper.insert(metadata);
        references.replace(FileReferences.AUDIO_METADATA, id, ids);
    }

    /**
     * 读取同一快照下的文件和缓存，查询不会生成派生文件。
     *
     * @param id 文件 ID
     * @return 音频解析结果及缓存版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<AudioMetadataVO> audioMetadata(long id) {
        requireAudio(id, ownerScope("blog:file:query"));
        return metadataVersion(id, metadataMapper.selectById(id));
    }

    /** 重新解析要求查询和上传权限，任一范围为 SELF 时仅允许操作本人文件。 */
    private BlogFile requireReparse(long id, String queryScope) {
        String uploadScope = adminGuard.requireScope("blog:file:upload");
        boolean all = AuthConstant.SCOPE_ALL.equals(queryScope) && AuthConstant.SCOPE_ALL.equals(uploadScope);
        return requireAudio(id, all ? null : sessionManager.currentUserId());
    }

    /** 在上传者范围内确认文件存在且用途为歌曲。 */
    private BlogFile requireAudio(long id, Long scope) {
        BlogFile row = requireFile(fileMapper.scopedFile(id, scope));
        if (!"SONG".equals(row.getUploadUsage()) || !row.getMimeType().startsWith("audio/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                    FileMessages.INVALID_UPLOAD_USAGE);
        }
        return row;
    }

    /** 排除时间和展示地址，缓存缺失与解析为空分别计算版本。 */
    private ResourceVersion<AudioMetadataVO> metadataVersion(long id, BlogAudioMetadata metadata) {
        AudioMetadataVO value = AudioMetadataVO.from(id, metadata);
        List<Object> fields = Arrays.asList(id, metadata != null, value.parseStatus(), value.parserVersion(),
                value.errorCode(), value.title(), value.artist(), value.album(), value.durationMs(),
                value.coverFileId(), value.lyricFileId(), value.lyricType());
        String revision = RevisionUtils.formatDigest(jsonMapper.writeValueAsString(fields));
        return new ResourceVersion<>(value, revision);
    }

    /**
     * 在事务外限量复制并重新解析，版本冲突或提交失败时仅清理新对象。
     *
     * @param id 文件 ID
     * @param revision 客户端持有的音频缓存版本
     * @return 重新解析后的音频资料及版本
     */
    @Override
    public ResourceVersion<AudioMetadataVO> reparse(long id, String revision) {
        // 1. 提前拒绝无权或已经过期的请求，避免无效下载。
        BlogFile audio = readOnly(() -> {
            BlogFile row = requireReparse(id, adminGuard.requireScope("blog:file:query"));
            RevisionUtils.check(metadataVersion(id, metadataMapper.selectById(id)).getRevision(), revision);
            return row;
        });
        FileContent source = content(audio);
        String key = audio.getObjectKey();
        String extension = key.substring(key.lastIndexOf('.') + 1);
        Path temporary = fileStore.temporary();
        List<BlogFile> derived = new ArrayList<>();
        boolean committed = false;
        try {
            // 2. 本地和 OSS 均按原记录限长，截断或多出字节都不能发布新缓存。
            InputStream input = source.getLocalPath() == null
                    ? source.getOpenStream().get() : Files.newInputStream(source.getLocalPath());
            copyBounded(input, temporary, source.getSizeBytes(), true);

            // 3. 解析完成后才通过代理进入写事务。
            BlogAudioMetadata metadata = extractAndStore(temporary, extension, audio.getUploaderId(), derived);
            ResourceVersion<AudioMetadataVO> result = fileService.getObject()
                    .commitReparse(id, revision, metadata, derived);
            committed = true;
            return result;
        } catch (IOException failure) {
            throw unavailable();
        } finally {
            cleanupUpload(temporary, null, derived, committed);
        }
    }

    /** 临时文件始终清理，只有提交失败时才补偿删除本次上传的原件和派生文件。 */
    private void cleanupUpload(Path temporary, BlogFile original, List<BlogFile> derived, boolean committed) {
        fileStore.cleanup(temporary, committed ? null : original);
        if (!committed) {
            derived.forEach(file -> fileStore.cleanup(null, file));
        }
    }

    /**
     * 只替换文件缓存和引用，不修改任何曲目。
     *
     * @param id 文件 ID
     * @param revision 客户端持有的音频缓存版本
     * @param metadata 音频解析结果
     * @param derived 已保存的派生文件
     * @return 更新后的音频资料及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:file", permission = "blog:file:upload",
            targetIdArgument = 0)
    public ResourceVersion<AudioMetadataVO> commitReparse(long id, String revision,
            BlogAudioMetadata metadata, List<BlogFile> derived) {
        // 1. 与删除共用原文件锁，等派生文件锁后再检查两项权限和版本。
        String queryScope = adminGuard.lockActorAndRequireScope("blog:file:query");
        requireReparse(id, queryScope);
        fileMapper.lockFile(id);
        BlogAudioMetadata old = metadataMapper.selectById(id);
        Map<Long, BlogFile> locked = lockDerived(old);
        requireReparse(id, adminGuard.requireScope("blog:file:query"));
        RevisionUtils.check(metadataVersion(id, old).getRevision(), revision);

        // 2. 整行替换以清空失效字段，失败时由事务恢复旧引用。
        metadataMapper.deleteById(id);
        insertMetadata(id, metadata, derived);
        recycleDerived(locked);
        return metadataVersion(id, metadataMapper.selectById(id));
    }

    /** 原文件已锁定，按 ID 升序锁定旧封面和歌词。 */
    private Map<Long, BlogFile> lockDerived(BlogAudioMetadata old) {
        if (old == null) {
            return Map.of();
        }
        // 1. 汇集原封面和歌词编号
        Set<Long> ids = new TreeSet<>();
        if (old.getCoverFileId() != null) {
            ids.add(old.getCoverFileId());
        }
        if (old.getLyricFileId() != null) {
            ids.add(old.getLyricFileId());
        }
        // 2. 按编号顺序锁定派生文件
        return references.lockFiles(ids);
    }

    /** 释放缓存引用后再查所有来源，仍被曲目等使用的文件必须保留。 */
    private void recycleDerived(Map<Long, BlogFile> locked) {
        for (BlogFile file : locked.values()) {
            if (!fileMapper.hasReference(file.getFileId())) {
                fileMapper.addPendingDeletion(file);
                fileMapper.deleteScoped(file.getFileId(), file.getUploaderId());
                deleteAfterCommit(file, true);
            }
        }
    }

    /**
     * 原文件读取不依赖任何文章，在短只读事务内检查原 Token、权限和上传者范围，释放连接后再流式打开存储。
     *
     * @param id 文件 ID
     * @return 原文件的读取信息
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
     * 只读取专门公开上传的图片，使用固定文件名避免公开原始文件名，在只读事务外流式打开存储。
     *
     * @param id 文件 ID
     * @return 公开展示图的读取信息
     */
    @Override
    public FileContent displayImage(long id) {
        // 1. 确认文件允许公开展示
        BlogFile file = readOnly(() -> requireFile(fileMapper.scopedFile(id, null)));
        if (!fileStore.isPublicImage(file)) {
            throw missing();
        }
        // 2. 按文件类型生成展示名称
        String name = switch (file.getMimeType()) {
            case "image/webp" -> "image.webp";
            case "image/png" -> "image.png";
            default -> "image.jpg";
        };
        return fileStore.open(file, name);
    }

    /**
     * 删除无人引用的文件。事务提交前保存待清理信息，提交后删除存储对象。
     *
     * @param id 文件 ID
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.DELETE, target = "blog:file", permission = "blog:file:delete", targetIdArgument = 0)
    public void delete(long id) {
        // 1. 先锁操作者再锁文件，等锁后重新检查删除权限和上传者范围。
        adminGuard.lockActorAndRequireScope("blog:file:delete");
        fileMapper.lockFile(id);
        Long scope = ownerScope("blog:file:delete");

        // 2. 文件记录已删除时，在同一权限范围内查找待清理记录。
        BlogFile row = fileMapper.scopedFile(id, scope);
        boolean retry = row == null;
        if (retry) {
            row = requireFile(fileMapper.pendingDeletion(id, scope));
        }

        // 3. 首次删除和重试都要确认没有引用，重试只需安排提交后的清理。
        if (fileMapper.hasReference(id)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.RESOURCE_IN_USE,
                    FileMessages.FILE_IN_USE);
        }
        if (retry) {
            deleteAfterCommit(row, false);
            return;
        }

        if ("SONG".equals(row.getUploadUsage())) {
            Map<Long, BlogFile> locked = lockDerived(metadataMapper.selectById(id));
            metadataMapper.deleteById(id);
            references.clear(FileReferences.AUDIO_METADATA, id);
            recycleDerived(locked);
        }

        // 4. 再次确认范围，登记待清理记录后删除文件资料，提交后才删除对象。
        scope = ownerScope("blog:file:delete");
        requireFile(fileMapper.scopedFile(id, scope));
        fileMapper.addPendingDeletion(row);
        fileMapper.deleteScoped(id, scope);
        deleteAfterCommit(row, false);
    }

    /** 提交后删除对象，失败时保留待删除记录，允许按同一文件 ID 重试。 */
    private void deleteAfterCommit(BlogFile file, boolean derived) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /** 先删除存储对象，成功后用独立事务清理待删除记录。 */
            @Override
            public void afterCommit() {
                try {
                    // 1. 先删除存储对象
                    fileStore.delete(file);
                    // 2. 另开事务清理已删除对象的记录
                    TransactionTemplate cleanup = new TransactionTemplate(transactionManager);
                    cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    cleanup.executeWithoutResult(status -> fileMapper.removePendingDeletion(file.getFileId()));
                } catch (RuntimeException failure) {
                    if (!derived) {
                        throw failure;
                    }
                    // 缓存已提交，旧对象清理失败只能保留待删除记录，不能再补偿删除新对象。
                    log.warn("派生文件等待重新清理，文件id={}，原因={}", file.getFileId(), failure.getClass().getName());
                }
            }
        });
    }

    /**
     * 读取文章附件，在短只读事务内检查公开状态或文章、文件权限范围及引用表记录，释放连接后再流式打开存储。
     *
     * @param articleId 文章 ID
     * @param fileId 文件 ID
     * @param admin 是否按后台文章和文件查询权限读取
     * @return 文章附件的读取信息
     */
    @Override
    public FileContent attachment(long articleId, long fileId, boolean admin) {
        // 1. 在只读事务内核对文件、文章和附件关联。
        BlogFile file = readOnly(() -> {
            Long scope = admin ? ownerScope("blog:file:query") : null;
            BlogFile candidate = requireFile(fileMapper.scopedFile(fileId, scope));
            ArticleRow article = admin ? articleMapper.scoped(articleId, ownerScope("blog:article:query"), false)
                    : articleMapper.publicById(articleId, LocalDateTime.now(ZoneOffset.UTC));
            if (article == null) {
                throw missing();
            }
            if (!fileMapper.hasArticleFileReference(articleId, fileId)) {
                throw missing();
            }
            return candidate;
        });

        // 2. 释放数据库连接后再打开存储对象。
        return content(file);
    }

    /**
     * 读取音乐附件，确认有公开曲目引用后在事务外打开文件。
     *
     * @param fileId 文件 ID
     * @param allowRedirect 是否允许音频重定向
     * @return 音乐附件的读取信息或跳转地址
     */
    @Override
    public FileContent musicAttachment(long fileId, boolean allowRedirect) {
        // 1. 在只读事务内确认音乐附件可访问
        BlogFile file = readOnly(() -> {
            BlogFile candidate = requireFile(fileMapper.scopedFile(fileId, null));
            if (!musicMapper.hasPublicFileReference(fileId)) {
                throw missing();
            }
            return candidate;
        });
        // 2. 根据调用方要求选择跳转或直接读取
        return allowRedirect ? fileStore.openPublicMusic(file) : content(file);
    }

    /**
     * 限量复制到临时文件，重解析时还需与存储记录的字节数完全一致。
     */
    private long copyBounded(InputStream input, Path temporary, long limit, boolean exact) throws IOException {
        // 1. 边复制边检查累计大小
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
        // 2. 按需核对精确长度并拒绝空文件
        if (exact && total != limit) {
            throw unavailable();
        }
        if (total == 0) {
            throw fileContentPolicy.invalid();
        }
        return total;
    }

    /**
     * 文件和文章分别鉴权，ALL 不限归属，SELF 仅允许当前账号。
     */
    private Long ownerScope(String permission) {
        String scope = adminGuard.requireScope(permission);
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionManager.currentUserId();
    }

    /**
     * 整理文件响应，返回上传时保存的用途。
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
                .previewUrl("/api/v1/admin/files/" + row.getFileId() + "/content")
                .publicImage(fileStore.isPublicImage(row))
                .usage(row.getUploadUsage())
                .build();
    }

    /**
     * 检查文件是否存在，先校验权限和范围；文件不存在或无权访问时都返回 404。
     */
    private BlogFile requireFile(BlogFile row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /**
     * 在短只读事务内执行权限与引用校验，提交释放数据库连接后再流式打开存储。
     */
    private <T> T readOnly(Supplier<T> action) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template.execute(status -> action.get());
    }

    /**
     * 在事务外流式打开存储文件，返回本地路径或远端输入流描述。
     */
    private FileContent content(BlogFile row) {
        return fileStore.open(row, row.getOriginalName());
    }

    /**
     * 返回文件超过对应类型大小限制的错误。
     */
    private BusinessException tooLarge() {
        return new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCode.PAYLOAD_TOO_LARGE,
                FileMessages.FILE_TOO_LARGE);
    }

    /**
     * 统一返回文件或引用不存在，避免透露私密资源状态。
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND,
                FileMessages.FILE_OR_REFERENCE_NOT_FOUND);
    }

    /**
     * 返回文件存储不可用的错误。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE,
                FileMessages.FILE_STORAGE_UNAVAILABLE);
    }

    /**
     * 批量删除文件，存储无法整批回滚，每个文件通过服务代理单独提交，并返回实际结果。
     *
     * @param ids 文件 ID 列表
     * @return 按输入顺序排列的逐文件删除结果
     */
    @Override
    public BatchFileResultsVO deleteBatch(List<String> ids) {
        // 1. 先确认批量删除权限，未通过时不处理任何文件。
        adminGuard.requireScope("blog:file:delete");
        List<BatchFileResultVO> results = new ArrayList<>();
        BusinessException stopped = null;

        // 2. 按请求顺序独立提交，单个文件失败时保留其错误信息。
        for (String value : ids) {
            long id = IdUtils.parse(value);
            // 登录失效或权限被收回后，余下文件沿用同一错误，不再调用删除服务。
            if (stopped != null) {
                results.add(deleteResult(id, stopped.getStatus(), stopped.getCode(), stopped.getMessage()));
                continue;
            }
            try {
                fileService.getObject().delete(id);
                results.add(deleteResult(id, 200, ErrorCode.OK, RequestMessages.SUCCESS));
            } catch (BusinessException error) {
                results.add(deleteResult(id, error.getStatus(), error.getCode(), error.getMessage()));
                if (error.getStatus() == HttpStatus.UNAUTHORIZED.value()
                        || error.getStatus() == HttpStatus.FORBIDDEN.value()) {
                    stopped = error;
                }
            } catch (NotLoginException error) {
                stopped = new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCode.UNAUTHENTICATED,
                        AuthMessages.LOGIN_REQUIRED);
                results.add(deleteResult(id, 401, stopped.getCode(), stopped.getMessage()));
            } catch (DataAccessException | TransactionException error) {
                results.add(deleteResult(id, 503, ErrorCode.SERVICE_UNAVAILABLE, FileMessages.FILE_SERVICE_UNAVAILABLE));
            } catch (RuntimeException error) {
                results.add(deleteResult(id, 500, ErrorCode.INTERNAL_ERROR, FileMessages.FILE_CLEANUP_FAILED));
            }
        }
        return BatchFileResultsVO.builder().results(results).build();
    }

    /** 每个文件独立返回处理状态，保留失败时的业务错误码和提示。 */
    private BatchFileResultVO deleteResult(long id, int status, String code, String message) {
        return BatchFileResultVO.builder()
                .id(id)
                .httpStatus(status)
                .code(code)
                .msg(message)
                .build();
    }
}
