package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheNames;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.FileMessages;
import com.xuan.constant.SiteMessages;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.BatchItemDTO;
import com.xuan.dto.DisplayQueryDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogMusic;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.ManualOrderScope;
import com.xuan.mapper.MusicMapper;
import com.xuan.model.ManualOrderRow;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.MusicAttachmentPolicy;
import com.xuan.result.PageResult;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IMusicService;
import com.xuan.service.IUserService;
import com.xuan.service.ManualOrderService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.store.FileStore;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.IdUtils;
import com.xuan.utils.RevisionUtils;
import com.xuan.vo.AudioMetadataVO;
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
 * 音乐服务实现类，管理曲目、展示状态和排序。
 * 编辑时依次锁操作者、文件和曲目，等锁后复核权限和版本。曲目、附件引用、封面引用和成功日志一起提交。
 */
@Service
@RequiredArgsConstructor
public class MusicServiceImpl extends ServiceImpl<MusicMapper, BlogMusic> implements IMusicService {

    private final ManualOrderService manualOrderService;
    private final MusicMapper musicMapper;
    private final AdminGuard adminGuard;
    private final IUserService userService;
    private final SessionManager sessionManager;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final MusicAttachmentPolicy musicAttachmentPolicy;
    private final FileStore fileStore;
    private final FileMapper fileMapper;
    private final FileReferences fileReferences;
    private final AudioMetadataMapper metadataMapper;

    /**
     * 分页查询公开音乐列表。
     *
     * @param query 分页及筛选条件
     * @return 公开曲目分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheNames.MUSIC,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<MusicPublicVO> publicItems(DisplayQueryDTO query) {
        Page<MusicPublicVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<MusicPublicVO> result = musicMapper.publicPage(pagination);
        return PageResult.from(result);
    }

    /**
     * 分页查询后台音乐。
     *
     * @param query 分页及筛选条件
     * @return 后台曲目分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogMusic> listItems(DisplayQueryDTO query) {
        adminGuard.requireAll("blog:music:query");
        Page<BlogMusic> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogMusic> result = musicMapper.resourcePage(pagination, query);
        result.getRecords().forEach(this::loadOverrides);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询音乐详情及版本。
     *
     * @param id 曲目 ID
     * @return 曲目详情及当前版本
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResourceVersion<BlogMusic> detail(long id) {
        adminGuard.requireAll("blog:music:query");
        BlogMusic row = requireItem(musicMapper.selectById(id));
        return profile(row);
    }

    /**
     * 新增音乐，曲目和两类文件引用在同一事务内保存。
     *
     * @param request 曲目写入参数
     * @return 创建后的曲目及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.CREATE, target = "blog:music", permission = "blog:music:create")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public ResourceVersion<BlogMusic> create(MusicCreateDTO request) {
        // 1. 规范文件地址，锁住操作者并检查创建权限。
        validate(request);
        adminGuard.lockActorAndRequireAll("blog:music:create");

        // 2. 按 ID 升序锁文件，复核权限并检查附件类型和可用性。
        MusicFiles files = lockFiles(request);
        adminGuard.requireAll("blog:music:create");
        validateFiles(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(), request.getLyricType());
        adminGuard.requireAll("blog:music:create");

        // 3. 写入曲目，展示状态取创建请求中的值。
        BlogMusic row = new BlogMusic();
        assign(row, request);
        row.setStatus(request.getStatus());
        musicMapper.insert(row);

        // 4. 分别登记媒体附件和展示图片引用，再回查曲目和版本。
        replaceReferences(row.getMusicId(), files);
        BlogMusic created = musicMapper.selectById(row.getMusicId());
        return profile(created);
    }

    /**
     * 更新音乐，取得曲目锁后复核权限和版本，附件校验失败时整笔回滚。
     *
     * @param id 曲目 ID
     * @param request 曲目写入参数
     * @param revision 客户端提交的版本
     * @return 更新后的曲目及版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:music", permission = "blog:music:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public ResourceVersion<BlogMusic> update(long id, MusicWriteDTO request, String revision) {
        // 1. 规范文件地址，先锁操作者和文件，再锁曲目。
        validate(request);
        adminGuard.lockActorAndRequireAll("blog:music:update");
        MusicFiles files = lockFiles(request);
        BlogMusic row = musicMapper.lockById(id);
        adminGuard.requireAll("blog:music:update");

        // 2. 确认曲目和版本后检查附件，文件检查结束后再次复核权限。
        requireItem(row);
        RevisionUtils.check(profile(row).getRevision(), revision);
        validateFiles(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(), request.getLyricType());
        adminGuard.requireAll("blog:music:update");

        // 3. 更新曲目资料，保留当前展示状态。
        assign(row, request);
        musicMapper.replace(row);

        // 4. 替换两类文件引用，再回查曲目和版本。
        replaceReferences(row.getMusicId(), files);
        BlogMusic updated = musicMapper.selectById(id);
        return profile(updated);
    }

    /**
     * 分别登记媒体与图片引用，删除曲目时按相同类型清理。
     *
     * @param musicId 曲目 ID
     * @param files 生效的媒体附件和展示图片
     */
    private void replaceReferences(long musicId, MusicFiles files) {
        fileReferences.replace("MUSIC", musicId, files.attachments());
        fileReferences.replace("MUSIC_IMAGE", musicId, files.images());
    }

