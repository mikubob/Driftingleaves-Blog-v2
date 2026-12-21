package com.xuan.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.AuthConstant;
import com.xuan.constant.CacheConstant;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.KeywordStatusQueryDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.dto.PageQueryDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogMusic;
import com.xuan.enumeration.ManualOrderScope;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.result.PageResult;
import com.xuan.service.IMusicService;
import com.xuan.service.IUserService;
import com.xuan.utils.BatchUtils;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.AudioMetadataVO;
import com.xuan.vo.ManualOrderVO;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 音乐服务实现类，管理曲目、展示状态和排序。 */
@Service
@RequiredArgsConstructor
public class MusicServiceImpl implements IMusicService {

    private final ManualOrderService manualOrderService;
    private final MusicMapper musicMapper;
    private final AdminGuard adminGuard;
    private final IUserService userService;
    private final SessionUtils sessionUtils;
    private final AuthorizationProvider authorizationProvider;
    private final JsonMapper jsonMapper;
    private final FileStorageUtils fileStorageUtils;
    private final FileMapper fileMapper;
    private final FileUrlUtils fileUrls;
    private final AudioMetadataMapper metadataMapper;

    /** 分页查询公开音乐列表。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @Cacheable(cacheNames = CacheConstant.MUSIC,
            key = "'page:' + #p0.page + ':' + #p0.pageSize",
            unless = "#result == null")
    public PageResult<MusicPublicVO> publicItems(PageQueryDTO query) {
        Page<MusicPublicVO> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<MusicPublicVO> result = musicMapper.publicPage(pagination);
        return PageResult.from(result);
    }

    /** 分页查询后台音乐。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogMusic> listItems(KeywordStatusQueryDTO query) {
        adminGuard.requireAll("blog:music:query");
        Page<BlogMusic> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogMusic> result = musicMapper.resourcePage(pagination, query);
        result.getRecords().forEach(this::loadOverrides);
        return PageResult.from(result);
    }

    /** 根据 ID 查询音乐详情。 */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogMusic detail(long id) {
        adminGuard.requireAll("blog:music:query");
        BlogMusic row = requireItem(musicMapper.selectById(id));
        return profile(row);
    }

    /** 新增音乐，曲目和两类文件引用在同一事务内保存。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:music", permission = "blog:music:create")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public BlogMusic create(MusicCreateDTO request) {
        validate(request);
        adminGuard.requireAll("blog:music:create");

        MusicFiles files = loadFiles(request);
        validateFiles(files.attachments(), request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(),
                request.getLyricType(), true);

        // 写入曲目，展示状态取创建请求中的值。
        BlogMusic row = new BlogMusic();
        assign(row, request, files.attachments().get(request.getAudioUrl()));
        row.setStatus(request.getStatus());
        musicMapper.insert(row);

        // 分别登记媒体附件和展示图片引用，再回查曲目。
        replaceReferences(row.getMusicId(), files);
        BlogMusic created = musicMapper.selectById(row.getMusicId());
        return profile(created);
    }

    /** 更新音乐，附件校验失败时整笔回滚。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:music", permission = "blog:music:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public BlogMusic update(long id, MusicWriteDTO request) {
        validate(request);
        adminGuard.requireAll("blog:music:update");
        MusicFiles files = loadFiles(request);
        BlogMusic row = musicMapper.selectById(id);

        // 确认曲目后检查附件，文件检查结束后再次复核权限。
        requireItem(row);
        validateFiles(files.attachments(), request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(),
                request.getLyricType(), true);

        // 更新曲目资料，保留当前展示状态。
        assign(row, request, files.attachments().get(request.getAudioUrl()));
        musicMapper.replace(row);

        // 替换两类文件引用，再回查曲目。
        replaceReferences(row.getMusicId(), files);
        BlogMusic updated = musicMapper.selectById(id);
        return profile(updated);
    }

    /** 分别登记媒体与图片引用，删除曲目时按相同类型清理。 */
    private void replaceReferences(long musicId, MusicFiles files) {
        fileUrls.replace("MUSIC", musicId, new TreeSet<>(files.attachments().values()));
        fileUrls.replace("MUSIC_IMAGE", musicId, files.images());
    }

    /** 整理音乐文件地址，外部链接只校验和保存，不下载内容。 */
    private void validate(MusicWriteDTO request) {
        request.setCoverUrl(fileUrls.normalizeMusicUrl(request.getCoverUrl()));
        request.setAudioUrl(fileUrls.normalizeMusicUrl(request.getAudioUrl()));
        request.setLyricUrl(fileUrls.normalizeMusicUrl(request.getLyricUrl()));
    }

