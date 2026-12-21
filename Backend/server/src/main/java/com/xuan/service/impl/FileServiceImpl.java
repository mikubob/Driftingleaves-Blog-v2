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

/** 文件服务实现类，管理上传、下载和删除。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl implements IFileService {

    private final ObjectProvider<IFileService> fileService;
    private final FileMapper fileMapper;
    private final ArticleMapper articleMapper;
    private final MusicMapper musicMapper;
    private final AdminGuard adminGuard;
    private final SessionUtils sessionUtils;
    private final FileUploadUtils fileUploadUtils;
    private final FileStorageUtils fileStorageUtils;
    private final ImageProperties imageProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final PlatformTransactionManager transactionManager;
    private final AudioMetadataUtils extractor;
    private final AudioMetadataMapper metadataMapper;
    private final FileUrlUtils references;

    /** 分页查询文件，在同一个只读事务中查询文件资料和总数，筛选上传者不能扩大查询权限的 SELF 范围。 */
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

    /** 根据 ID 查询文件详情和可用的 CDN 地址。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FileVO detail(long id) {
        Long scope = ownerScope("blog:file:query");
        BlogFile file = requireFile(fileMapper.scopedFile(id, scope));
        return view(file);
    }

    /** 上传公开展示图片，复用文件上传校验与事务，成功后拼接公开访问地址返回。 */
    @Override
    public URI uploadDisplayImage(MultipartFile file, String usage) {
        FileVO value = fileService.getObject().upload(file, true, usage);
        if (value.getUrl() != null) {
            return URI.create(value.getUrl());
        }
        return URI.create(publicSiteProperties.base("api") + "/blog/display-images/" + value.getFileId());
    }

    /** 上传文件，在事务外流式写入临时文件、校验内容并上传存储，最后进入短写事务落库；任一步失败清理新文件。 */
    @Override
    public FileVO upload(MultipartFile upload, boolean publicImage, String usage) {
        // 提前检查上传权限、文件名、扩展名及文件大小上限，避免无效大文件占用磁盘与带宽。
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

            // 用当前账号和处理后的文件信息写入存储。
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

            // 通过代理进入短事务，复核权限并保存文件资料和成功日志。
            FileVO result = fileService.getObject().commitUpload(upload, row, metadata, derived);
            committed = true;
            return result;
        } catch (IOException exception) {
            throw unavailable();
        } finally {
            // 始终清理临时文件，事务未成功提交时还要清理新上传的对象。
            cleanupUpload(temporary, row, derived, committed);
        }
    }

    /** 在短写事务内检查上传权限并保存文件元数据，同时由切面记录操作审计日志。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPLOAD, target = "blog:file", permission = "blog:file:upload")
    public FileVO commitUpload(MultipartFile upload, BlogFile row, BlogAudioMetadata metadata,
            List<BlogFile> derived) {
        adminGuard.requireScope("blog:file:upload");

        // 保存文件资料并回查，成功日志写入失败时一并回滚。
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
        String extension = attachment.extension();
        BlogFile file = BlogFile.builder()
                .uploaderId(uploader)
                .originalName(("LYRIC".equals(usage) ? "lyrics." : "cover.") + extension)
                .uploadUsage(usage)
                .mimeType(FileUtils.mimeType(extension))
                .sizeBytes(BigInteger.valueOf(attachment.bytes().length))
                .build();
        // 通过临时文件入库，结束后清理临时文件
        Path temporary = fileStorageUtils.temporary();
        try {
            Files.write(temporary, attachment.bytes());
            derived.add(file);
            fileStorageUtils.store(temporary, extension, file, false);
        } finally {
            fileStorageUtils.cleanup(temporary, null);
        }
    }

    /** 原文件先入库，保证派生文件 ID 更大。 */
    private void insertMetadata(long id, BlogAudioMetadata metadata, List<BlogFile> derived) {
        // 关联原音频和本次生成的附件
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
        metadataMapper.insert(metadata);
        references.replace(FileUrlUtils.AUDIO_METADATA, id, ids);
    }

    /** 读取同一快照下的文件和缓存，查询不会生成派生文件。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AudioMetadataVO audioMetadata(long id) {
        requireAudio(id, ownerScope("blog:file:query"));
        return metadataView(id, metadataMapper.selectById(id));
    }

    /** 一次读取派生文件的位置，封面和歌词分别按自己的存储类型生成地址。 */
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

    /** 重新解析要求查询和上传权限，任一范围为 SELF 时仅允许操作本人文件。 */
    private BlogFile requireReparse(long id, String queryScope) {
        String uploadScope = adminGuard.requireScope("blog:file:upload");
        boolean all = AuthConstant.SCOPE_ALL.equals(queryScope) && AuthConstant.SCOPE_ALL.equals(uploadScope);
        return requireAudio(id, all ? null : sessionUtils.currentUserId());
    }

    /** 在上传者范围内确认文件存在且用途为歌曲。 */
    private BlogFile requireAudio(long id, Long scope) {
        BlogFile row = requireFile(fileMapper.scopedFile(id, scope));
        if (!"SONG".equals(row.getUploadUsage()) || !row.getMimeType().startsWith("audio/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                    MessageConstant.INVALID_UPLOAD_USAGE);
        }
        return row;
    }

    /** 在事务外限量复制并重新解析，提交失败时仅清理新对象。 */
    @Override
    public AudioMetadataVO reparse(long id) {
        // 提前拒绝无权的请求，避免无效下载。
        BlogFile audio = readOnly(() -> requireReparse(id, adminGuard.requireScope("blog:file:query")));
        FileContent source = content(audio);
        String key = audio.getObjectKey();
        String extension = key.substring(key.lastIndexOf('.') + 1);
        Path temporary = fileStorageUtils.temporary();
        List<BlogFile> derived = new ArrayList<>();
        boolean committed = false;
        try {
            // 本地和 OSS 均按原记录限长，截断或多出字节都不能发布新缓存。
            InputStream input = source.open();
            copyBounded(input, temporary, source.getSizeBytes(), true);

            BlogAudioMetadata metadata = extractAndStore(temporary, extension, audio.getUploaderId(), derived);
            AudioMetadataVO result = fileService.getObject()
                    .commitReparse(id, metadata, derived);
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
        fileStorageUtils.cleanup(temporary, committed ? null : original);
        if (!committed) {
            derived.forEach(file -> fileStorageUtils.cleanup(null, file));
        }
    }

    /** 只替换文件缓存和引用，不修改任何曲目。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:file", permission = "blog:file:upload",
            targetIdArgument = 0)
    public AudioMetadataVO commitReparse(long id,
            BlogAudioMetadata metadata, List<BlogFile> derived) {
        String queryScope = adminGuard.requireScope("blog:file:query");
        requireReparse(id, queryScope);
        BlogAudioMetadata old = metadataMapper.selectById(id);
        Map<Long, BlogFile> records = loadDerived(old);

        // 整行替换以清空失效字段，失败时由事务恢复旧引用。
        metadataMapper.deleteById(id);
        insertMetadata(id, metadata, derived);
        recycleDerived(records);
        return metadataView(id, metadataMapper.selectById(id));
    }

    /** 查询旧封面和歌词。 */
    private Map<Long, BlogFile> loadDerived(BlogAudioMetadata old) {
        return references.loadFiles(derivedIds(old));
    }

    /** 汇集最近一次解析出的封面和歌词编号。 */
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

    /** 释放缓存引用后再查所有来源，仍被曲目等使用的文件必须保留。 */
    private void recycleDerived(Map<Long, BlogFile> records) {
        for (BlogFile file : records.values()) {
            if (!fileMapper.hasReference(file.getFileId())) {
                fileMapper.addPendingDeletion(file);
                fileMapper.deleteScoped(file.getFileId(), file.getUploaderId());
                deleteAfterCommit(file, true);
            }
        }
    }

    /** 原文件读取不依赖任何文章，在短只读事务内检查原 Token、权限和上传者范围，释放连接后再流式打开存储。 */
    @Override
    public FileContent original(long id) {
        BlogFile file = readOnly(() -> {
            Long scope = ownerScope("blog:file:query");
            return requireFile(fileMapper.scopedFile(id, scope));
        });
        return content(file);
    }

    /** 只读取专门公开上传的图片，使用固定文件名避免公开原始文件名，在只读事务外流式打开存储。 */
    @Override
    public FileContent displayImage(long id) {
        BlogFile file = readOnly(() -> requireFile(fileMapper.scopedFile(id, null)));
        if (!fileStorageUtils.isPublicImage(file)) {
            throw missing();
        }
        String name = switch (file.getMimeType()) {
            case "image/webp" -> "image.webp";
            case "image/png" -> "image.png";
            default -> "image.jpg";
        };
        return fileStorageUtils.open(file, name);
    }

    /** 删除无人引用的文件。事务提交前保存待清理信息，提交后删除存储对象。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.DELETE, target = "blog:file", permission = "blog:file:delete", targetIdArgument = 0)
    public void delete(long id) {
        Long scope = ownerScope("blog:file:delete");

        // 文件记录已删除时，在同一权限范围内查找待清理记录。
        BlogFile row = fileMapper.scopedFile(id, scope);
        boolean retry = row == null;
        if (retry) {
            row = requireFile(fileMapper.pendingDeletion(id, scope));
        }

        // 首次删除和重试都要确认没有引用，重试只需安排提交后的清理。
        if (fileMapper.hasReference(id)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.RESOURCE_IN_USE,
                    MessageConstant.FILE_IN_USE);
        }
        if (retry) {
            deleteAfterCommit(row, false);
            return;
        }

        if ("SONG".equals(row.getUploadUsage())) {
            Map<Long, BlogFile> records = loadDerived(metadataMapper.selectById(id));
            metadataMapper.deleteById(id);
            references.clear(FileUrlUtils.AUDIO_METADATA, id);
            recycleDerived(records);
        }

        // 登记待清理记录后删除文件资料，提交后才删除对象。
        fileMapper.addPendingDeletion(row);
        if (fileMapper.deleteScoped(id, scope) != 1) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.FILE_NOT_FOUND);
        }
        deleteAfterCommit(row, false);
    }

    /** 提交后删除对象，失败时保留待删除记录，允许按同一文件 ID 重试。 */
    private void deleteAfterCommit(BlogFile file, boolean derived) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /** 先删除存储对象，成功后用独立事务清理待删除记录。 */
            @Override
            public void afterCommit() {
                try {
                    // 先删除存储对象
                    fileStorageUtils.delete(file);
                    // 另开事务清理已删除对象的记录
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

    /** 读取文章附件，在短只读事务内检查公开状态或文章、文件权限范围及引用表记录，释放连接后再流式打开存储。 */
    @Override
    public FileContent attachment(long articleId, long fileId, boolean admin) {
        // 在只读事务内核对文件、文章和附件关联。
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

        // 释放数据库连接后再打开存储对象。
        return content(file);
    }

    /** 读取音乐附件，确认有公开曲目引用后在事务外打开文件。 */
    @Override
    public FileContent musicAttachment(long fileId, boolean allowRedirect) {
        // 在只读事务内确认音乐附件可访问
        BlogFile file = readOnly(() -> requireFile(musicMapper.publicFile(fileId)));
        return allowRedirect ? fileStorageUtils.openPublicMusic(file) : content(file);
    }

    /** 限量复制到临时文件，重解析时还需与存储记录的字节数完全一致。 */
    private long copyBounded(InputStream input, Path temporary, long limit, boolean exact) throws IOException {
        // 边复制边检查累计大小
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
        if (exact && total != limit) {
            throw unavailable();
        }
        if (total == 0) {
            throw fileUploadUtils.invalid();
        }
        return total;
    }

    /** 文件和文章分别鉴权，ALL 不限归属，SELF 仅允许当前账号。 */
    private Long ownerScope(String permission) {
        String scope = adminGuard.requireScope(permission);
        return AuthConstant.SCOPE_ALL.equals(scope) ? null : sessionUtils.currentUserId();
    }

    /** 整理文件响应，返回上传时保存的用途。 */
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

    /** 检查文件是否存在，先校验权限和范围；文件不存在或无权访问时都返回 404。 */
    private BlogFile requireFile(BlogFile row) {
        if (row == null) {
            throw missing();
        }
        return row;
    }

    /** 在短只读事务内执行权限与引用校验，提交释放数据库连接后再流式打开存储。 */
    private <T> T readOnly(Supplier<T> action) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        return template.execute(status -> action.get());
    }

    /** 在事务外流式打开存储文件，返回本地路径或远端输入流描述。 */
    private FileContent content(BlogFile row) {
        return fileStorageUtils.open(row, row.getOriginalName());
    }

    /** 返回文件超过对应类型大小限制的错误。 */
    private BusinessException tooLarge() {
        return new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCodeConstant.PAYLOAD_TOO_LARGE,
                MessageConstant.FILE_TOO_LARGE);
    }

    /** 统一返回文件或引用不存在，避免透露私密资源状态。 */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND,
                MessageConstant.FILE_OR_REFERENCE_NOT_FOUND);
    }

    /** 返回文件存储不可用的错误。 */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCodeConstant.SERVICE_UNAVAILABLE,
                MessageConstant.FILE_STORAGE_UNAVAILABLE);
    }

    /** 批量删除文件，存储无法整批回滚，每个文件通过服务代理单独提交，并返回实际结果。 */
    @Override
    public BatchFileResultsVO deleteBatch(List<String> ids) {
        // 先确认批量删除权限，未通过时不处理任何文件。
        adminGuard.requireScope("blog:file:delete");
        List<BatchFileResultsVO.Item> results = new ArrayList<>();
        BusinessException stopped = null;

        // 按请求顺序独立提交，单个文件失败时保留其错误信息。
        for (String value : ids) {
            long id = IdUtils.parse(value);
            // 登录失效或权限被收回后，余下文件沿用同一错误，不再调用删除服务。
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

    /** 校验指定用途是否与文件类型匹配，未指定时返回该类型的默认用途。 */
    private static String resolveUsage(String usage, String mimeType) {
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
        // 显式指定用途时校验与文件类型的匹配性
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
