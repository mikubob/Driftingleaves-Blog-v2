package com.xuan.service.impl;

import com.xuan.exception.BusinessException;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.security.AdminGuard;
import com.xuan.security.AuthorizationProvider;
import com.xuan.service.IUserService;
import com.xuan.session.SessionManager;
import com.xuan.store.FileReferences;
import com.xuan.store.FileStore;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 验证文件引用识别、引用保护和清理失败后的重试。 */
class FileReferencesTest {

    /** 同一图片只记一次，忽略不完整路径和超出范围的id。 */
    @Test
    void matchesCompleteDisplayPaths() {
        String prefix = "/blog/display-images/";
        assertEquals(Set.of(35L, 350L), FileReferences.imageIds(null, prefix + "35?x=1",
                prefix + "350)", prefix + "35", prefix + "4/path", prefix + "5a",
                prefix + "6%2F", prefix + "9223372036854775808"));
    }

    /** 同一文件用于多个来源时，分别清理；展示图片不会获得文章或音乐附件读取权限。 */
    @Test
    void replacesReferencesAndPreservesAttachmentScope() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        FileMapper files = database.sessions().getMapper(FileMapper.class);
        MusicMapper music = database.sessions().getMapper(MusicMapper.class);
        FileReferences references = database.fileReferences();
        database.transaction().executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO blog_file (uploader_id, original_name, object_key, mime_type, size_bytes)
                    VALUES (1, 'test.png', 'publicimage/reference-test.png', 'image/png', 1)
                    """);
            long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            jdbc.update("INSERT INTO blog_music (title, audio_url, cover_url, status) VALUES ('引用测试', 'https://example.org/a.mp3', ?, 0)",
                    "/api/v1/blog/music/files/" + id + "/content");
            long musicId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

            String url = "/api/v1/blog/display-images/" + id;
            references.images("ARTICLE_IMAGE", musicId, url, url);
            references.images("MUSIC_IMAGE", musicId, url);
            assertTrue(files.hasReference(id));
            assertFalse(files.hasArticleFileReference(musicId, id));
            assertFalse(music.hasPublicFileReference(id));

            references.replace("MUSIC", musicId, Set.of(id));
            assertFalse(music.hasPublicFileReference(id));
            jdbc.update("UPDATE blog_music SET status = 1 WHERE music_id = ?", musicId);
            assertTrue(music.hasPublicFileReference(id));
            references.clear("MUSIC", musicId);
            assertFalse(music.hasPublicFileReference(id));

            references.images("ARTICLE_IMAGE", musicId, "https://example.org/image.png");
            assertTrue(files.hasReference(id));
            references.clear("MUSIC_IMAGE", musicId);
            assertFalse(files.hasReference(id));
            files.addPendingDeletion(files.selectById(id));
            files.deleteScoped(id, null);
            assertThrows(BusinessException.class, () -> references.images("MESSAGE", 1L, url));
            assertFalse(files.hasReference(id));
            status.setRollbackOnly();
        });
    }

    /** 文件行已删除时，不能把待清理记录当作展示图片。 */
    @Test
    void rejectsMissingImageBeforeReplacingReferences() {
        FileReferences references = new FileReferences(mock(FileMapper.class), mock(FileStore.class));
        BusinessException failure = assertThrows(BusinessException.class,
                () -> references.images("MESSAGE", 1L, "/blog/display-images/35"));
        assertEquals(404, failure.getStatus());
        assertEquals("NOT_FOUND", failure.getCode());
    }

    /** 在提交后、删除对象前另开事务保存图片，验证回滚和按原id重试。 */
    @Test
    void refusesNewReferenceDuringCleanupAndChecksExistingReferencesOnRetry() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        FileMapper files = database.sessions().getMapper(FileMapper.class);
        FileReferences references = database.fileReferences();
        TransactionTemplate transaction = database.transaction();
        long id = transaction.execute(status -> {
            jdbc.update("""
                    INSERT INTO blog_file (uploader_id, original_name, object_key, mime_type, size_bytes)
                    VALUES (1, 'race.png', 'publicimage/race.png', 'image/png', 1)
                    """);
            return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
        IUserService users = mock(IUserService.class);
        SessionManager session = mock(SessionManager.class);
        when(users.requireCurrent()).thenReturn(1L);
        when(session.currentUserId()).thenReturn(1L);
        FileStore store = mock(FileStore.class);
        UserMapper userMapper = database.sessions().getMapper(UserMapper.class);
        AdminGuard guard = new AdminGuard(userMapper, users, session, mock(AuthorizationProvider.class));
        FileServiceImpl service = new FileServiceImpl(null, files, null, null, guard, session,
                null, store, null, null,
                transaction.getTransactionManager(), null, null, null, null);
        TransactionTemplate writer = new TransactionTemplate(transaction.getTransactionManager());
        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        String url = "/blog/display-images/" + id;
        doAnswer(call -> {
            BusinessException rejected = assertThrows(BusinessException.class, () -> writer.executeWithoutResult(status -> {
                jdbc.update("INSERT INTO blog_music (title, audio_url, cover_url, status) VALUES (?, ?, ?, 0)",
                        "并发引用", "https://example.org/race.mp3", url);
                references.images("MUSIC_IMAGE", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class), url);
            }));
            assertEquals(404, rejected.getStatus());
            throw new BusinessException(503, "SERVICE_UNAVAILABLE", "模拟存储失败");
        }).doNothing().when(store).delete(any());

        BusinessException failed = assertThrows(BusinessException.class,
                () -> transaction.executeWithoutResult(status -> service.delete(id)));
        assertEquals(503, failed.getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM blog_music WHERE cover_url = ?", Integer.class, url));
        assertFalse(files.hasReference(id));
        assertNotNull(files.pendingDeletion(id, null));

        // 模拟旧数据中的引用，解除后才能重试。
        files.addReferences("MESSAGE", Long.toString(id), List.of(id));
        BusinessException conflict = assertThrows(BusinessException.class,
                () -> transaction.executeWithoutResult(status -> service.delete(id)));
        assertEquals(409, conflict.getStatus());
        assertEquals("RESOURCE_IN_USE", conflict.getCode());
        assertTrue(files.hasReference(id));
        references.clear("MESSAGE", id);
        transaction.executeWithoutResult(status -> service.delete(id));
        assertNull(files.pendingDeletion(id, null));
    }
}
