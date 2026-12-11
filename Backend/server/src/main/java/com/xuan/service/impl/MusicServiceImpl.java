package com.xuan.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthMessages;
import com.xuan.constant.CacheNames;
import com.xuan.constant.DataScope;
import com.xuan.constant.EnabledStatus;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.PermissionCodes;
import com.xuan.constant.SiteMessages;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.entity.BlogMusic;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.MusicAttachmentPolicy;
import com.xuan.result.PageResult;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.FileReferences;
import com.xuan.service.IMusicService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileStore;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.utils.TokenUtils;
import com.xuan.vo.BatchVersionsVO;
import com.xuan.vo.MusicPublicVO;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 音乐业务实现，公开展示和后台管理读同一张表，成功日志写入失败时资料一起回滚。
 */
@Service
@RequiredArgsConstructor
public class MusicServiceImpl extends ServiceImpl<MusicMapper, BlogMusic> implements IMusicService {
    private final ManualOrderService manualOrderService;

    private final MusicMapper musicMapper;
    private final UserMapper userMapper;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final MusicAttachmentPolicy musicAttachmentPolicy;
    private final FileStore fileStore;
    private final ArticleMapper articleMapper;
    private final FileReferences fileReferences;

    /**
     * 查询公开音乐列表。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.MUSIC, key = "@publicCacheKeyGenerator.key(#root.methodName, #root.args)", unless = "#result == null")
    public PageResult<MusicPublicVO> publicItems(DisplayQueryDTO query) {
        return PageResult.from(musicMapper.resourcePage(new Page<>(query.getPage(), query.getPageSize()), query, true)
                .convert(row -> MusicPublicVO.builder()
                        .musicId(row.getMusicId())
                        .title(row.getTitle())
                        .artist(row.getArtist())
                        .durationSeconds(row.getDurationSeconds())
                        .coverUrl(row.getCoverUrl())
                        .audioUrl(row.getAudioUrl())
                        .lyricUrl(row.getLyricUrl())
                        .lyricType(row.getLyricType())
                        .sortOrder(row.getSortOrder())
                        .build()));
    }

    /**
     * 分页查询后台音乐。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogMusic> listItems(DisplayQueryDTO query) {
        requireAdmin("query");
        return PageResult.from(musicMapper.resourcePage(new Page<>(query.getPage(), query.getPageSize()), query, false));
    }

    /**
     * 根据id查询音乐详情及版本。
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<BlogMusic> detail(long id) {
        requireAdmin("query");
        return profile(requireItem(musicMapper.selectById(id)));
    }

    /**
     * 新增音乐。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:music", permission = "blog:music:create")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public ResourceVersion<BlogMusic> create(MusicCreateDTO request) {
        validate(request);
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("create");
        MusicFiles files = lockFiles(request);
        requireAdmin("create");
        validateFiles(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(), request.getLyricType());
        requireAdmin("create");
        BlogMusic row = new BlogMusic();
        assign(row, request);
        row.setStatus(request.getStatus());
        musicMapper.insert(row);
        fileReferences.replace("MUSIC", row.getMusicId(), files.attachments());
        fileReferences.replace("MUSIC_IMAGE", row.getMusicId(), files.images());
        return profile(musicMapper.selectById(row.getMusicId()));
    }

    /**
     * 根据id更新音乐。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:music", permission = "blog:music:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public ResourceVersion<BlogMusic> update(long id, MusicWriteDTO request, String revision) {
        validate(request);
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        MusicFiles files = lockFiles(request);
        BlogMusic row = musicMapper.lockById(id);
        requireAdmin("update");
        requireItem(row);
        RevisionUtils.check(profile(row).getRevision(), revision);
        validateFiles(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(), request.getLyricType());
        requireAdmin("update");
        assign(row, request);
        musicMapper.replace(row);
        fileReferences.replace("MUSIC", row.getMusicId(), files.attachments());
        fileReferences.replace("MUSIC_IMAGE", row.getMusicId(), files.images());
        return profile(musicMapper.selectById(id));
    }

    /**
     * 整理音乐文件地址，外部链接只校验和保存，不下载内容。
     */
    private void validate(MusicWriteDTO request) {
        request.setCoverUrl(musicAttachmentPolicy.normalizeUrl(request.getCoverUrl()));
        request.setAudioUrl(musicAttachmentPolicy.normalizeUrl(request.getAudioUrl()));
        request.setLyricUrl(musicAttachmentPolicy.normalizeUrl(request.getLyricUrl()));
    }

    private record MusicFiles(Set<Long> attachments, Set<Long> images) {
    }

    /** 在锁曲目前，按文件id升序锁住媒体附件及封面中的展示图片。 */
    private MusicFiles lockFiles(MusicWriteDTO request) {
        var ids = new TreeSet<Long>();
        for (String url : Arrays.asList(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl())) {
            Long id = musicAttachmentPolicy.fileId(url);
            if (id != null) {
                ids.add(id);
            }
        }
        var imageIds = FileReferences.imageIds(request.getCoverUrl());
        Set<Long> allFiles = new TreeSet<>(ids);
        allFiles.addAll(imageIds);
        var locked = fileReferences.lockFiles(allFiles);
        return new MusicFiles(ids, fileReferences.displayFiles(imageIds, locked));
    }

