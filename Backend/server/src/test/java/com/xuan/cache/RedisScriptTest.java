package com.xuan.cache;

import com.xuan.cache.IpBlockCache.IpBlockState;
import com.xuan.config.RedisCacheConfig;
import com.xuan.constant.CacheConstant;
import com.xuan.mapper.ArticleMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.vo.ArticlePublicVO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 检查 Lua 脚本的资源路径和原子操作。 */
class RedisScriptTest {

    /** 校验两个模块的全部脚本都能在运行时类路径读取。 */
    @ParameterizedTest
    @ValueSource(strings = {
            "ratelimit/not-found-check", "ratelimit/fixed-window-hit", "ratelimit/fixed-window-check",
            "ticket/captcha-consume", "ticket/email-code-consume", "ticket/online-consume",
            "ticket/oauth-consume", "ticket/subscription-issue", "ticket/subscription-consume",
            "session/set-keep-ttl", "article/view", "article/confirm", "article/remove"
    })
    void loadsScriptFromClasspath(String path) {
        assertFalse(RedisScriptUtils.load("lua/" + path + ".lua", Long.class).getScriptAsString().isBlank());
    }

    /** Redis 断开时保留数据库快照，不同步写库。 */
    @Test
    void disconnectedRedisKeepsSnapshot() {
        var redis = mock(StringRedisTemplate.class, call -> {
            throw new RedisConnectionFailureException("不可用");
        });
        ArticleMapper mapper = mock(ArticleMapper.class);
        ArticleCache views = new ArticleCache(redis, mapper, new AuthProperties());
        ArticlePublicVO article = ArticlePublicVO.builder().articleId(3L).viewCount(BigInteger.TEN).build();
        views.record(article);
        views.merge(List.of(article));
        assertEquals(BigInteger.TEN, article.getViewCount());
        verifyNoMoreInteractions(mapper);
    }

    /** 使用独立 Redis 验证脚本返回值和键的生命周期。 */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @EnabledIfEnvironmentVariable(named = "DRIFTING_LEAVES_TEST_REDIS_SERVER", matches = ".+")
    class IsolatedRedis {

        @TempDir
        static Path directory;

        private Path dataDirectory;
        private Process redisProcess;
        private LettuceConnectionFactory connectionFactory;
        private StringRedisTemplate redis;

        /** 启动独立 Redis，使用临时目录、端口和密码。 */
        @BeforeAll
        void startRedis() throws Exception {
            int port;
            try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                port = socket.getLocalPort();
            }
            String password = UUID.randomUUID().toString();
            dataDirectory = Files.createDirectory(directory.resolve("data"));
            Path config = Files.writeString(directory.resolve("redis.conf"), """
                    bind 127.0.0.1
                    port %d
                    requirepass %s
                    dir "%s"
                    save ""
                    """.formatted(port, password, dataDirectory.toString().replace('\\', '/')));
            // 直接读取输出，避免 Windows 在进程退出后仍占用日志文件。
            redisProcess = new ProcessBuilder(System.getenv("DRIFTING_LEAVES_TEST_REDIS_SERVER"), config.toString())
                    .directory(directory.getParent().toFile())
                    .redirectErrorStream(true)
                    .start();
            var output = redisProcess.inputReader();
            for (int attempt = 0; attempt < 100 && redisProcess.isAlive(); attempt++) {
                while (output.ready()) {
                    String line = output.readLine();
                    if (line == null || !line.toLowerCase(Locale.ROOT).contains("ready to accept connections")) {
                        continue;
                    }
                    RedisStandaloneConfiguration settings = new RedisStandaloneConfiguration("127.0.0.1", port);
                    settings.setPassword(password);
                    connectionFactory = new LettuceConnectionFactory(settings);
                    connectionFactory.afterPropertiesSet();
                    redis = new StringRedisTemplate(connectionFactory);
                    return;
                }
                redisProcess.waitFor(50, TimeUnit.MILLISECONDS);
            }
            throw new IllegalStateException("隔离 Redis 未能启动，端口为 " + port);
        }

