package com.xuan.service.impl;

import com.aliyun.oss.OSS;
import com.aliyun.oss.model.PutObjectRequest;
import com.xuan.controller.blog.FileController;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.entity.BlogAudioMetadata;
import com.xuan.entity.BlogFile;
import com.xuan.entity.BlogMusic;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.properties.ImageProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.utils.AliOssUtil;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUploadUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.SessionUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 公开文件链接服务测试类 - 验证文件上传、CDN 直链解析与内容文件引用保护的核心业务逻辑与边界场景
 * 覆盖 CDN、私有 OSS 与本地存储上传及分段读取、源站直链拒绝、外部文件忽略、音乐启用前文件校验以及隔离 MySQL 直链引用保存等场景
 */
class PublicFileUrlTest {

    private static final String CDN = "https://cdn.example.com/site/";
    private final OSS sdk = mock(OSS.class);
    private final AliOssProperties oss = new AliOssProperties();
    private final FileProperties local = new FileProperties();
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final JsonMapper json = JsonMapper.builder().build();
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final AuthorizationProvider permissions = mock(AuthorizationProvider.class);
    private final IUserService users = mock(IUserService.class);

    /**
     * 每个测试用例执行前初始化本地临时目录、阿里云 OSS 配置以及管理员会话权限替身
     *
     * @param directory JUnit 提供的临时本地存储目录
     */
    @BeforeEach
    void prepare(@TempDir Path directory) {
        local.setLocalRoot(directory);
        oss.setEnabled(true);
        oss.setEndpoint("https://oss-cn-hangzhou.aliyuncs.com");
        oss.setBucket("test-bucket");
        oss.setRegion("cn-hangzhou");
        oss.setKeyPrefix("site/");
        oss.setCdnDomain("cdn.example.com");
        oss.setAccessKeyId("test");
        oss.setAccessKeySecret("test");
        when(users.requireCurrent()).thenReturn(1L);
        when(sessions.currentUserId()).thenReturn(1L);
        when(permissions.requireScope(eq(1L), anyString())).thenReturn("ALL");
    }

    /**
     * 按当前存储配置装配文件存储工具，启用 OSS 时注册基于模拟 SDK 的阿里云工具 Bean
     *
     * @return 文件存储工具实例
     */
    private FileStorageUtils store() {
        if (oss.isEnabled()) {
            beans.registerSingleton("oss", new AliOssUtil(sdk, oss));
        }
        return new FileStorageUtils(local, oss, beans.getBeanProvider(AliOssUtil.class));
    }

