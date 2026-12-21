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

/** 只替换云端 SDK，检查直链、原路径和保存时的文件保护。 */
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

    private FileStorageUtils store() {
        if (oss.isEnabled()) {
            beans.registerSingleton("oss", new AliOssUtil(sdk, oss));
        }
        return new FileStorageUtils(local, oss, beans.getBeanProvider(AliOssUtil.class));
    }

    /** 上传和详情共用同一地址，本地读取仍支持三种历史路径。 */
    @ParameterizedTest
    @ValueSource(strings = {"cdn", "oss", "local"})
    void upload(String mode) throws Exception {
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

    /** 启用音乐时文件记录缺失，不得绕过文件校验。 */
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

    /** 在隔离 MySQL 中保存直链文章和曲目，验证真实引用表和删除限制。 */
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

    private long insert(RelationsMySqlTestDatabase db, String key, String mime, String usage) {
        db.jdbc().update("""
                INSERT INTO blog_file (uploader_id, original_name, storage_type, bucket, object_key,
                    mime_type, upload_usage, size_bytes) VALUES (1, 'test', 'oss', ?, ?, ?, ?, 1)
                """, oss.getBucket(), "site/" + key, mime, usage);
        return db.jdbc().queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }
}
