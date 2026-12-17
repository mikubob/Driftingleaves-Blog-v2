package com.xuan.service.impl;

import cn.dev33.satoken.exception.NotLoginException;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.DataScope;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.PermissionCodes;
import com.xuan.constant.RequestMessages;
import com.xuan.dto.FileQueryDTO;
import com.xuan.entity.BlogFile;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ArticleRow;
import com.xuan.model.FileContent;
import com.xuan.policy.FileContentPolicy;
import com.xuan.policy.FileUploadUsagePolicy;
import com.xuan.properties.ImageProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileStore;
import com.xuan.utils.FileUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.ImageCompressUtils;
import com.xuan.vo.BatchFileResultVO;
import com.xuan.vo.BatchFileResultsVO;
import com.xuan.vo.FileVO;
import lombok.RequiredArgsConstructor;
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
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 文件服务实现类，管理上传、下载和删除。
 * 上传先存文件再提交资料，提交失败时清理新文件。删除先锁操作者再锁文件，事务提交后才删除存储对象。
 */
@Service
@RequiredArgsConstructor
public class FileServiceImpl extends ServiceImpl<FileMapper, BlogFile> implements IFileService {

    private final ObjectProvider<IFileService> fileService;

    private final FileMapper fileMapper;
    private final ArticleMapper articleMapper;
    private final MusicMapper musicMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final FileContentPolicy fileContentPolicy;
    private final FileStore fileStore;
    private final ImageProperties imageProperties;
    private final PublicSiteProperties publicSiteProperties;
    private final PlatformTransactionManager transactionManager;