    /**
     * 检查音乐附件，加锁后重新检查文件查询范围、类型和可用性，音乐的 ALL 权限不能扩大文件权限。
     */
    private void validateFiles(String coverUrl, String audioUrl, String lyricUrl, String lyricType) {
        List<String> urls = Arrays.asList(coverUrl, audioUrl, lyricUrl);
        for (int index = 0; index < urls.size(); index++) {
            Long id = musicAttachmentPolicy.fileId(urls.get(index));
            if (id == null) {
                continue;
            }
            long actor = userService.requireCurrent();
            sessionManager.requireActive(sessionManager.currentToken(), actor);
            String scope = authorizationProvider.requireScope(actor, "blog:file:query");
            var file = articleMapper.scopedFile(id, DataScope.ALL.equals(scope) ? null : actor);
            if (file == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.REFERENCED_FILE_NOT_ACCESSIBLE);
            }
            boolean typeMatches;
            if (index == 0) {
                typeMatches = file.getMimeType().startsWith("image/");
            } else if (index == 1) {
                typeMatches = file.getMimeType().startsWith("audio/");
            } else {
                typeMatches = file.getObjectKey().endsWith("." + lyricType);
            }
            if (!typeMatches) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.MUSIC_FILE_TYPE_MISMATCH);
            }
            fileStore.requireAvailable(file);
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     */
    private void assign(BlogMusic row, MusicWriteDTO request) {
        row.setTitle(request.getTitle());
        row.setArtist(request.getArtist());
        row.setDurationSeconds(request.getDurationSeconds());
        row.setCoverUrl(request.getCoverUrl());
        row.setAudioUrl(request.getAudioUrl());
        row.setLyricUrl(request.getLyricUrl());
        row.setLyricType(request.getLyricType());
        row.setSortOrder(request.getSortOrder());
    }

    /**
     * 锁住操作者和目标记录，每次等待结束后重新检查原 Token、账号启用状态和本次操作权限。
     */
    private BlogMusic lock(long id, String operation) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin(operation);
        BlogMusic row = musicMapper.lockById(id);
        requireAdmin(operation);
        return requireItem(row);
    }

    /**
     * 检查本次操作的 ALL 权限，此类资料全站共用，不支持只操作本人的范围。
     */
    private void requireAdmin(String operation) {
        long actor = userService.requireCurrent();
        sessionManager.requireActive(sessionManager.currentToken(), actor);
        authorizationProvider.requireScope(actor, PermissionCodes.ADMIN_ACCESS);
        if (!DataScope.ALL.equals(authorizationProvider.requireScope(actor, "blog:music:" + operation))) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.FORBIDDEN, AuthMessages.MANAGE_ALL_FORBIDDEN);
        }
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     */
    private BlogMusic requireItem(BlogMusic row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     */
    private ResourceVersion<BlogMusic> profile(BlogMusic row) {
        return new ResourceVersion<>(row, "\"" + TokenUtils.digest(jsonMapper.writeValueAsString(
                Arrays.asList(row.getMusicId(), row.getTitle(), row.getArtist(), row.getDurationSeconds(),
                        row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl(), row.getLyricType(), row.getSortOrder(),
                        row.getStatus()))) + "\"");
    }

    /**
     * 批量删除音乐，先加锁并检查全部目标，任一失败则整批回滚。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:music", permission = "blog:music:delete")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        var sorted = BatchUtils.sorted(items);
        for (var item : sorted) {
            long id = IdUtils.parse(item.getId());
            String revision = item.getRevision();
            BlogMusic row = lock(id, "delete");
            RevisionUtils.check(profile(row).getRevision(), revision);
        }
        for (var item : sorted) {
            long id = IdUtils.parse(item.getId());
            this.musicMapper.deleteById(id);
            fileReferences.clear("MUSIC", id);
            fileReferences.clear("MUSIC_IMAGE", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标和版本，再仅写状态，新版本按请求顺序返回。
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 锁定操作者；启用音乐前先按顺序锁定引用的站内文件，避免与文件删除死锁。
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        if (status == EnabledStatus.ENABLED) {
            var fileIds = new TreeSet<Long>();
            for (BatchItemDTO item : BatchUtils.sorted(items)) {
                BlogMusic row = requireItem(this.musicMapper.selectById(IdUtils.parse(item.getId())));
                for (String url : Arrays.asList(row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl())) {
                    Long fileId = musicAttachmentPolicy.fileId(url);
                    if (fileId != null) {
                        fileIds.add(fileId);
                    }
                }
            }
            for (long fileId : fileIds) {
                articleMapper.lockFile(fileId);
            }
        }

        // 2. 按 ID 升序锁定全部音乐记录，校验版本并在启用时复核文件引用有效性。
        List<BlogMusic> rows = new ArrayList<>();
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            BlogMusic row = lock(IdUtils.parse(item.getId()), "update");
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            if (status == EnabledStatus.ENABLED) {
                validateFiles(row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl(), row.getLyricType());
                requireAdmin("update");
            }
            rows.add(row);
        }

        // 3. 批量写入状态并按原请求顺序返回新版本。
        Map<Long, String> versions = new HashMap<>();
        for (BlogMusic row : rows) {
            if (row.getStatus() != status) {
                this.musicMapper.updateStatus(row.getMusicId(), status);
                row.setStatus(status);
            }
            versions.put(row.getMusicId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /** 查询完整排序。 */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        requireAdmin("query");
        requireAdmin("update");
        return manualOrderService.snapshot(ManualOrderScope.MUSIC, null);
    }

    /** 保存排序，沿用现有写入权限、审计和缓存。 */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        userMapper.lockById(sessionManager.currentUserId());
        requireAdmin("update");
        manualOrderService.save(ManualOrderScope.MUSIC, null, orderedIds, revision,
                () -> requireAdmin("update"));
    }
}