        /** 模拟提交后断线和刷库期间的访问，验证重复快照、增量和删除。 */
        @Test
        void flushViewsWithRetries() {
            ArticleMapper mapper = mock(ArticleMapper.class);
            ArticleCache views = new ArticleCache(redis, mapper, new AuthProperties());
            ArticlePublicVO article = ArticlePublicVO.builder().articleId(9L).viewCount(BigInteger.TEN).build();
            views.record(article);
            assertEquals(BigInteger.valueOf(11), article.getViewCount());
            when(mapper.syncViews(9L, BigInteger.valueOf(11)))
                    .thenThrow(new DataAccessResourceFailureException("提交后断线"))
                    .thenAnswer(call -> {
                        views.record(article);
                        return 1;
                    });
            views.flush();
            views.flush();
            views.flush();
            views.flush();
            verify(mapper, times(2)).syncViews(9L, BigInteger.valueOf(11));
            verify(mapper).syncViews(9L, BigInteger.valueOf(12));
            article.setViewCount(BigInteger.TEN);
            views.merge(List.of(article));
            assertEquals(BigInteger.valueOf(12), article.getViewCount());
            views.record(article);
            views.remove(new ArticleCache.Purged(List.of(9L)));
            views.flush();
            verifyNoMoreInteractions(mapper);
        }

        /** 关闭连接并停止本次测试启动的 Redis。 */
        @AfterAll
        void stopRedis() throws IOException, InterruptedException {
            try {
                if (connectionFactory != null) {
                    connectionFactory.destroy();
                }
            } finally {
                if (redisProcess != null) {
                    redisProcess.destroyForcibly();
                    assertTrue(redisProcess.waitFor(5, TimeUnit.SECONDS));
                    deleteDataDirectory();
                }
            }
        }

        /** 等待 Windows 释放 Redis 的工作目录，超时保留删除异常。 */
        private void deleteDataDirectory() throws IOException, InterruptedException {
            for (int attempt = 0; ; attempt++) {
                try {
                    Files.delete(dataDirectory);
                    return;
                } catch (FileSystemException exception) {
                    if (attempt >= 50) {
                        throw exception;
                    }
                    Thread.sleep(50);
                }
            }
        }

        @Test
        void appliesFixedWindowsWithoutCountingRejectedHits() {
            List<String> keys = List.of("window:ip", "window:account");
            assertEquals(0L, execute("ratelimit/fixed-window-hit", Long.class, keys, "60", "1", "2"));
            assertTrue(execute("ratelimit/fixed-window-hit", Long.class, keys, "60", "1", "2") > 0);
            assertTrue(execute("ratelimit/fixed-window-check", Long.class, keys, "1") > 0);
            assertEquals("1", redis.opsForValue().get(keys.get(1)));
        }

        @Test
        void blocksRepeatedNotFoundReports() {
            List<String> keys = List.of("not-found:count", "not-found:block");
            assertEquals(0L, execute("ratelimit/not-found-check", Long.class, keys, "check"));
            for (int count = 0; count < 20; count++) {
                assertEquals(0L, execute("ratelimit/not-found-check", Long.class, keys, "record"));
            }
            assertEquals(86400L, execute("ratelimit/not-found-check", Long.class, keys, "record"));
            assertTrue(execute("ratelimit/not-found-check", Long.class, keys, "check") > 0);
        }

