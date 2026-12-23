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

/**
 * 音乐服务实现类
 * 合并音频解析结果与手动填写的曲目信息，保存时同步维护媒体文件和封面引用。
 */
@Service
@RequiredArgsConstructor
public class MusicServiceImpl implements IMusicService {

    /**
     * 通用手动排序服务，用于读取和保存曲目展示顺序
     */
    private final ManualOrderService manualOrderService;

    /**
     * 音乐数据访问层，负责曲目的查询、写入与批量状态维护
     */
    private final MusicMapper musicMapper;

    /**
     * 后台权限守卫，用于校验音乐模块各项全量管理权限
     */
    private final AdminGuard adminGuard;

    /**
     * 用户服务，用于在校验站内媒体引用权限时获取当前登录账号 ID
     */
    private final IUserService userService;

    /**
     * 会话工具类，用于读取当前 Token 并校验会话活跃状态
     */
    private final SessionUtils sessionUtils;

    /**
     * 权限提供器，用于查询当前账号在文件模块上的查询范围
     */
    private final AuthorizationProvider authorizationProvider;

    /**
     * JSON 序列化工具，用于编解码曲目手动覆盖字段列表
     */
    private final JsonMapper jsonMapper;

    /**
     * 文件存储工具类，用于生成派生文件 CDN 地址及探测存储对象可用性
     */
    private final FileStorageUtils fileStorageUtils;

    /**
     * 文件数据访问层，用于在数据权限范围内校验被引用的媒体文件
     */
    private final FileMapper fileMapper;

    /**
     * 文件引用工具类，用于解析站内媒体地址、批量加载文件及维护曲目文件引用关系
     */
    private final FileUrlUtils fileUrls;

    /**
     * 音频元数据数据访问层，用于读取已解析的音频标签与默认封面、歌词关联
     */
    private final AudioMetadataMapper metadataMapper;

    /**
     * 分页查询公开展示中的音乐曲目列表并写入缓存
     *
     * @param query 分页查询条件
     * @return 公开音乐曲目分页结果
     */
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

    /**
     * 分页查询后台音乐曲目列表，并为每条记录回填规范化的覆盖字段集合
     *
     * @param query 关键字、状态与分页筛选条件
     * @return 后台音乐曲目分页结果
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<BlogMusic> listItems(KeywordStatusQueryDTO query) {
        adminGuard.requireAll("blog:music:query");
        Page<BlogMusic> pagination = new Page<>(query.getPage(), query.getPageSize());
        IPage<BlogMusic> result = musicMapper.resourcePage(pagination, query);
        result.getRecords().forEach(this::loadOverrides);
        return PageResult.from(result);
    }

    /**
     * 根据 ID 查询后台音乐曲目详情
     *
     * @param id 音乐曲目 ID
     * @return 填充了覆盖字段列表的曲目详情实体
     */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BlogMusic detail(long id) {
        adminGuard.requireAll("blog:music:query");
        BlogMusic row = requireItem(musicMapper.selectById(id));
        return profile(row);
    }