    /**
     * 整理音乐文件地址，外部链接只校验和保存，不下载内容。
     *
     * @param request 曲目写入参数
     */
    private void validate(MusicWriteDTO request) {
        request.setCoverUrl(musicAttachmentPolicy.normalizeUrl(request.getCoverUrl()));
        request.setAudioUrl(musicAttachmentPolicy.normalizeUrl(request.getAudioUrl()));
        request.setLyricUrl(musicAttachmentPolicy.normalizeUrl(request.getLyricUrl()));
    }

    /** 区分音乐附件和封面展示图片，保存时分别登记引用。 */
    private record MusicFiles(Set<Long> attachments, Set<Long> images) {
    }

    /**
     * 在锁曲目前，按文件id升序锁住媒体附件及封面中的展示图片。
     *
     * @param request 曲目写入参数
     * @return 本次生效的媒体附件和展示图片引用
     */
    private MusicFiles lockFiles(MusicWriteDTO request) {
        // 1. 只收集手选文件，忽略前端展示的旧默认值。
        List<String> overrides = request.getOverrideFields();
        if (!overrides.contains("COVER")) {
            request.setCoverUrl(null);
        }
        if (!overrides.contains("LYRIC")) {
            request.setLyricUrl(null);
            request.setLyricType(null);
        }
        Set<Long> ids = new TreeSet<>();
        for (String url : Arrays.asList(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl())) {
            Long id = musicAttachmentPolicy.fileId(url);
            if (id != null) {
                ids.add(id);
            }
        }
        Set<Long> imageIds = FileReferences.imageIds(request.getCoverUrl());
        TreeSet<Long> pending = new TreeSet<>(ids);
        pending.addAll(imageIds);
        Map<Long, BlogFile> locked = new HashMap<>();
        Long audioId = musicAttachmentPolicy.fileId(request.getAudioUrl());
        // 2. 派生文件id总大于原音频，先锁到音频为止，再把新读到的附件并入剩余文件。
        if (audioId != null) {
            Set<Long> first = pending.headSet(audioId, true);
            locked.putAll(fileReferences.lockFiles(first));
            first.clear();
            // 预检阶段只确认权限和类型，避免在最终校验前重复访问对象存储。
            validateFiles(null, request.getAudioUrl(), null, null, false);
        }
        applyDefaults(request, audioId, ids);
        pending.addAll(ids);
        pending.removeAll(locked.keySet());
        locked.putAll(fileReferences.lockFiles(pending));
        return new MusicFiles(ids, fileReferences.displayFiles(imageIds, locked));
    }

    /**
     * 只从锁内缓存填入没有覆盖的字段，预览值和上次保存值都不能充当默认值。
     *
     * @param request 曲目写入参数
     * @param audioId 站内音频文件 ID，外链为空
     * @param ids 收集到的附件 ID 集合
     */
    private void applyDefaults(MusicWriteDTO request, Long audioId, Set<Long> ids) {
        // 1. 读取音频默认值和手动覆盖项
        List<String> overrides = request.getOverrideFields();
        AudioMetadataVO defaults = AudioMetadataVO.from(audioId,
                audioId == null ? null : metadataMapper.selectById(audioId));
        // 2. 只补齐未手动覆盖的曲目信息
        if (!overrides.contains("TITLE")) {
            if (defaults.title() == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR,
                        FileMessages.MUSIC_TITLE_REQUIRED);
            }
            request.setTitle(defaults.title());
        }
        if (!overrides.contains("ARTIST")) {
            request.setArtist(defaults.artist());
        }
        if (!overrides.contains("ALBUM")) {
            request.setAlbum(defaults.album());
        }
        if (!overrides.contains("DURATION")) {
            request.setDurationSeconds(defaults.durationSeconds());
        }