        @Test
        void consumesCodesOnceAndRejectsMismatchedTickets() {
            for (String script : List.of("ticket/captcha-consume", "ticket/email-code-consume")) {
                redis.opsForValue().set(script, "answer");
                assertEquals("answer", execute(script, String.class, List.of(script)));
                assertNull(execute(script, String.class, List.of(script)));
            }
            for (String script : List.of("ticket/online-consume", "ticket/oauth-consume")) {
                redis.opsForValue().set(script, "ticket");
                assertEquals(0L, execute(script, Long.class, List.of(script), "wrong"));
                assertEquals(1L, execute(script, Long.class, List.of(script), "ticket"));
                assertEquals(0L, execute(script, Long.class, List.of(script), "ticket"));
            }
        }

        @Test
        void consumesOnlyMatchingSubscriptionTicket() {
            List<String> keys = List.of("subscription:ticket", "subscription:round");
            assertEquals(1L, execute("ticket/subscription-issue", Long.class, keys, "ticket", "round"));
            assertTrue(redis.getExpire(keys.getFirst()) > 0);
            assertEquals(0L, execute("ticket/subscription-consume", Long.class, keys, "ticket", "wrong"));
            assertEquals(1L, execute("ticket/subscription-consume", Long.class, keys, "ticket", "round"));
            assertEquals(0L, execute("ticket/subscription-consume", Long.class, keys, "ticket", "round"));
            assertEquals("round", redis.opsForValue().get(keys.getLast()));
        }

        @Test
        void keepsSessionExpiryAndDoesNotReviveMissingSessions() {
            List<String> keys = List.of("session:token");
            assertEquals(0L, execute("session/set-keep-ttl", Long.class, keys, "new"));
            redis.opsForValue().set(keys.getFirst(), "old", Duration.ofSeconds(60));
            long previousTtl = redis.getExpire(keys.getFirst(), TimeUnit.MILLISECONDS);
            assertEquals(1L, execute("session/set-keep-ttl", Long.class, keys, "new"));
            long remaining = redis.getExpire(keys.getFirst(), TimeUnit.MILLISECONDS);
            assertTrue(remaining > 0 && remaining <= previousTtl);
            assertEquals("new", redis.opsForValue().get(keys.getFirst()));
        }

        /** 用同一隔离实例核对实际键、TTL 和同步失效。 */
        @Test
        void usesSharedJsonAndEvictsImmediately() {
            RedisCacheConfig config = new RedisCacheConfig();
            AuthProperties auth = new AuthProperties();
            var serializer = config.cacheSerializer();
            var manager = config.cacheManager(connectionFactory, auth, serializer);
            manager.afterPropertiesSet();
            var template = config.redisTemplate(connectionFactory, serializer);
            template.afterPropertiesSet();
            var cache = manager.getCache(CacheConstant.IP_BLOCK);
            String key = auth.getRedisPrefix() + "cache:ipBlock:digest";
            var state = new IpBlockState(true, 10000L);
            cache.put("digest", state);
            assertEquals(state, template.opsForValue().get(key));
            long ttl = redis.getExpire(key, TimeUnit.MILLISECONDS);
            assertTrue(ttl > 0 && ttl <= 60000);

            cache.evict("digest");
            assertFalse(redis.hasKey(key));
        }

        /** 整域清理只删除当前域的键。 */
        @Test
        void clearsOnlyOneDomain() {
            RedisCacheConfig config = new RedisCacheConfig();
            var manager = config.cacheManager(connectionFactory, new AuthProperties(), config.cacheSerializer());
            manager.afterPropertiesSet();
            var feed = manager.getCache(CacheConstant.RSS);
            var sitemap = manager.getCache(CacheConstant.SITEMAP);
            feed.put("rss", "<rss/>");
            sitemap.put("page:1", "<urlset/>");
            assertEquals("<rss/>", feed.get("rss", String.class));
            feed.clear();
            assertNull(feed.get("rss"));
            assertEquals("<urlset/>", sitemap.get("page:1", String.class));
        }

        private <T> T execute(String path, Class<T> resultType, List<String> keys, String... args) {
            return redis.execute(RedisScriptUtils.load("lua/" + path + ".lua", resultType), keys, (Object[]) args);
        }
    }
}