    /**
     * 新增音乐曲目并清除公开音乐缓存
     * 曲目主体与媒体附件、封面图片两类文件引用在同一事务内保存
     *
     * @param request 音乐创建参数
     * @return 创建后的曲目详情实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.CREATE, target = "blog:music", permission = "blog:music:create")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public BlogMusic create(MusicCreateDTO request) {
        // 1. 规范化媒体地址并校验后台全量创建权限
        validate(request);
        adminGuard.requireAll("blog:music:create");

        // 2. 加载站内媒体与音频元数据默认值，完整校验文件权限、类型及存储可用性
        MusicFiles files = loadFiles(request);
        validateFiles(files.attachments(), request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(),
                request.getLyricType(), true);

        // 3. 组装曲目字段并写入数据库，展示状态取创建请求参数
        BlogMusic row = new BlogMusic();
        assign(row, request, files.attachments().get(request.getAudioUrl()));
        row.setStatus(request.getStatus());
        musicMapper.insert(row);

        // 4. 分别登记媒体附件与封面展示图片引用，回查完整曲目资料返回
        replaceReferences(row.getMusicId(), files);
        BlogMusic created = musicMapper.selectById(row.getMusicId());
        return profile(created);
    }

    /**
     * 更新音乐曲目资料并清除公开音乐缓存
     * 任一附件权限、类型或存储可用性校验失败时整笔事务回滚
     *
     * @param id 音乐曲目 ID
     * @param request 音乐更新参数
     * @return 更新后的曲目详情实体
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.UPDATE, target = "blog:music", permission = "blog:music:update", targetIdArgument = 0)
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public BlogMusic update(long id, MusicWriteDTO request) {
        // 1. 规范化媒体地址、校验更新权限并加载站内文件与元数据默认值
        validate(request);
        adminGuard.requireAll("blog:music:update");
        MusicFiles files = loadFiles(request);
        BlogMusic row = musicMapper.selectById(id);

        // 2. 确认目标曲目存在后，校验最终生效的媒体附件权限、类型及对象存储可用性
        requireItem(row);
        validateFiles(files.attachments(), request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl(),
                request.getLyricType(), true);

        // 3. 更新曲目可编辑字段，保留既有展示状态
        assign(row, request, files.attachments().get(request.getAudioUrl()));
        musicMapper.replace(row);

        // 4. 替换媒体附件与封面图片两类引用，回查最新曲目资料返回
        replaceReferences(row.getMusicId(), files);
        BlogMusic updated = musicMapper.selectById(id);
        return profile(updated);
    }

    /**
     * 分别替换曲目的媒体附件引用与封面展示图片引用
     * 删除曲目时按相同的引用类型对应清理
     *
     * @param musicId 曲目 ID
     * @param files 已解析的曲目关联文件集合
     */
    private void replaceReferences(long musicId, MusicFiles files) {
        fileUrls.replace("MUSIC", musicId, new TreeSet<>(files.attachments().values()));
        fileUrls.replace("MUSIC_IMAGE", musicId, files.images());
    }

    /**
     * 规范化并校验曲目的封面、音频与歌词地址
     * 外部链接仅做格式规范化与校验入库，不发起服务端内容抓取
     *
     * @param request 音乐写入参数
     */
    private void validate(MusicWriteDTO request) {
        request.setCoverUrl(fileUrls.normalizeMusicUrl(request.getCoverUrl()));
        request.setAudioUrl(fileUrls.normalizeMusicUrl(request.getAudioUrl()));
        request.setLyricUrl(fileUrls.normalizeMusicUrl(request.getLyricUrl()));
    }

    /**
     * 曲目关联文件分组记录，区分音乐媒体附件与封面展示图片以便分别登记引用
     *
     * @param attachments URL 到站内媒体文件 ID 的映射
     * @param images 封面中引用的公开展示图片 ID 集合
     */
    private record MusicFiles(Map<String, Long> attachments, Set<Long> images) {
    }

