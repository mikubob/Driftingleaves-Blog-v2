package com.xuan.service.impl;

import com.xuan.config.WebMvcConfiguration;
import com.xuan.constant.AuthConstant;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.entity.BlogMusic;
import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.properties.ImageProperties;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.utils.AliOssUtil;
import com.xuan.utils.AudioMetadataUtils;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUploadUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.SessionUtils;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.images.ArtworkFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 音频元数据服务测试类 - 验证音频上传解析与音乐曲目服务实现类的核心业务逻辑与边界场景
 * 覆盖曲目覆写字段 JSON 校验、上传提交失败后的派生文件补偿清理，以及音频元数据保存、权限隔离与重新解析等场景
 */
class AudioMetadataTest {

    @TempDir
    Path directory;

    /**
     * 验证按生产 JSON 序列化配置反序列化曲目表单时，能正确区分字段省略、合法空覆写及非法覆写数组
     */
    @Test
    void validatesOverrides() {
        // 1. 按生产 WebMvc 配置构建 JsonMapper
        JsonMapper.Builder builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        JsonMapper json = builder.build();
        String form = """
                {"title":"歌","artist":null,"durationSeconds":null,"coverUrl":null,
                "audioUrl":"https://example.org/a.mp3","lyricUrl":null,"lyricType":null,"sortOrder":0
                """;

        // 2. 验证缺失必填键时表单不完整，提供空覆写数组时校验通过
        assertFalse(json.readValue(form + ",\"album\":null}", MusicWriteDTO.class).isComplete());
        assertFalse(json.readValue(form + ",\"overrideFields\":[]}", MusicWriteDTO.class).isComplete());
        String prefix = form + ",\"album\":null,\"overrideFields\":";
        assertTrue(json.readValue(prefix + "[]}", MusicWriteDTO.class).isComplete());

        // 3. 验证空数组值、含空元素、重复字段、未知字段及非字符串元素均判定非法
        for (String invalid : List.of("null", "[null]", "[\"ALBUM\",\"ALBUM\"]", "[\"UNKNOWN\"]")) {
            assertFalse(json.readValue(prefix + invalid + "}", MusicWriteDTO.class).isComplete());
        }
        assertFalse(json.readValue(prefix + "[1]}", MusicWriteDTO.class).isComplete());
    }

