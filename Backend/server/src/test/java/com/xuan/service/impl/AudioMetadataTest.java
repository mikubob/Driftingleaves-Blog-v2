package com.xuan.service.impl;

import com.xuan.client.AliOssClient;
import com.xuan.config.WebJsonConfig;
import com.xuan.constant.DataScope;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.entity.BlogMusic;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.AudioMetadataMapper;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.model.ResourceVersion;
import com.xuan.policy.AudioMetadataExtractor;
import com.xuan.policy.FileContentPolicy;
import com.xuan.policy.FileUrlPolicy;
import com.xuan.policy.MusicAttachmentPolicy;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.properties.ImageProperties;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IFileService;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.store.FileStore;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 检查表单兼容性和音频、曲目、文件引用的共同生命周期。 */
class AudioMetadataTest {

    @TempDir
    Path directory;

    /** 按生产 JSON 配置区分省略、清空和非法覆盖数组。 */
    @Test
    void validatesOverrides() {
        JsonMapper.Builder builder = JsonMapper.builder();
        new WebJsonConfig().webJsonCustomizer().customize(builder);
        JsonMapper json = builder.build();
        String form = """
                {"title":"歌","artist":null,"durationSeconds":null,"coverUrl":null,
                "audioUrl":"https://example.org/a.mp3","lyricUrl":null,"lyricType":null,"sortOrder":0
                """;
        assertTrue(json.readValue(form + "}", MusicWriteDTO.class).isComplete());
        assertFalse(json.readValue(form + ",\"overrideFields\":[]}", MusicWriteDTO.class).isComplete());
        String prefix = form + ",\"album\":null,\"overrideFields\":";
        assertTrue(json.readValue(prefix + "[]}", MusicWriteDTO.class).isComplete());
        for (String invalid : List.of("null", "[null]", "[\"ALBUM\",\"ALBUM\"]", "[\"UNKNOWN\"]")) {
            assertFalse(json.readValue(prefix + invalid + "}", MusicWriteDTO.class).isComplete());
        }
        assertThrows(RuntimeException.class, () -> json.readValue(prefix + "[1]}", MusicWriteDTO.class));
    }

    /** 提交失败时清理原音频和两份派生文件，保留既有文件。 */
    @Test
    void compensatesFailedCommit() throws Exception {
        Path cover = directory.resolve("cover.png");
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", cover.toFile());
        Path path = Files.copy(Path.of("src/test/resources/audio/silent.mp3"), directory.resolve("song.mp3"));
        AudioFile audio = AudioFileIO.read(path.toFile());
        Tag tag = audio.getTagOrCreateAndSetDefault();
        tag.setField(FieldKey.LYRICS, "歌词");
        tag.setField(ArtworkFactory.createArtworkFromFile(cover.toFile()));
        audio.commit();

        FileProperties properties = new FileProperties();
        properties.setLocalRoot(directory);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        FileStore store = new FileStore(properties, new AliOssProperties(), beans.getBeanProvider(AliOssClient.class));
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
        FileContentPolicy policy = new FileContentPolicy(JsonMapper.builder().build());
        FileServiceImpl service = new FileServiceImpl(beans.getBeanProvider(IFileService.class), null, null,
                null, null, mock(IUserService.class), mock(SessionManager.class), mock(AuthorizationProvider.class),
                policy, store, images, null, null, new AudioMetadataExtractor(policy, images), null, null, null);
        MockMultipartFile upload = new MockMultipartFile("file", "song.mp3", "audio/mpeg", Files.readAllBytes(path));
        assertThrows(IllegalStateException.class, () -> service.upload(upload, false, "SONG"));
        try (var paths = Files.walk(directory)) {
            assertEquals(List.of(cover, path), paths.filter(Files::isRegularFile).sorted().toList());
        }
    }