    /**
     * 解析曲目涉及的站内媒体文件与封面展示图片，并按未覆盖字段合入音频元数据默认值
     *
     * @param request 音乐写入参数
     * @return 解析并合并默认值后的曲目文件集合
     */
    private MusicFiles loadFiles(MusicWriteDTO request) {
        // 1. 清空未勾选手动覆盖的封面与歌词地址，防止前端旧预览值覆盖音频元数据默认值
        List<String> overrides = request.getOverrideFields();
        if (!overrides.contains("COVER")) {
            request.setCoverUrl(null);
        }
        if (!overrides.contains("LYRIC")) {
            request.setLyricUrl(null);
            request.setLyricType(null);
        }

        // 2. 提取手选的站内媒体文件 ID 与封面展示图片 ID，汇总待加载文件集合
        Map<String, Long> ids = fileUrls.musicFileIds(
                Arrays.asList(request.getCoverUrl(), request.getAudioUrl(), request.getLyricUrl()));
        Set<Long> imageIds = FileUrlUtils.imageIds(request.getCoverUrl());
        TreeSet<Long> pending = new TreeSet<>(ids.values());
        pending.addAll(imageIds);

        // 3. 若音频为站内文件，预检其访问权限和类型，再读取音频元数据中未覆盖的派生封面与歌词 ID
        Long audioId = ids.get(request.getAudioUrl());
        BlogAudioMetadata metadata = null;
        if (audioId != null) {
            // 预检阶段仅验证权限与类型，避免在最终校验前重复探测对象存储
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

        // 4. 批量加载文件记录生成默认元数据视图，补齐未覆盖字段后返回最终文件引用分组
        Map<Long, BlogFile> records = fileUrls.loadFiles(pending);
        AudioMetadataVO defaults = AudioMetadataVO.from(audioId, metadata,
                id -> fileStorageUtils.cdnUrl(records.get(id)));
        applyDefaults(request, defaults, ids);
        return new MusicFiles(ids, fileUrls.displayFiles(imageIds, records));
    }

    /**
     * 仅从音频元数据缓存向未手动覆盖的字段填入默认值
     * 前端预览值与历史保存值均不能替代服务端解析的元数据默认值
     *
     * @param request 音乐写入参数
     * @param defaults 从音频元数据生成的默认值视图
     * @param ids URL 到站内文件 ID 的映射，用于补充默认封面与歌词引用
     */
    private void applyDefaults(MusicWriteDTO request, AudioMetadataVO defaults, Map<String, Long> ids) {
        // 1. 按覆盖字段配置补齐曲目标题、歌手、专辑与时长，未覆盖标题且元数据无标题时报错
        List<String> overrides = request.getOverrideFields();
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

        // 2. 仅为实际生效的默认封面和歌词登记文件引用，歌词地址与格式成对替换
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

    /**
     * 校验曲目引用的站内封面、音频与歌词文件的权限、用途类型及可选存储可用性
     * 通过开关控制是否探测对象存储，避免在同一事务内重复执行外部存储检查
     *
     * @param ids URL 到站内文件 ID 的映射
     * @param coverUrl 封面地址
     * @param audioUrl 音频地址
     * @param lyricUrl 歌词地址
     * @param lyricType 歌词文件格式后缀
     * @param checkAvailability 是否探测底层存储对象可用性
     */
    private void validateFiles(Map<String, Long> ids, String coverUrl, String audioUrl, String lyricUrl,
            String lyricType, boolean checkAvailability) {
        List<String> urls = Arrays.asList(coverUrl, audioUrl, lyricUrl);
        for (int index = 0; index < urls.size(); index++) {
            // 1. 非站内文件链接跳过站内文件权限与存储校验
            Long id = ids.get(urls.get(index));
            if (id == null) {
                continue;
            }

            // 2. 复核当前会话及文件查询权限范围，确认目标文件对操作人可见
            long actor = userService.requireCurrent();
            sessionUtils.requireActive(sessionUtils.currentToken(), actor);
            String scope = authorizationProvider.requireScope(actor, "blog:file:query");
            BlogFile file = fileMapper.scopedFile(id, AuthConstant.SCOPE_ALL.equals(scope) ? null : actor);
            if (file == null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST.value(), ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.REFERENCED_FILE_NOT_ACCESSIBLE);
            }

            // 3. 校验文件 MIME 类型、上传用途或歌词扩展名匹配，并按需确认存储对象可用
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

    /**
     * 将允许修改的请求字段写入音乐实体，显式保留空值覆盖语义
     *
     * @param row 待更新的音乐实体
     * @param request 音乐写入参数
     * @param audioId 关联的站内音频文件 ID，外链音频为 null
     */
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

    /**
     * 校验音乐曲目是否存在，调用前必须先完成权限校验
     *
     * @param row 查询到的音乐实体
     * @return 非空的音乐实体
     */
    private BlogMusic requireItem(BlogMusic row) {
        if (row == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND.value(), ErrorCodeConstant.NOT_FOUND, MessageConstant.PROFILE_NOT_FOUND);
        }
        return row;
    }

    /**
     * 反序列化并按固定顺序回填覆盖字段列表，数据库为空时表示全部使用音频元数据默认值
     *
     * @param row 音乐曲目实体
     */
    private void loadOverrides(BlogMusic row) {
        String json = row.getOverrideFieldsJson();
        List<String> stored = json == null ? List.of() : Arrays.asList(jsonMapper.readValue(json, String[].class));
        row.setOverrideFields(MusicWriteDTO.FIELDS.stream().filter(stored::contains).toList());
    }

    /**
     * 整理曲目返回视图，补齐覆盖字段集合
     *
     * @param row 音乐曲目实体
     * @return 补齐覆盖字段后的音乐曲目实体
     */
    private BlogMusic profile(BlogMusic row) {
        loadOverrides(row);
        return row;
    }

    /**
     * 批量删除音乐曲目并清除公开音乐缓存
     * 核对删除条数，任一缺失则整批回滚；清理曲目两类文件引用但保留底层文件记录本身
     *
     * @param items 待删除的音乐曲目 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_DELETE, target = "blog:music", permission = "blog:music:delete")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void deleteBatch(List<String> items) {
        // 1. 校验删除权限、解析排序 ID 并执行批量删除，核对全部目标均被删除
        adminGuard.requireAll("blog:music:delete");
        List<Long> ids = BatchUtils.ids(items);
        BatchUtils.requireCount(ids, musicMapper.deleteByIds(ids), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 清理每个曲目关联的媒体附件和封面图片引用，保留底层文件本身
        for (long id : ids) {
            fileUrls.clear("MUSIC", id);
            fileUrls.clear("MUSIC_IMAGE", id);
        }
    }

    /**
     * 批量修改音乐曲目启用或停用状态并清除公开音乐缓存
     * 目标状态为启用时，会整批复核所有关联站内文件的存在性、权限、类型与存储可用性
     *
     * @param items 选中的音乐曲目 ID 列表
     * @param status 目标状态值
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.BATCH_STATUS, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void changeStatusBatch(List<String> items, int status) {
        // 1. 校验修改权限，加载并核对全部目标曲目存在
        adminGuard.requireAll("blog:music:update");
        List<Long> sorted = BatchUtils.ids(items);
        List<BlogMusic> rows = musicMapper.selectByIds(sorted);
        BatchUtils.requireCount(sorted, rows.size(), MessageConstant.PROFILE_NOT_FOUND);

        // 2. 批量启用时，先检查所有被引用的站内文件均未失效，再逐曲目校验附件权限与存储可用性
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

        // 3. 全部校验通过后，仅更新状态发生变化的曲目记录
        for (BlogMusic row : rows) {
            if (row.getStatus() != status) {
                musicMapper.updateStatus(row.getMusicId(), status);
                row.setStatus(status);
            }
        }
    }

    /**
     * 整批汇总并解析多条曲目的站内媒体路径及 CDN 直链对应的文件 ID
     *
     * @param rows 待检查的音乐曲目列表
     * @return URL 到站内文件 ID 的映射
     */
    private Map<String, Long> batchFileIds(List<BlogMusic> rows) {
        List<String> urls = new ArrayList<>();
        for (BlogMusic row : rows) {
            urls.add(row.getCoverUrl());
            urls.add(row.getAudioUrl());
            urls.add(row.getLyricUrl());
        }
        return fileUrls.musicFileIds(urls);
    }

    /**
     * 查询全部音乐曲目的手动排序快照
     * 要求同时具备音乐查询与修改全量权限
     *
     * @return 完整音乐排序项列表
     */
    @Override
    public List<ManualOrderVO> manualOrder() {
        adminGuard.requireAll("blog:music:query");
        adminGuard.requireAll("blog:music:update");
        return manualOrderService.snapshot(ManualOrderScope.MUSIC, null);
    }

    /**
     * 保存全部音乐曲目的手动排序结果并清除公开音乐缓存
     *
     * @param orderedIds 按新顺序排列的完整曲目 ID 列表
     */
    @Override
    @Transactional
    @OperationLog(type = OperationLogType.SORT_ORDER, target = "blog:music", permission = "blog:music:update")
    @CacheEvict(cacheNames = CacheConstant.MUSIC, allEntries = true)
    public void saveManualOrder(List<String> orderedIds) {
        adminGuard.requireAll("blog:music:update");

        manualOrderService.save(ManualOrderScope.MUSIC, null, orderedIds);
    }
}