    /**
     * 分页查询文件，在同一个只读事务中查询文件资料和总数，筛选上传者不能扩大查询权限的 SELF 范围。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<FileVO> listFiles(FileQueryDTO query) {
        Long filter = query.getUploaderId() == null ? null : IdUtils.parse(query.getUploaderId());
        Page<BlogFile> pagination = new Page<>(query.getPage(), query.getPageSize());
        Long scope = requireAdmin("query");
        IPage<BlogFile> files = fileMapper.filePage(pagination, query, scope, filter);
        IPage<FileVO> result = files.convert(this::view);
        return PageResult.from(result);
    }

    /**
     * 根据id查询文件详情，不返回编辑版本或存储目录。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FileVO detail(long id) {
        Long scope = requireAdmin("query");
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
     */
    @Override
    public FileVO upload(MultipartFile upload, boolean publicImage, String usage) {
        // 1. 提前检查上传权限、文件名、扩展名及文件大小上限，避免无效大文件占用磁盘与带宽。
        requireAdmin("upload");
        String name = upload.getOriginalFilename();
        name = name == null ? "" : name.replaceAll("[/\\\\\\p{Cc}]", "").strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || upload.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.INVALID_FILENAME_OR_EMPTY_FILE);
        }
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        int limit = FileUtils.maxBytes(extension);
        if (name.lastIndexOf('.') < 0 || limit == 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.UNSUPPORTED_FILE_TYPE);
        }
        String mime = FileUtils.mimeType(extension);
        if (publicImage && !mime.startsWith("image/")) {
            throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.PNG_OR_JPEG_REQUIRED);
        }
        if (upload.getSize() > limit) {
            throw tooLarge();
        }

        // 2. 在事务外限量写入临时文件，按类型检查内容，避免长时间占用数据库连接。
        Path temporary = fileStore.temporary();
        BlogFile row = new BlogFile();
        boolean committed = false;
        try {
            long sizeBytes = copyBounded(upload, temporary, limit);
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
            fileStore.store(temporary, extension, row, publicImage);

            // 4. 通过代理进入短事务，复核权限并保存文件资料和成功日志。
            FileVO result = fileService.getObject().commitUpload(upload, row);
            committed = true;
            return result;
        } catch (IOException exception) {
            throw unavailable();
        } finally {
            // 5. 始终清理临时文件，事务未成功提交时还要清理新上传的对象。
            fileStore.cleanup(temporary, committed ? null : row);
        }
    }

    /**
     * 在短写事务内锁住操作者、复核上传权限并保存文件元数据，同时由切面记录操作审计日志。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPLOAD, target = "blog:file", permission = "blog:file:upload")
    public FileVO commitUpload(MultipartFile upload, BlogFile row) {
        // 1. 存储操作可能耗时，锁住操作者后复核原会话和上传权限。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("upload");

        // 2. 保存文件资料并回查，成功日志写入失败时一并回滚。
        fileMapper.insert(row);
        BlogFile created = fileMapper.selectById(row.getFileId());
        return view(created);
    }

    /**
     * 原文件读取不依赖任何文章，在短只读事务内检查原 Token、权限和上传者范围，释放连接后再流式打开存储。
     */
    @Override
    public FileContent original(long id) {
        BlogFile file = readOnly(() -> {
            Long scope = requireAdmin("query");
            return requireFile(fileMapper.scopedFile(id, scope));
        });
        return content(file);
    }

    /**
     * 只读取专门公开上传的图片，使用固定文件名避免公开原始文件名，在只读事务外流式打开存储。
     */
    @Override
    public FileContent displayImage(long id) {
        BlogFile file = readOnly(() -> requireFile(fileMapper.scopedFile(id, null)));
        if (!fileStore.isPublicImage(file)) {
            throw missing();
        }
        String name = switch (file.getMimeType()) {
            case "image/webp" -> "image.webp";
            case "image/png" -> "image.png";
            default -> "image.jpg";
        };
        return fileStore.open(file, name);
    }

    /**
     * 删除无人引用的文件。事务提交前保存待清理信息，提交后删除存储对象。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.DELETE, target = "blog:file", permission = "blog:file:delete", targetIdArgument = 0)
    public void delete(long id) {
        // 1. 先锁操作者再锁文件，等锁后重新检查删除权限和上传者范围。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("delete");
        fileMapper.lockFile(id);
        Long scope = requireAdmin("delete");

        // 2. 文件记录已删除时，在同一权限范围内查找待清理记录。
        BlogFile row = fileMapper.scopedFile(id, scope);
        boolean retry = row == null;
        if (retry) {
            row = requireFile(fileMapper.pendingDeletion(id, scope));
        }

        // 3. 首次删除和重试都要确认没有引用，重试只需安排提交后的清理。
        if (fileMapper.hasReference(id)) {
            throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCode.RESOURCE_IN_USE, FileMessages.FILE_IN_USE);
        }
        if (retry) {
            deleteAfterCommit(row);
            return;
        }

        // 4. 再次确认范围，登记待清理记录后删除文件资料，提交后才删除对象。
        scope = requireAdmin("delete");
        requireFile(fileMapper.scopedFile(id, scope));
        fileMapper.addPendingDeletion(row);
        fileMapper.deleteScoped(id, scope);
        deleteAfterCommit(row);
    }

    /** 提交后删除对象，失败时保留待删除记录，允许按同一文件id重试。 */
    private void deleteAfterCommit(BlogFile file) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /** 先删除存储对象，成功后用独立事务清理待删除记录。 */
            @Override
            public void afterCommit() {
                fileStore.delete(file);
                TransactionTemplate cleanup = new TransactionTemplate(transactionManager);
                cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                cleanup.executeWithoutResult(status -> fileMapper.removePendingDeletion(file.getFileId()));
            }
        });
    }

    /**
     * 读取文章附件，在短只读事务内检查公开状态或文章、文件权限范围及引用表记录，释放连接后再流式打开存储。
     */
    @Override
    public FileContent attachment(long articleId, long fileId, boolean admin) {
        // 1. 在只读事务内核对文件、文章和附件关联。
        BlogFile file = readOnly(() -> {
            Long scope = admin ? requireAdmin("query") : null;
            BlogFile candidate = requireFile(fileMapper.scopedFile(fileId, scope));
            ArticleRow article = admin ? articleMapper.scoped(articleId, articleScope(), false)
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
     */
    @Override
    public FileContent musicAttachment(long fileId, boolean allowRedirect) {
        BlogFile file = readOnly(() -> {
            BlogFile candidate = requireFile(fileMapper.scopedFile(fileId, null));
            if (!musicMapper.hasPublicFileReference(fileId)) {
                throw missing();
            }
            return candidate;
        });
        return allowRedirect ? fileStore.openPublicMusic(file) : content(file);
    }

    /**
     * 有界流式复制上传文件到临时路径，边读边校验字节上限，避免 128 MiB 音频整包入堆。
     */
    private long copyBounded(MultipartFile upload, Path temporary, int limit) throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        try (InputStream input = upload.getInputStream();
                OutputStream output = Files.newOutputStream(temporary)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw tooLarge();
                }
                output.write(buffer, 0, read);
            }
        }
        if (total == 0) {
            throw fileContentPolicy.invalid();
        }
        return total;
    }

    /**
     * 检查文件操作权限，原 Token 和账号必须仍有效，ALL/SELF 只使用本次操作的授权。
     */
    private Long requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        String scope = authorizationProvider.requireScope(actor, "blog:file:" + operation);
        return DataScope.ALL.equals(scope) ? null : actor;
    }

    /**
     * 检查文章查询范围，文件的 ALL 权限不能扩大文章的 SELF 范围。
     */
    private Long articleScope() {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        String scope = authorizationProvider.requireScope(actor, "blog:article:query");
        return DataScope.ALL.equals(scope) ? null : actor;
    }

    /**
     * 整理文件响应，返回上传时保存的用途。
     */
    private FileVO view(BlogFile row) {
        String objectKey = row.getObjectKey();
        String storedName = objectKey.substring(objectKey.lastIndexOf('/') + 1);
        String usage = row.getUploadUsage();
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
                .usage(usage)
                .usages(List.of(usage))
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
        return new BusinessException(HttpStatus.CONTENT_TOO_LARGE.value(), ErrorCode.PAYLOAD_TOO_LARGE, FileMessages.FILE_TOO_LARGE);
    }

    /**
     * 统一返回文件或引用不存在，避免透露私密资源状态。
     */
    private BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, FileMessages.FILE_OR_REFERENCE_NOT_FOUND);
    }

    /**
     * 返回文件存储不可用的错误。
     */
    private BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE.value(), ErrorCode.SERVICE_UNAVAILABLE, FileMessages.FILE_STORAGE_UNAVAILABLE);
    }

    /**
     * 批量删除文件，存储无法整批回滚，每个文件通过服务代理单独提交，并返回实际结果。
     */
    @Override
    public BatchFileResultsVO deleteBatch(List<String> ids) {
        // 1. 先确认批量删除权限，未通过时不处理任何文件。
        requireAdmin("delete");
        List<BatchFileResultVO> results = new ArrayList<>();
        BusinessException stopped = null;

        // 2. 按请求顺序独立提交，单个文件失败时保留其错误信息。
        for (String value : ids) {
            long id = IdUtils.parse(value);
            try {
                // 2.1 登录失效或权限被收回后，剩余文件只记录错误，不再执行删除。
                if (stopped != null) {
                    throw stopped;
                }
                fileService.getObject().delete(id);
                results.add(BatchFileResultVO.builder()
                        .id(id)
                        .httpStatus(200)
                        .code(ErrorCode.OK)
                        .msg(RequestMessages.SUCCESS)
                        .build());
            } catch (BusinessException error) {
                results.add(BatchFileResultVO.builder()
                        .id(id)
                        .httpStatus(error.getStatus())
                        .code(error.getCode())
                        .msg(error.getMessage())
                        .build());
                if (error.getStatus() == HttpStatus.UNAUTHORIZED.value() || error.getStatus() == HttpStatus.FORBIDDEN.value()) {
                    stopped = error;
                }
            } catch (NotLoginException error) {
                stopped = new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
                results.add(BatchFileResultVO.builder()
                        .id(id)
                        .httpStatus(401)
                        .code(stopped.getCode())
                        .msg(stopped.getMessage())
                        .build());
            } catch (DataAccessException | TransactionException error) {
                results.add(BatchFileResultVO.builder()
                        .id(id)
                        .httpStatus(503)
                        .code(ErrorCode.SERVICE_UNAVAILABLE)
                        .msg(FileMessages.FILE_SERVICE_UNAVAILABLE)
                        .build());
            } catch (RuntimeException error) {
                results.add(BatchFileResultVO.builder()
                        .id(id)
                        .httpStatus(500)
                        .code(ErrorCode.INTERNAL_ERROR)
                        .msg(FileMessages.FILE_CLEANUP_FAILED)
                        .build());
            }
        }
        return BatchFileResultsVO.builder().results(results).build();
    }
}