    /** 区分音乐附件和封面展示图片，保存时分别登记引用。 */
    private record MusicFiles(Map<String, Long> attachments, Set<Long> images) {
    }

    /** 读取媒体附件及封面中的展示图片。 */
    private MusicFiles loadFiles(MusicWriteDTO request) {
        // 只收集手选文件，忽略前端展示的旧默认值。
        List<String> overrides = request.getOverrideFields();
        if (!overrides.contains("COVER")) {
            request.setCoverUrl(null);
        }
        if (!overrides.contains("LYRIC")) {
            request.setLyricUrl(null);
            request.setLyricType(null);
        }
        Map<String, Long> ids = fileUrls.musicFileIds(
                Arrays.asList(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl()));
        Set<Long> imageIds = FileUrlUtils.imageIds(request.getCoverUrl());
        TreeSet<Long> pending = new TreeSet<>(ids.values());
        pending.addAll(imageIds);
        Long audioId = ids.get(request.getAudioUrl());
        BlogAudioMetadata metadata = null;
        if (audioId != null) {
            // 预检阶段只确认权限和类型，避免在最终校验前重复访问对象存储。
            validateFiles(ids, null, request.getAudioUrl(), null, null, false);
            metadata = metadataMapper.selectById(audioId);
            if (metadata != null) {
                if (!overrides.contains("COVER") && metadata.getCoverFileId() != null) {
                    pending.add(metadata.getCoverFileId());
                }
                if (!overrides.contains("LYRIC") && metadata.getLyricFileId() != null) {
                    pending.add(metadata.getLyricFileId());
                }
            }
        }
        Map<Long, BlogFile> records = fileUrls.loadFiles(pending);
        AudioMetadataVO defaults = AudioMetadataVO.from(audioId, metadata,
                id -> fileStorageUtils.cdnUrl(records.get(id)));
        applyDefaults(request, defaults, ids);
        return new MusicFiles(ids, fileUrls.displayFiles(imageIds, records));
    }

    /** 只从缓存填入没有覆盖的字段，预览值和上次保存值都不能充当默认值。 */
    private void applyDefaults(MusicWriteDTO request, AudioMetadataVO defaults, Map<String, Long> ids) {
        List<String> overrides = request.getOverrideFields();
        // 只补齐未手动覆盖的曲目信息
        if (!overrides.contains("TITLE")) {
            if (defaults.getTitle() == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR,
                        MessageConstant.MUSIC_TITLE_REQUIRED);
            }
            request.setTitle(defaults.getTitle());
        }
        if (!overrides.contains("ARTIST")) {
            request.setArtist(defaults.getArtist());
        }
        if (!overrides.contains("ALBUM")) {
            request.setAlbum(defaults.getAlbum());
        }
        if (!overrides.contains("DURATION")) {
            request.setDurationSeconds(defaults.getDurationSeconds());
        }