    /** 使用真实本地存储和隔离数据库，测试重新解析不修改已有曲目。 */
    @Test
    void savesAndReparses() throws Exception {
        RelationsMySqlTestDatabase db = RelationsMySqlTestDatabase.connect();
        FileMapper files = db.sessions().getMapper(FileMapper.class);
        MusicMapper tracks = db.sessions().getMapper(MusicMapper.class);
        AudioMetadataMapper metadata = db.sessions().getMapper(AudioMetadataMapper.class);
        UserMapper users = db.sessions().getMapper(UserMapper.class);
        IUserService accounts = mock(IUserService.class);
        SessionManager sessions = mock(SessionManager.class);
        AuthorizationProvider permissions = mock(AuthorizationProvider.class);
        when(accounts.requireCurrent()).thenReturn(1L);
        when(sessions.currentUserId()).thenReturn(1L);
        when(permissions.requireScope(eq(1L), anyString())).thenReturn(DataScope.ALL);

        FileProperties properties = new FileProperties();
        properties.setLocalRoot(directory);
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        FileStore store = new FileStore(properties, new AliOssProperties(),
                beans.getBeanProvider(AliOssClient.class));
        FileReferences references = new FileReferences(files, store);
        JsonMapper json = JsonMapper.builder().build();
        ImageProperties images = new ImageProperties();
        FileContentPolicy policy = new FileContentPolicy(json);
        ObjectProvider<IFileService> proxy = beans.getBeanProvider(IFileService.class);
        FileServiceImpl service = new FileServiceImpl(proxy, files, null, tracks, users, accounts, sessions,
                permissions, policy, store, images, null, db.transaction().getTransactionManager(),
                new AudioMetadataExtractor(policy, images), metadata, references, json);
        beans.registerSingleton("files", service);
        MusicServiceImpl music = new MusicServiceImpl(null, tracks, users, accounts, sessions, permissions, json,
                new MusicAttachmentPolicy(mock(FileUrlPolicy.class)), store, files, references, metadata);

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
            long lyric = initial.getValue().lyricFileId();
            assertEquals(428, assertThrows(BusinessException.class, () -> service.reparse(id, null)).getStatus());
            assertEquals(400, assertThrows(BusinessException.class, () -> service.reparse(id, "*")).getStatus());
            assertEquals(400, assertThrows(BusinessException.class, () -> service.audioMetadata(lyric)).getStatus());
            assertTrue(files.hasReference(lyric));
            assertFalse(tracks.hasPublicFileReference(lyric));
            db.jdbc().update("UPDATE blog_file SET uploader_id = 2 WHERE file_id = ?", id);
            when(permissions.requireScope(1L, "blog:file:upload")).thenReturn(DataScope.SELF);
            assertEquals(404, assertThrows(BusinessException.class,
                    () -> service.reparse(id, initial.getRevision())).getStatus());
            when(permissions.requireScope(1L, "blog:file:query")).thenReturn(DataScope.SELF);
            assertEquals(404, assertThrows(BusinessException.class, () -> service.audioMetadata(id)).getStatus());
            db.jdbc().update("UPDATE blog_file SET uploader_id = 1 WHERE file_id = ?", id);

            // 2. 空数组恢复缓存，主动清空按表序返回，过期版本不能替换曲目。
            String url = "/api/v1/blog/music/files/" + id + "/content";
            MusicCreateDTO request = MusicCreateDTO.builder().title("预览").audioUrl(url)
                    .overrideFields(List.of()).sortOrder(1).status(1).build();
            ResourceVersion<BlogMusic> created = music.create(request);
            long track = created.getValue().getMusicId();
            assertEquals("秋日", created.getValue().getTitle());
            assertEquals("四季", created.getValue().getAlbum());
            assertEquals(id, created.getValue().getAudioFileId());
            assertEquals(List.of(), created.getValue().getOverrideFields());
            assertTrue(tracks.hasPublicFileReference(lyric));
            assertTrue(music.publicItems(new com.xuan.dto.DisplayQueryDTO()).records().stream()
                    .anyMatch(item -> item.getMusicId() == track && "四季".equals(item.getAlbum())));
            MusicWriteDTO manual = MusicWriteDTO.builder().title("手填").audioUrl(url).album("现场")
                    .overrideFields(List.of("LYRIC", "ALBUM", "ARTIST")).sortOrder(1).build();
            var changed = music.update(track, manual, created.getRevision());
            assertNull(changed.getValue().getArtist());
            assertNull(changed.getValue().getLyricUrl());
            assertEquals(List.of("ARTIST", "ALBUM", "LYRIC"), changed.getValue().getOverrideFields());
            assertEquals(412, assertThrows(BusinessException.class,
                    () -> music.update(track, manual, created.getRevision())).getStatus());

            // 3. 旧表单保留专辑及覆盖标志；恢复默认后重新解析只更换缓存引用。
            MusicWriteDTO legacy = MusicWriteDTO.builder().title("旧表单").audioUrl(url).sortOrder(1).build();
            var old = music.update(track, legacy, changed.getRevision());
            assertEquals("现场", old.getValue().getAlbum());
            assertEquals(MusicWriteDTO.FIELDS, old.getValue().getOverrideFields());
            var restored = music.update(track, request, old.getRevision());
            assertEquals(created.getRevision(), restored.getRevision());
            var refreshed = service.reparse(id, initial.getRevision());
            assertNotEquals(initial.getRevision(), refreshed.getRevision());
            assertEquals(412, assertThrows(BusinessException.class,
                    () -> service.reparse(id, initial.getRevision())).getStatus());
            assertEquals(restored.getRevision(), music.detail(track).getRevision());
            assertTrue(tracks.hasPublicFileReference(lyric));
            assertFalse(tracks.hasPublicFileReference(refreshed.getValue().lyricFileId()));
            assertEquals(409, assertThrows(BusinessException.class, () -> service.delete(id)).getStatus());
            references.clear("MUSIC", track);
            tracks.deleteById(track);
            service.delete(id);
            assertNull(metadata.selectById(id));
            assertNull(files.selectById(refreshed.getValue().lyricFileId()));
        });
    }
}
