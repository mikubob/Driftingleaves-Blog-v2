package com.xuan.service.impl;

import com.xuan.exception.BusinessException;
import com.xuan.handler.AdminGuard;
import com.xuan.handler.AuthorizationProvider;
import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AliOssProperties;
import com.xuan.service.IUserService;
import com.xuan.utils.FileStorageUtils;
import com.xuan.utils.FileUrlUtils;
import com.xuan.utils.SessionUtils;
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

/**
 * 文件引用与链接工具测试类 - 验证文件引用提取、多来源引用隔离与删除清理的核心业务逻辑与边界场景
 * 覆盖展示图路径正则匹配、多业务来源引用替换与权限隔离、缺失文件拦截以及并发引用冲突与待删除重试等场景
 */
class FileUrlUtilsTest {

    /**
     * 验证提取展示图 ID 时自动去重，并忽略截断路径、含非法后缀及溢出长整型范围的编号
     */
    @Test
    void matchesCompleteDisplayPaths() {
        String prefix = "/blog/display-images/";
        assertEquals(Set.of(35L, 350L), FileUrlUtils.imageIds(null, prefix + "35?x=1",
                prefix + "350)", prefix + "35", prefix + "4/path", prefix + "5a",
                prefix + "6%2F", prefix + "9223372036854775808"));
    }

    /**
     * 验证同一文件被多个来源引用时独立维护生命周期，展示图引用不会赋予文章或公开音乐附件访问权限
     */
    @Test
    void replacesReferencesAndPreservesAttachmentScope() throws Exception {
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        FileMapper files = database.sessions().getMapper(FileMapper.class);
        MusicMapper music = database.sessions().getMapper(MusicMapper.class);
        FileUrlUtils references = database.fileUrls();
        database.transaction().executeWithoutResult(status -> {
            // 1. 插入测试文件与未发布音乐记录，并分别绑定展示图多来源引用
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
            assertNull(music.publicFile(id));

            // 2. 切换为音乐附件引用并发布音乐，验证公开音乐文件查询随引用与状态变化而生效或失效
            references.replace("MUSIC", musicId, Set.of(id));
            assertNull(music.publicFile(id));
            jdbc.update("UPDATE blog_music SET status = 1 WHERE music_id = ?", musicId);
            assertNotNull(music.publicFile(id));
            references.clear("MUSIC", musicId);
            assertNull(music.publicFile(id));

            // 3. 逐个清理来源引用后删除文件，验证待删文件禁止再被新来源绑定引用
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

    /**
     * 验证当目标展示图文件不存在或已被删除时，绑定引用前直接抛出 404 业务异常
     */
    @Test
    void rejectsMissingImageBeforeReplacingReferences() {
        FileUrlUtils references = new FileUrlUtils(null, new AliOssProperties(), mock(FileMapper.class));
        BusinessException failure = assertThrows(BusinessException.class,
                () -> references.images("MESSAGE", 1L, "/blog/display-images/35"));
        assertEquals(404, failure.getStatus());
        assertEquals("NOT_FOUND", failure.getCode());
    }

    /**
     * 验证文件进入待清理阶段后拒绝并发新增引用，存储删除失败时保留待删记录，重试前仍校验历史残留引用
     */
    @Test
    void refusesNewReferenceDuringCleanupAndChecksExistingReferencesOnRetry() throws Exception {
        // 1. 提交一条待测文件记录并组装隔离事务与存储删除替身
        RelationsMySqlTestDatabase database = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = database.jdbc();
        FileMapper files = database.sessions().getMapper(FileMapper.class);
        FileUrlUtils references = database.fileUrls();
        TransactionTemplate transaction = database.transaction();
        long id = transaction.execute(status -> {
            jdbc.update("""
                    INSERT INTO blog_file (uploader_id, original_name, object_key, mime_type, size_bytes)
                    VALUES (1, 'race.png', 'publicimage/race.png', 'image/png', 1)
                    """);
            return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
        IUserService users = mock(IUserService.class);
        SessionUtils session = mock(SessionUtils.class);
        when(users.requireCurrent()).thenReturn(1L);
        when(session.currentUserId()).thenReturn(1L);
        FileStorageUtils store = mock(FileStorageUtils.class);
        UserMapper userMapper = database.sessions().getMapper(UserMapper.class);
        AdminGuard guard = new AdminGuard(users, session, mock(AuthorizationProvider.class));
        FileServiceImpl service = new FileServiceImpl(null, files, null, null, guard, session,
                null, store, null, null,
                transaction.getTransactionManager(), null, null, null);
        TransactionTemplate writer = new TransactionTemplate(transaction.getTransactionManager());
        writer.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        writer.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        String url = "/blog/display-images/" + id;

        // 2. 在对象存储删除回调中另开新事务尝试并发引用，随后注入 503 存储删除失败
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

        // 3. 模拟旧数据中的残留引用，验证未解除前重试返回 409，解除后再次重试成功清除待删记录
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