    /**
     * 验证 CDN、无 CDN 私有 OSS 和本地存储三种模式下展示图上传返回地址与详情一致，且本地模式支持三条历史读取路径的 Range 分段下载
     *
     * @param mode 存储运行模式（cdn、oss、local）
     */
    @ParameterizedTest
    @ValueSource(strings = {"cdn", "oss", "local"})
    void upload(String mode) throws Exception {
        // 1. 按存储模式调整 OSS/CDN 开关并构造文件服务及测试图片
        oss.setEnabled(!"local".equals(mode));
        if ("oss".equals(mode)) {
            oss.setCdnDomain("");
        }
        FileMapper files = mock(FileMapper.class);
        BlogFile[] saved = new BlogFile[1];
        when(files.insert(any(BlogFile.class))).thenAnswer(call -> {
            saved[0] = call.getArgument(0);
            saved[0].setFileId(42L);
            return 1;
        });
        when(files.selectById(42L)).thenAnswer(call -> saved[0]);
        PublicSiteProperties sites = new PublicSiteProperties();
        sites.setApiBaseUrl("https://api.example.com/api/v1");
        ImageProperties images = new ImageProperties();
        images.setEnabled(false);
        AdminGuard guard = mock(AdminGuard.class);
        when(guard.requireScope("blog:file:query")).thenReturn("ALL");
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), files, null,
                null, guard, sessions, new FileUploadUtils(json), store(), images, sites,
                mock(PlatformTransactionManager.class), null, null, null);
        beans.registerSingleton("files", service);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes);
        var upload = new MockMultipartFile("file", "leaf.png", "image/png", bytes.toByteArray());

        // 2. 执行展示图上传并校验 OSS 私有 ACL 上传请求与返回地址规则
        String url = service.uploadDisplayImage(upload, "IMAGE").toString();
        BlogFile file = saved[0];
        when(files.scopedFile(42L, null)).thenReturn(file);
        if (oss.isEnabled()) {
            var request = ArgumentCaptor.forClass(PutObjectRequest.class);
            verify(sdk).putObject(request.capture());
            assertEquals("private", request.getValue().getMetadata().getRawMetadata().get("x-oss-object-acl"));
            assertEquals(file.getObjectKey(), request.getValue().getKey());
        }
        if ("cdn".equals(mode)) {
            assertEquals("https://cdn.example.com/" + file.getObjectKey(), url);
            assertEquals(url, service.detail(42L).getUrl());
            file.setBucket("other");
            assertNull(service.detail(42L).getUrl());
            return;
        }
        assertNull(service.detail(42L).getUrl());
        assertEquals("https://api.example.com/api/v1/blog/display-images/42", url);

        // 3. 本地模式下验证展示图、文章附件及后台原图三条历史路径均支持 206 分段读取
        if ("local".equals(mode)) {
            when(files.publicAttachment(eq(7L), eq(42L), any())).thenReturn(file);
            var controller = new FileController(service);
            for (String path : List.of("blog/display-images/42", "blog/articles/7/files/42/content",
                    "admin/files/42/content")) {
                var request = new MockHttpServletRequest("GET", "/api/v1/" + path);
                request.addHeader("Range", "bytes=0-1");
                var response = new MockHttpServletResponse();
                if (path.startsWith("admin")) {
                    new com.xuan.controller.admin.FileController(service).original("42", request, response);
                } else if (path.contains("articles")) {
                    controller.attachment("7", "42", request, response);
                } else {
                    controller.displayImage("42", request, response);
                }
                assertEquals(206, response.getStatus());
                assertEquals(2, response.getContentAsByteArray().length);
            }
        }
    }

    /**
     * 验证文章与音乐链接校验会拒绝 OSS 源站域名直链，同时允许渲染外部 CDN 链接并忽略无站内记录的外链
     */
    @Test
    void rejectsStorageOriginsAndIgnoresExternalFiles() {
        FileMapper files = mock(FileMapper.class);
        FileUrlUtils urls = new FileUrlUtils(local, oss, files);
        var articles = urls;
        for (String host : List.of("oss-cn-hangzhou.aliyuncs.com", "test-bucket.oss-cn-hangzhou.aliyuncs.com")) {
            String url = "https://" + host + "/site/image/a.png";
            assertThrows(BusinessException.class, () -> articles.inspect(null, "![](" + url + ")", null));
            assertThrows(BusinessException.class, () -> urls.normalizeMusicUrl(url));
        }
        String image = CDN + "image/b.png";
        assertTrue(articles.render(7L, "![](" + image + ")", image).contains(image));
        verifyNoInteractions(files);
        String external = CDN + "audio/missing.mp3";
        assertEquals(external, urls.normalizeMusicUrl(external));
        assertTrue(urls.musicFileIds(List.of(external)).isEmpty());
        assertEquals(Set.of(2L), articles.inspect(7L,
                "![图](/api/v1/blog/articles/7/files/2/content)", CDN + "image/missing.png").fileIds());
    }

    /**
     * 验证批量启用音乐时若对应的云端音频文件对象不存在，直接返回 409 状态冲突且阻止启用
     */
    @Test
    void rejectsMissingFileBeforeEnabling() {
        var tracks = mock(MusicMapper.class);
        var files = mock(FileMapper.class);
        var urls = new FileUrlUtils(local, oss, files);
        var guard = new AdminGuard(users, sessions, permissions);
        var store = store();
        var music = new MusicServiceImpl(null, tracks, guard, users, sessions, permissions, json,
                store, files, urls, null);
        BlogMusic changed = new BlogMusic();
        changed.setAudioUrl(CDN + "audio/new.mp3");
        when(tracks.selectByIds(List.of(1L))).thenReturn(List.of(changed));
        when(files.ossFiles(oss.getBucket(), List.of("site/audio/new.mp3")))
                .thenReturn(List.of(BlogFile.builder().fileId(2L).objectKey("site/audio/new.mp3").build()));
        assertEquals(409, assertThrows(BusinessException.class,
                () -> music.changeStatusBatch(List.of("1"), 1)).getStatus());
    }

    /**
     * 验证在隔离 MySQL 中保存包含 CDN 直链的文章与音乐时，正确维护真实文件引用关系并在被引用期间禁止删除对应文件
     */
    @Test
    void savesCdnReferences() throws Exception {
        var db = RelationsMySqlTestDatabase.connect();
        var files = db.sessions().getMapper(FileMapper.class);
        var tracks = db.sessions().getMapper(MusicMapper.class);
        var metadata = db.sessions().getMapper(AudioMetadataMapper.class);
        var guard = new AdminGuard(users, sessions, permissions);
        var urls = new FileUrlUtils(local, oss, files);
        var store = store();
        var refs = urls;
        var service = new FileServiceImpl(null, files, null, tracks, guard, sessions, null,
                store, null, null, db.transaction().getTransactionManager(), null, metadata, refs);
        var articles = new ArticleServiceImpl(db.sessions().getMapper(ArticleMapper.class), null,
                null, null, guard, null, null, users, sessions, permissions,
                store, refs);
        var music = new MusicServiceImpl(null, tracks, guard, users, sessions, permissions, json,
                store, files, refs, metadata);
        when(sdk.doesObjectExist(eq(oss.getBucket()), anyString())).thenReturn(true);
        db.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 插入 OSS 文件测试数据并验证用户头像与文章封面、正文直链引用及删除保护
            long audio = insert(db, "audio/a.mp3", "audio/mpeg", "SONG");
            long cover = insert(db, "image/b.png", "image/png", "MUSIC_COVER");
            long lyric = insert(db, "lyric/c.lrc", "text/plain", "LYRIC");
            long image = insert(db, "publicimage/d.png", "image/png", "IMAGE");
            refs.images("USER", 1L, CDN + "publicimage/d.png");
            assertTrue(files.hasReference(image));
            var draft = new ArticleWriteDTO();
            draft.setSlug("cdn-draft");
            draft.setTitle("直链草稿");
            draft.setCoverUrl(CDN + "image/b.png");
            draft.setMarkdownContent("![正文](" + CDN + "publicimage/d.png)");
            var saved = articles.create(draft);
            assertEquals(draft.getCoverUrl(), saved.getCoverUrl());
            assertEquals(draft.getMarkdownContent(), saved.getMarkdownContent());
            assertTrue(files.hasArticleFileReference(saved.getArticleId(), cover));
            assertTrue(files.hasArticleFileReference(saved.getArticleId(), image));
            assertEquals(409, assertThrows(BusinessException.class, () -> service.delete(cover)).getStatus());

            // 2. 写入音频元数据并创建曲目，验证继承元数据直链及覆写字段后的状态切换
            metadata.insert(BlogAudioMetadata.builder().audioFileId(audio).title("曲目").parseStatus("READY")
                    .parserVersion("test").parsedAt(java.time.LocalDateTime.now()).coverFileId(cover)
                    .lyricFileId(lyric).lyricType("lrc").build());
            var preview = service.audioMetadata(audio);
            assertEquals(CDN + "image/b.png", preview.getCoverUrl());
            assertEquals(CDN + "lyric/c.lrc", preview.getLyricUrl());
            var song = new MusicCreateDTO();
            song.setAudioUrl(CDN + "audio/a.mp3");
            song.setOverrideFields(List.of());
            song.setStatus(1);
            song.setSortOrder(1);
            var created = music.create(song);
            assertEquals(audio, created.getAudioFileId());
            assertEquals(song.getAudioUrl(), created.getAudioUrl());
            assertEquals(preview.getCoverUrl(), created.getCoverUrl());
            assertEquals(preview.getLyricUrl(), created.getLyricUrl());
            song.setOverrideFields(List.of("COVER", "LYRIC"));
            music.update(created.getMusicId(), song);

            // 3. 验证曲目禁用时不可公开访问、重新启用后三个关联文件均可访问且禁止删除
            List<String> selected = List.of(created.getMusicId().toString());
            music.changeStatusBatch(selected, 0);
            assertNull(tracks.publicFile(audio));
            music.changeStatusBatch(selected, 1);
            for (long id : List.of(audio, cover, lyric)) {
                assertEquals(id, tracks.publicFile(id).getFileId());
                assertEquals(409, assertThrows(BusinessException.class, () -> service.delete(id)).getStatus());
            }
        });
    }

    /**
     * 向隔离测试库插入一条 OSS 类型文件记录并返回自增主键
     *
     * @param db 隔离 MySQL 测试数据库实例
     * @param key 相对前缀的对象路径
     * @param mime 文件 MIME 类型
     * @param usage 上传用途标识
     * @return 新插入文件的自增主键 ID
     */
    private long insert(RelationsMySqlTestDatabase db, String key, String mime, String usage) {
        db.jdbc().update("""
                INSERT INTO blog_file (uploader_id, original_name, storage_type, bucket, object_key,
                    mime_type, upload_usage, size_bytes) VALUES (1, 'test', 'oss', ?, ?, ?, ?, 1)
                """, oss.getBucket(), "site/" + key, mime, usage);
        return db.jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
