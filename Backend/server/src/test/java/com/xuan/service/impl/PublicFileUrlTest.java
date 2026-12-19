package com.xuan.service.impl;

import com.xuan.config.RedisCacheConfig;
import com.xuan.config.WebJsonConfig;
import com.xuan.controller.blog.ArticleController;
import com.xuan.controller.blog.MusicController;
import com.xuan.entity.BlogArticleContent;
import com.xuan.handle.PublicFileAdvice;
import com.xuan.mapper.ArticleMapper;
import com.xuan.mapper.FileMapper.ArticleFile;
import com.xuan.mapper.FileMapper.PublicFile;
import com.xuan.mapper.FileMapper;
import com.xuan.model.ArticleRow;
import com.xuan.properties.AliOssProperties;
import com.xuan.properties.FileProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.result.PageResult;
import com.xuan.service.IArticleService;
import com.xuan.service.IMusicService;
import com.xuan.support.FileUrlResolver;
import com.xuan.utils.MarkdownUtils;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.ArticlePublicDetailVO;
import com.xuan.vo.MusicPublicVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 检查实际 MVC 响应，管理端和前台使用同一套文件数据。 */
class PublicFileUrlTest {

    private static final String CDN = "https://cdn.example.com/site/";
    private static final String IMAGE = "https://blog.example.com/api/v1/blog/display-images/1";
    private static final String ATTACHMENT = "/api/v1/blog/articles/7/files/2/content";
    private static final String AUDIO = "/api/v1/blog/music/files/3/content";
    private static final String LYRIC = "/api/v1/blog/music/files/4/content";

    private final AliOssProperties oss = new AliOssProperties();
    private final FileMapper files = mock(FileMapper.class);
    private final IArticleService articles = mock(IArticleService.class);
    private final IMusicService music = mock(IMusicService.class);
    private JsonMapper json;
    private MockMvc mvc;

    /** 按生产配置注册响应转换和公开、后台控制器。 */
    @BeforeEach
    void setup() {
        oss.setEnabled(true);
        oss.setBucket("test");
        oss.setKeyPrefix("site/");
        oss.setCdnDomain("cdn.example.com");
        JsonMapper.Builder builder = JsonMapper.builder();
        new WebJsonConfig().webJsonCustomizer().customize(builder);
        json = builder.build();
        mvc = MockMvcBuilders.standaloneSetup(new ArticleController(articles), new MusicController(music),
                        new com.xuan.controller.admin.ArticleController(articles))
                .setControllerAdvice(new PublicFileAdvice(oss, json, service(files)))
                .setMessageConverters(new JacksonJsonHttpMessageConverter(json))
                .build();
    }

    /** 公开文章保留原文和代码，只为真实的附件及展示图提供直链。 */
    @Test
    void article() throws Exception {
        String markdown = "![图](" + IMAGE + ") [附件](" + ATTACHMENT + ") `" + AUDIO + "`"
                + "\n\n" + LYRIC + "\n\n```\n[音频](" + AUDIO + ")\n```";
        ArticlePublicDetailVO article = ArticlePublicDetailVO.builder().articleId(7L)
                .coverUrl(IMAGE).markdownContent(markdown).build();
        when(articles.publicDetail("post")).thenReturn(article);
        when(files.displayImages(List.of(1L), "test")).thenReturn(List.of(
                new PublicFile(1, "site/publicimage/a.jpg", null)));
        when(files.publicArticleFiles(eq(List.of(new ArticleFile(7, 2))), eq("test"), any()))
                .thenReturn(List.of(new PublicFile(2, "site/image/b.png", 7L)));
        JsonNode data = read("/blog/articles/post");
        assertEquals(CDN + "publicimage/a.jpg", data.path("coverUrl").asString());
        assertEquals(markdown, data.path("markdownContent").asString());
        assertEquals(CDN + "image/b.png", data.path("fileUrls").path(ATTACHMENT).asString());
        assertEquals(CDN + "publicimage/a.jpg", data.path("fileUrls").path(IMAGE).asString());
        assertEquals(IMAGE, article.getCoverUrl());
        assertFalse(data.has("markdownLinks"));
        verify(files).displayImages(List.of(1L), "test");
        verify(files).publicArticleFiles(eq(List.of(new ArticleFile(7, 2))), eq("test"), any());
        verifyNoMoreInteractions(files);
    }