        // 只登记生效的附件，歌词地址和格式一起替换。
        if (!overrides.contains("COVER") && defaults.getCoverFileId() != null) {
            ids.put(defaults.getCoverUrl(), defaults.getCoverFileId());
            request.setCoverUrl(defaults.getCoverUrl());
        }
        if (!overrides.contains("LYRIC") && defaults.getLyricFileId() != null) {
            ids.put(defaults.getLyricUrl(), defaults.getLyricFileId());
            request.setLyricUrl(defaults.getLyricUrl());
            request.setLyricType(defaults.getLyricType());
        }
    }

    /** 按需校验音乐附件的权限、类型及存储可用性，避免同一事务内重复探测对象存储。 */
    private void validateFiles(Map<String, Long> ids, String coverUrl, String audioUrl, String lyricUrl,
            String lyricType, boolean checkAvailability) {
        // 依次识别封面、音频和歌词的站内引用
        List<String> urls = Arrays.asList(coverUrl, audioUrl, lyricUrl);
        for (int index = 0; index < urls.size(); index++) {
            Long id = ids.get(urls.get(index));
            if (id == null) {
                continue;
            }
            long actor = userService.requireCurrent();
            sessionUtils.requireActive(sessionUtils.currentToken(), actor);
            String scope = authorizationProvider.requireScope(actor, "blog:file:query");
            BlogFile file = fileMapper.scopedFile(id, AuthConstant.SCOPE_ALL.equals(scope) ? null : actor);
            if (file == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.REFERENCED_FILE_NOT_ACCESSIBLE);
            }
            boolean typeMatches;
            if (index == 0) {
                typeMatches = file.getMimeType().startsWith("image/");
            } else if (index == 1) {
                typeMatches = "SONG".equals(file.getUploadUsage()) && file.getMimeType().startsWith("audio/");
            } else {
                typeMatches = "LYRIC".equals(file.getUploadUsage()) && file.getObjectKey().endsWith("." + lyricType);
            }
            if (!typeMatches) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.MUSIC_FILE_TYPE_MISMATCH);
            }
            if (checkAvailability) {
                fileStorageUtils.requireAvailable(file);
            }
        }
    }

    /** 填入允许修改的字段，NULL 也要写入数据库。 */
    private void assign(BlogMusic row, MusicWriteDTO request, Long audioId) {
        List<String> overrides = request.getOverrideFields();
        row.setAlbum(request.getAlbum());
        row.setAudioFileId(audioId);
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

    /** 检查记录是否存在，调用前必须先通过权限校验。 */
    private BlogMusic requireItem(BlogMusic row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /** 按固定顺序返回覆盖项，数据库空值表示全部使用默认值。 */
    private void loadOverrides(BlogMusic row) {
        String json = row.getOverrideFieldsJson();
        List<String> stored = json == null ? List.of() : Arrays.asList(jsonMapper.readValue(json, String[].class));
        row.setOverrideFields(MusicWriteDTO.FIELDS.stream().filter(stored::contains).toList());
    }

    /** 在同一事务中读取资料。 */
    private BlogMusic profile(BlogMusic row) {
        loadOverrides(row);
        return row;
    }

    /** 批量删除音乐，先检查全部目标，任一失败则整批回滚。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:music", permission = "blog:music:delete")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void deleteBatch(List<String> items) {
        adminGuard.requireAll("blog:music:delete");
        List<Long> ids = BatchUtils.ids(items);
        BatchUtils.requireCount(ids, musicMapper.deleteByIds(ids), MessageConstant.PROFILE_NOT_FOUND);

        // 删除曲目并清理两类引用，保留文件本身。
        for (long id : ids) {
            fileUrls.clear("MUSIC", id);
            fileUrls.clear("MUSIC_IMAGE", id);
        }
    }

    /** 批量修改状态，先检查全部目标，再仅写状态。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        adminGuard.requireAll("blog:music:update");
        List<Long> sorted = BatchUtils.ids(items);
        List<BlogMusic> rows = musicMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.PROFILE_NOT_FOUND);
        if (status == StatusConstant.ENABLED) {
            Map<String, Long> ids = batchFileIds(rows);
            Map<Long, BlogFile> records = fileUrls.loadFiles(new TreeSet<>(ids.values()));
            if (!records.keySet().containsAll(ids.values())) {
                throw new BusinessException(HttpStatus.CONFLICT.value(), ErrorCodeConstant.STATE_CONFLICT,
                        MessageConstant.MUSIC_FILES_CHANGED);
            }
            for (BlogMusic row : rows) {
                validateFiles(ids, row.getCoverUrl(), row.getAudioUrl(), row.getLyricUrl(), row.getLyricType(), true);
            }
        }

        // 批量写入状态。
        for (BlogMusic row : rows) {
            if (row.getStatus() != status) {
                musicMapper.updateStatus(row.getMusicId(), status);
                row.setStatus(status);
            }
        }
    }

    /** 整批解析站内路径和 CDN 直链。 */
    private Map<String, Long> batchFileIds(List<BlogMusic> rows) {
        List<String> urls = new ArrayList<>();
        for (BlogMusic row : rows) {
            urls.add(row.getCoverUrl());
            urls.add(row.getAudioUrl());
            urls.add(row.getLyricUrl());
        }
        return fileUrls.musicFileIds(urls);
    }

    /** 查询全部音乐的顺序，需同时具备查询和修改权限。 */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("blog:music:query");
        adminGuard.requireAll("blog:music:update");
        return manualOrderService.snapshot(ManualOrderScope.MUSIC, null);
    }

    /** 保存音乐顺序，校验修改权限和排序范围。 */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("blog:music:update");

        manualOrderService.save(ManualOrderScope.MUSIC, null, orderedIds);
    }
}
