package com.xuan.service.impl;

import com.xuan.mapper.FileMapper;
import com.xuan.mapper.MusicMapper;
import com.xuan.service.FileReferences;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        var database = RelationsMySqlTestDatabase.connect();
        var jdbc = database.jdbc();
        var files = database.sessions().getMapper(FileMapper.class);
        var music = database.sessions().getMapper(MusicMapper.class);
        var references = database.fileReferences();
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
            references.images("MESSAGE", 1L, url);
            assertTrue(files.hasReference(id));
            files.removePendingDeletion(id);
            files.clearDeletedFileReferences(id);
            assertFalse(files.hasReference(id));
            status.setRollbackOnly();
        });
    }
}