    /** 详情缓存往返后复用正文链接，响应阶段无需再渲染，也不向客户端暴露候选链接。 */
    @Test
    void cachedMarkdown() throws Exception {
        String markdown = "[附件](" + ATTACHMENT + ")\n\n```\n![图](" + IMAGE + ")\n```";
        ArticleMapper mapper = mock(ArticleMapper.class);
        ArticleServiceImpl service = new ArticleServiceImpl(mapper, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
        ArticleRow row = new ArticleRow();
        row.setArticleId(7L);
        when(mapper.publicBySlug(eq("cached"), any())).thenReturn(row);
        when(mapper.content(7L)).thenReturn(BlogArticleContent.builder().markdownContent(markdown).build());
        ArticlePublicDetailVO cached = service.publicDetail("cached");
        var serializer = new RedisCacheConfig().cacheSerializer();
        cached = (ArticlePublicDetailVO) serializer.deserialize(serializer.serialize(cached));
        assertEquals(Set.of(ATTACHMENT), cached.getMarkdownLinks());
        ArticlePublicDetailVO detail = cached;
        assertEquals(markdown, detail.getMarkdownContent());
        when(articles.publicDetail("cached")).thenReturn(detail);
        when(files.publicArticleFiles(eq(List.of(new ArticleFile(7, 2))), eq("test"), any()))
                .thenReturn(List.of(new PublicFile(2, "site/image/b.png", 7L)));
        try (var renderer = mockStatic(MarkdownUtils.class)) {
            JsonNode data = read("/blog/articles/cached");
            assertFalse(data.has("markdownLinks"));
            assertEquals(CDN + "image/b.png", data.path("fileUrls").path(ATTACHMENT).asString());
            renderer.verifyNoInteractions();
        }
        assertEquals(Set.of(ATTACHMENT), cached.getMarkdownLinks());
        assertFalse(json.valueToTree(detail).has("markdownLinks"));
    }

    /** 同一页音乐批量返回音频和歌词，未配置时保留原路径。 */
    @Test
    void musicList() throws Exception {
        MusicPublicVO track = MusicPublicVO.builder().musicId(8L).audioUrl(AUDIO).lyricUrl(LYRIC).build();
        when(music.publicItems(any())).thenReturn(new PageResult<>(1, 10, "2", "1", List.of(track, track)));
        oss.setCdnDomain("");
        assertEquals(AUDIO, read("/blog/music").path("records").path(0).path("audioUrl").asString());
        verifyNoInteractions(files);
        oss.setCdnDomain("https://cdn.example.com/");
        when(files.publicMusicFiles(any(), eq("test"))).thenReturn(List.of(
                new PublicFile(3, "site/audio/a.mp3", null),
                new PublicFile(4, "site/lyric/a.lrc", null)));
        JsonNode records = read("/blog/music").path("records");
        assertEquals(records.path(0), records.path(1));
        verify(files).publicMusicFiles(argThat(ids -> ids.size() == 2 && ids.containsAll(Set.of(3L, 4L))), eq("test"));
        verifyNoMoreInteractions(files);
        JsonNode row = records.path(0);
        assertEquals(CDN + "audio/a.mp3", row.path("audioUrl").asString());
        assertEquals(CDN + "lyric/a.lrc", row.path("lyricUrl").asString());
    }

    /** 后台草稿不能触发公开地址查询。 */
    @Test
    void draft() throws Exception {
        ArticleAdminDetailVO draft = new ArticleAdminDetailVO();
        draft.setCoverUrl(IMAGE);
        draft.setMarkdownContent("![图](" + ATTACHMENT + ")");
        when(articles.detail(7L)).thenReturn(draft);
        JsonNode data = read("/admin/articles/7");
        assertEquals(IMAGE, data.path("coverUrl").asString());
        assertFalse(data.has("fileUrls"));
        verifyNoInteractions(files);
    }

    /** 拒绝普通附件冒充展示图、跨文章引用、隐藏曲目和越界对象键。 */
    @Test
    void privateFiles() {
        when(files.displayImages(any(), any())).thenReturn(List.of(new PublicFile(1, "site/image/a.jpg", null)));
        when(files.publicArticleFiles(any(), any(), any())).thenReturn(List.of(new PublicFile(2, "site/image/b.png", 9L)));
        when(files.publicMusicFiles(any(), any())).thenReturn(List.of(new PublicFile(4, "site/lyric/../a.lrc", null)));
        assertTrue(service(files).publicUrls(Set.of(IMAGE, ATTACHMENT, AUDIO, LYRIC)).isEmpty());
    }

    /** 每类超过五百个参数时分两批，同一文件的不同文章引用分别校验。 */
    @Test
    void batches() {
        Set<String> urls = new HashSet<>();
        for (int id = 1; id <= 501; id++) {
            urls.add("/api/v1/blog/display-images/" + id);
            urls.add("/api/v1/blog/articles/" + id + "/files/2/content");
            urls.add("/api/v1/blog/music/files/" + id + "/content");
        }
        urls.add(IMAGE);
        service(files).publicUrls(urls);
        for (int size : List.of(500, 1)) {
            verify(files).displayImages(argThat(ids -> ids.size() == size), eq("test"));
            verify(files).publicArticleFiles(argThat(pairs -> pairs.size() == size), eq("test"), any());
            verify(files).publicMusicFiles(argThat(ids -> ids.size() == size), eq("test"));
        }
        verifyNoMoreInteractions(files);
    }

    /** 在隔离库中验证实际关联查询，撤下文章后不可继续生成直链。 */
    @Test
    void visibility() throws Exception {
        RelationsMySqlTestDatabase db = RelationsMySqlTestDatabase.connect();
        JdbcTemplate jdbc = db.jdbc();
        FileMapper mapper = db.sessions().getMapper(FileMapper.class);
        PublicFileServiceImpl service = service(mapper);
        db.transaction().executeWithoutResult(status -> {
            long article = jdbc.queryForObject("SELECT article_id FROM blog_article WHERE slug = 'v2-demo-article-01'", Long.class);
            jdbc.update("""
                    INSERT INTO blog_file (uploader_id, original_name, storage_type, bucket, object_key, mime_type, size_bytes)
                    VALUES (1, 'a.png', 'oss', 'test', 'site/image/cdn.png', 'image/png', 1)
                    """);
            long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            db.fileReferences().replace("ARTICLE", article, Set.of(id));
            String path = "/api/v1/blog/articles/" + article + "/files/" + id + "/content";
            long other = jdbc.queryForObject("SELECT article_id FROM blog_article WHERE slug = 'v2-demo-article-02'", Long.class);
            String wrong = "/api/v1/blog/articles/" + other + "/files/" + id + "/content";
            String image = "/api/v1/blog/display-images/" + id;
            assertEquals(Set.of(path), service.publicUrls(Set.of(path, wrong, image)).keySet());
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            assertEquals(id, mapper.publicAttachment(article, id, now).getFileId());
            assertNull(mapper.publicAttachment(other, id, now));
            db.fileReferences().replace("ARTICLE", other, Set.of(id));
            assertEquals(1, mapper.publicArticleFiles(
                    List.of(new ArticleFile(article, id)), "test", LocalDateTime.now(ZoneOffset.UTC)).size());
            jdbc.update("UPDATE blog_article SET visibility = 2 WHERE article_id = ?", article);
            assertNull(mapper.publicAttachment(article, id, now));
            assertTrue(service.publicUrls(Set.of(path)).isEmpty());
            jdbc.update("INSERT INTO blog_music (title, audio_url, status) VALUES ('测试', 'https://example.org/a.mp3', 0)");
            long musicId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            db.fileReferences().replace("MUSIC", musicId, Set.of(id));
            String musicPath = "/api/v1/blog/music/files/" + id + "/content";
            assertTrue(service.publicUrls(Set.of(musicPath)).isEmpty());
            jdbc.update("UPDATE blog_music SET status = 1 WHERE music_id = ?", musicId);
            assertEquals(CDN + "image/cdn.png", service.publicUrls(Set.of(musicPath)).get(musicPath));
            jdbc.update("INSERT INTO blog_music (title, audio_url, status) VALUES ('共享', 'https://example.org/b.mp3', 1)");
            long shared = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            db.fileReferences().replace("MUSIC", shared, Set.of(id));
            assertEquals(1, mapper.publicMusicFiles(List.of(id), "test").size());

            jdbc.update("UPDATE blog_file SET object_key = 'site/publicimage/cdn.png' WHERE file_id = ?", id);
            assertEquals(CDN + "publicimage/cdn.png", service.publicUrls(Set.of(image)).get(image));
            jdbc.update("UPDATE blog_file SET bucket = 'other' WHERE file_id = ?", id);
            assertTrue(service.publicUrls(Set.of(image, wrong, musicPath)).isEmpty());
            status.setRollbackOnly();
        });
    }

    /** 使用当前存储和本站配置，数据库可切换为隔离 MySQL。 */
    private PublicFileServiceImpl service(FileMapper mapper) {
        PublicSiteProperties sites = new PublicSiteProperties();
        sites.setApiBaseUrl("https://blog.example.com/api/v1");
        return new PublicFileServiceImpl(mapper, oss, sites,
                new FileUrlResolver(new FileProperties(), oss), Clock.systemUTC());
    }

    /** 读取真实序列化的响应数据。 */
    private JsonNode read(String path) throws Exception {
        byte[] body = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return json.readTree(body).path("data");
    }
}