    /**
     * 验证音频上传数据库提交失败时，能补偿清理原音频及派生封面与歌词文件，且不误删既有文件
     */
    @Test
    void compensatesFailedCommit() throws Exception {
        // 1. 准备带内嵌封面和歌词标签的测试音频文件
        Path cover = directory.resolve("cover.png");
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", cover.toFile());
        Path path = Files.copy(Path.of("src/test/resources/audio/silent.mp3"), directory.resolve("song.mp3"));
        AudioFile audio = AudioFileIO.read(path.toFile());
        Tag tag = audio.getTagOrCreateAndSetDefault();
        tag.setField(FieldKey.LYRICS, "歌词");
        tag.setField(ArtworkFactory.createArtworkFromFile(cover.toFile()));
        audio.commit();

        // 2. 配置本地存储与必定失败的提交替身，断言提交前已落盘主文件与两份派生文件
        FileProperties properties = new FileProperties();
        properties.setLocalRoot(directory);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        FileStorageUtils store = new FileStorageUtils(properties, new AliOssProperties(), beans.getBeanProvider(AliOssUtil.class));
        IFileService failing = mock(IFileService.class);
        doAnswer(call -> {
            assertEquals(2, call.getArgument(3, List.class).size());
            try (var paths = Files.walk(directory)) {
                assertEquals(5, paths.filter(Files::isRegularFile).count());
            }
            throw new IllegalStateException("模拟数据库提交失败");
        }).when(failing).commitUpload(any(), any(), any(), any());
        beans.registerSingleton("files", failing);
        ImageProperties images = new ImageProperties();
        images.setEnabled(false);
        FileUploadUtils policy = new FileUploadUtils(JsonMapper.builder().build());
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), null, null,
                null, mock(AdminGuard.class), mock(SessionUtils.class),
                policy, store, images, null, null, new AudioMetadataUtils(policy, images), null, null);
        MockMultipartFile upload = new MockMultipartFile("file", "song.mp3", "audio/mpeg", Files.readAllBytes(path));

        // 3. 执行上传并确认抛出异常后磁盘仅剩余原本的两个测试素材文件
        assertThrows(IllegalStateException.class, () -> service.upload(upload, false, "SONG"));
        try (var paths = Files.walk(directory)) {
            assertEquals(List.of(cover, path), paths.filter(Files::isRegularFile).sorted().toList());
        }
    }

    /**
     * 验证结合真实本地存储与隔离数据库时，音频元数据提取、权限隔离、曲目覆写以及重新解析不影响既有曲目引用的完整生命周期
     */
    @Test
    void savesAndReparses() throws Exception {
        RelationsMySqlTestDatabase db = RelationsMySqlTestDatabase.connect();
        FileMapper files = db.sessions().getMapper(FileMapper.class);
        MusicMapper tracks = db.sessions().getMapper(MusicMapper.class);
        AudioMetadataMapper metadata = db.sessions().getMapper(AudioMetadataMapper.class);
        UserMapper users = db.sessions().getMapper(UserMapper.class);
        IUserService accounts = mock(IUserService.class);
        SessionUtils sessions = mock(SessionUtils.class);
        AuthorizationProvider permissions = mock(AuthorizationProvider.class);
        when(accounts.requireCurrent()).thenReturn(1L);
        when(sessions.currentUserId()).thenReturn(1L);
        when(permissions.requireScope(eq(1L), anyString())).thenReturn(AuthConstant.SCOPE_ALL);

        FileProperties properties = new FileProperties();
        properties.setLocalRoot(directory);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        FileStorageUtils store = new FileStorageUtils(properties, new AliOssProperties(),
                beans.getBeanProvider(AliOssUtil.class));
        FileUrlUtils urls = new FileUrlUtils(properties, new AliOssProperties(), files);
        FileUrlUtils references = urls;
        JsonMapper json = JsonMapper.builder().build();
        ImageProperties images = new ImageProperties();
        FileUploadUtils policy = new FileUploadUtils(json);
        ObjectProvider<IFileService> proxy = beans.getBeanProvider(IFileService.class);
        AdminGuard guard = new AdminGuard(accounts, sessions, permissions);
        FileServiceImpl service = new FileServiceImpl(proxy, files, null, tracks, guard, sessions,
                policy, store, images, null, db.transaction().getTransactionManager(),
                new AudioMetadataUtils(policy, images), metadata, references);
        beans.registerSingleton("files", service);
        MusicServiceImpl music = new MusicServiceImpl(null, tracks, guard, accounts, sessions, permissions, json,
                store, files, references, metadata);

        Path path = Files.copy(Path.of("src/test/resources/audio/silent.mp3"), directory.resolve("song.mp3"));
        AudioFile audio = AudioFileIO.read(path.toFile());
        Tag tag = audio.getTagOrCreateAndSetDefault();
        tag.setField(FieldKey.TITLE, "秋日");
        tag.setField(FieldKey.ARTIST, "林间");
        tag.setField(FieldKey.ALBUM, "四季");
        tag.setField(FieldKey.LYRICS, "秋日");
        audio.commit();
        MockMultipartFile upload = new MockMultipartFile("file", "song.mp3", "audio/mpeg", Files.readAllBytes(path));

        db.transaction().executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 1. 仅缓存引用不能公开文件，任一权限限制为本人时都要限制上传者。
            long id = service.upload(upload, false, "SONG").getFileId();
            var initial = service.audioMetadata(id);
            long lyric = initial.getLyricFileId();
            assertEquals("/api/v1/blog/music/files/" + lyric + "/content", initial.getLyricUrl());
            assertEquals(400, assertThrows(BusinessException.class, () -> service.audioMetadata(lyric)).getStatus());
            assertTrue(files.hasReference(lyric));
            assertNull(tracks.publicFile(lyric));
            db.jdbc().update("UPDATE blog_file SET uploader_id = 2 WHERE file_id = ?", id);
            when(permissions.requireScope(1L, "blog:file:upload")).thenReturn(AuthConstant.SCOPE_SELF);
            assertEquals(404, assertThrows(BusinessException.class,
                    () -> service.reparse(id)).getStatus());
            when(permissions.requireScope(1L, "blog:file:query")).thenReturn(AuthConstant.SCOPE_SELF);
            assertEquals(404, assertThrows(BusinessException.class, () -> service.audioMetadata(id)).getStatus());
            db.jdbc().update("UPDATE blog_file SET uploader_id = 1 WHERE file_id = ?", id);

            // 2. 空数组恢复缓存，主动清空按表序返回。
            String url = "/api/v1/blog/music/files/" + id + "/content";
            MusicCreateDTO request = new MusicCreateDTO();
            request.setTitle("预览");
            request.setAudioUrl(url);
            request.setOverrideFields(List.of());
            request.setSortOrder(1);
            request.setStatus(1);
            BlogMusic created = music.create(request);
            long track = created.getMusicId();
            assertEquals("秋日", created.getTitle());
            assertEquals("四季", created.getAlbum());
            assertEquals(id, created.getAudioFileId());
            assertEquals(List.of(), created.getOverrideFields());
            db.jdbc().update("UPDATE blog_music SET override_fields = NULL WHERE music_id = ?", track);
            assertEquals(List.of(), music.detail(track).getOverrideFields());
            assertNotNull(tracks.publicFile(lyric));
            assertTrue(music.publicItems(new com.xuan.dto.PageQueryDTO()).records().stream()
                    .anyMatch(item -> item.getMusicId() == track && "四季".equals(item.getAlbum())));
            MusicWriteDTO manual = new MusicWriteDTO();
            manual.setTitle("手填");
            manual.setAudioUrl(url);
            manual.setAlbum("现场");
            manual.setOverrideFields(List.of("LYRIC", "ALBUM", "ARTIST"));
            manual.setSortOrder(1);
            var changed = music.update(track, manual);
            assertNull(changed.getArtist());
            assertNull(changed.getLyricUrl());
            assertEquals(List.of("ARTIST", "ALBUM", "LYRIC"), changed.getOverrideFields());

            // 3. 恢复默认后重新解析只更换缓存引用。
            assertEquals(List.of(), music.update(track, request).getOverrideFields());
            var refreshed = service.reparse(id);
            assertNotNull(tracks.publicFile(lyric));
            assertNull(tracks.publicFile(refreshed.getLyricFileId()));
            assertEquals(409, assertThrows(BusinessException.class, () -> service.delete(id)).getStatus());
            references.clear("MUSIC", track);
            tracks.deleteById(track);
            service.delete(id);
            assertNull(metadata.selectById(id));
            assertNull(files.selectById(refreshed.getLyricFileId()));
        });
    }
}