        // 3. 只登记生效的附件，歌词地址和格式一起替换。
        if (!overrides.contains("COVER") && defaults.coverFileId() != null) {
            ids.add(defaults.coverFileId());
            request.setCoverUrl(defaults.coverUrl());
        }
        if (!overrides.contains("LYRIC") && defaults.lyricFileId() != null) {
            ids.add(defaults.lyricFileId());
            request.setLyricUrl(defaults.lyricUrl());
            request.setLyricType(defaults.lyricType());
        }
    }

    /**
     * 检查音乐附件，加锁后重新检查文件查询范围、类型和可用性，音乐的 ALL 权限不能扩大文件权限。
     *
     * @param coverUrl 封面地址
     * @param audioUrl 音频地址
     * @param lyricUrl 歌词地址
     * @param lyricType 歌词格式
     */
    private void validateFiles(String coverUrl, String audioUrl, String lyricUrl, String lyricType) {
        validateFiles(coverUrl, audioUrl, lyricUrl, lyricType, true);
    }

    /**
     * 按需校验音乐附件的权限、类型及存储可用性，避免同一事务内重复探测对象存储。
     *
     * @param coverUrl 封面地址
     * @param audioUrl 音频地址
     * @param lyricUrl 歌词地址
     * @param lyricType 歌词格式
     * @param checkAvailability 是否检查存储对象可用性
     */
    private void validateFiles(String coverUrl, String audioUrl, String lyricUrl, String lyricType,
            boolean checkAvailability) {
        // 1. 依次识别封面、音频和歌词的站内引用
        List<String> urls = Arrays.asList(coverUrl, audioUrl, lyricUrl);
        for (int index = 0; index < urls.size(); index++) {
            Long id = musicAttachmentPolicy.fileId(urls.get(index));
            if (id == null) {
                continue;
            }
            // 2. 按当前账号权限查找文件
            long actor = userService.requireCurrent();
            sessionManager.requireActive(sessionManager.currentToken(), actor);
            String scope = authorizationProvider.requireScope(actor, "blog:file:query");
            BlogFile file = fileMapper.scopedFile(id, AuthConstant.SCOPE_ALL.equals(scope) ? null : actor);
            if (file == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.REFERENCED_FILE_NOT_ACCESSIBLE);
            }
            // 3. 根据引用位置检查类型和用途
            boolean typeMatches;
            if (index == 0) {
                typeMatches = file.getMimeType().startsWith("image/");
            } else if (index == 1) {
                typeMatches = "SONG".equals(file.getUploadUsage()) && file.getMimeType().startsWith("audio/");
            } else {
                typeMatches = "LYRIC".equals(file.getUploadUsage()) && file.getObjectKey().endsWith("." + lyricType);
            }
            if (!typeMatches) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCode.VALIDATION_ERROR, FileMessages.MUSIC_FILE_TYPE_MISMATCH);
            }
            // 4. 按需确认存储对象仍可访问
            if (checkAvailability) {
                fileStore.requireAvailable(file);
            }
        }
    }

    /**
     * 填入允许修改的字段，NULL 也要写入数据库。
     *
     * @param row 曲目记录
     * @param request 曲目写入参数
     */
    private void assign(BlogMusic row, MusicWriteDTO request) {
        List<String> overrides = request.getOverrideFields();
        row.setAlbum(request.getAlbum());
        row.setAudioFileId(musicAttachmentPolicy.fileId(request.getAudioUrl()));
        row.setOverrideFields(MusicWriteDTO.FIELDS.stream().filter(overrides::contains).toList());
        row.setOverrideFieldsJson(jsonMapper.writeValueAsString(row.getOverrideFields()));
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
     *
     * @param id 曲目 ID
     * @param operation 操作权限后缀
     * @return 已锁定的曲目记录
     */
    private BlogMusic lockMusic(long id, String operation) {
        return adminGuard.lockResource("blog:music:" + operation, true,
                () -> musicMapper.lockById(id), SiteMessages.PROFILE_NOT_FOUND);
    }

    /**
     * 检查记录是否存在，调用前必须先通过权限校验。
     *
     * @param row 曲目记录
     * @return 已确认存在的曲目记录
     */
    private BlogMusic requireItem(BlogMusic row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCode.NOT_FOUND, SiteMessages.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 按固定顺序返回覆盖项，数据库空值表示全部使用默认值。
     *
     * @param row 曲目记录
     */
    private void loadOverrides(BlogMusic row) {
        String json = row.getOverrideFieldsJson();
        List<String> stored = json == null ? List.of() : Arrays.asList(jsonMapper.readValue(json, String[].class));
        row.setOverrideFields(MusicWriteDTO.FIELDS.stream().filter(stored::contains).toList());
    }

    /**
     * 计算资料版本，不包含审计时间和前台生成的展示内容。
     *
     * @param row 曲目记录
     * @return 曲目详情及版本
     */
    private ResourceVersion<BlogMusic> profile(BlogMusic row) {
        loadOverrides(row);
        List<Object> fields = Arrays.asList(row.getMusicId(), row.getTitle(), row.getArtist(), row.getDurationSeconds(),
                row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl(), row.getLyricType(), row.getSortOrder(),
                row.getStatus(), row.getAlbum(), row.getAudioFileId(), row.getOverrideFields());
        String value = jsonMapper.writeValueAsString(fields);
        String revision = RevisionUtils.formatDigest(value);
        return new ResourceVersion<>(row, revision);
    }

    /**
     * 批量删除音乐，先加锁并检查全部目标，任一失败则整批回滚。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:music", permission = "blog:music:delete")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public void deleteBatch(List<BatchItemDTO> items) {
        // 1. 按 ID 升序锁住曲目，逐项检查删除权限和版本。
        List<Long> lockedIds = new ArrayList<>(items.size());
        for (BatchItemDTO item : BatchUtils.sorted(items)) {
            long id = IdUtils.parse(item.getId());
            BlogMusic row = lockMusic(id, "delete");
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            lockedIds.add(id);
        }

        // 2. 删除曲目并清理两类引用，保留文件本身。
        for (long id : lockedIds) {
            musicMapper.deleteById(id);
            fileReferences.clear("MUSIC", id);
            fileReferences.clear("MUSIC_IMAGE", id);
        }
    }

    /**
     * 批量修改状态，先检查全部目标和版本，再仅写状态，新版本按请求顺序返回。
     *
     * @param items 按请求顺序提交的目标 ID 和版本
     * @param status 目标状态
     * @return 按请求顺序返回的最新版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public BatchVersionsVO changeStatusBatch(List<BatchItemDTO> items, int status) {
        // 1. 锁定操作者；启用音乐前先按顺序锁定引用的站内文件，避免与文件删除死锁。
        adminGuard.lockActorAndRequireAll("blog:music:update");
        List<BatchItemDTO> sorted = BatchUtils.sorted(items);
        if (status == StatusConstant.ENABLED) {
            lockBatchFiles(sorted);
        }

        // 2. 按 ID 升序锁定全部音乐记录，校验版本并在启用时复核文件引用有效性。
        List<BlogMusic> rows = new ArrayList<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            BlogMusic row = lockMusic(id, "update");
            RevisionUtils.check(profile(row).getRevision(), item.getRevision());
            if (status == StatusConstant.ENABLED) {
                validateFiles(row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl(), row.getLyricType());
                adminGuard.requireAll("blog:music:update");
            }
            rows.add(row);
        }

        // 3. 批量写入状态并按原请求顺序返回新版本。
        Map<Long, String> versions = new HashMap<>();
        for (BlogMusic row : rows) {
            if (row.getStatus() != status) {
                musicMapper.updateStatus(row.getMusicId(), status);
                row.setStatus(status);
            }
            versions.put(row.getMusicId(), profile(row).getRevision());
        }
        return BatchUtils.versions(items, versions);
    }

    /**
     * 启用前收集整批曲目的站内文件，去重后按 ID 升序加锁，再由调用方锁曲目。
     *
     * @param sorted 按曲目 ID 升序排列的请求
     */
    private void lockBatchFiles(List<BatchItemDTO> sorted) {
        // 1. 汇集本批曲目引用的文件
        Set<Long> fileIds = new TreeSet<>();
        for (BatchItemDTO item : sorted) {
            long id = IdUtils.parse(item.getId());
            BlogMusic row = requireItem(musicMapper.selectById(id));
            for (String url : Arrays.asList(row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl())) {
                Long fileId = musicAttachmentPolicy.fileId(url);
                if (fileId != null) {
                    fileIds.add(fileId);
                }
            }
        }
        // 2. 按编号顺序加锁，避免交叉等待
        for (long fileId : fileIds) {
            fileMapper.lockFile(fileId);
        }
    }

    /**
     * 查询全部音乐的顺序和排序版本，需同时具备查询和修改权限。
     *
     * @return 完整顺序和排序版本
     */
    @Override
    public ResourceVersion<List<ManualOrderRow>> manualOrder() {
        adminGuard.requireAll("blog:music:query");
        adminGuard.requireAll("blog:music:update");
        return manualOrderService.snapshot(ManualOrderScope.MUSIC, null);
    }

    /**
     * 保存音乐顺序，锁定排序记录后复核修改权限和排序版本。
     *
     * @param orderedIds 按新顺序排列的完整 ID 列表
     * @param revision 客户端提交的排序版本
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheNames.MUSIC, allEntries = true)
    public void saveManualOrder(List<String> orderedIds, String revision) {
        // 1. 锁住操作者，确认仍有修改权限。
        adminGuard.lockActorAndRequireAll("blog:music:update");

        // 2. 锁定排序记录后通过回调复核权限，版本一致才更新顺序。
        manualOrderService.save(ManualOrderScope.MUSIC, null, orderedIds, revision,
                () -> adminGuard.requireAll("blog:music:update"));
    }
}
