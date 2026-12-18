package com.xuan.store;

import com.xuan.utils.RedisScripts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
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

/** 检查 Lua 脚本的资源路径和原子操作。 */
class RedisScriptTest {

    /** 校验两个模块的全部脚本都能在运行时类路径读取。 */
    @ParameterizedTest
    @ValueSource(strings = {
            "ratelimit/not-found-check", "ratelimit/fixed-window-hit", "ratelimit/fixed-window-check",
            "ticket/captcha-consume", "ticket/email-code-consume", "ticket/online-consume",
            "ticket/oauth-consume", "ticket/subscription-issue", "ticket/subscription-consume",
            "access-cache/read", "access-cache/put-if-version", "access-cache/invalidate",
            "session/set-keep-ttl",
            "public-cache/begin", "public-cache/read", "public-cache/put", "public-cache/protect", "public-cache/invalidate"
    })
    void loadsScriptFromClasspath(String path) {
        assertFalse(RedisScripts.load("lua/" + path + ".lua", Long.class).getScriptAsString().isBlank());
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

        @Test
        void rejectsWritesToStaleAccessCacheVersions() {
            List<String> keys = List.of("access:version", "access:value");
            assertEquals(List.of("0", ""), execute("access-cache/read", List.class, keys));
            assertEquals(1L, execute("access-cache/put-if-version", Long.class, keys, "0", "allowed", "60000"));
            assertEquals(List.of("0", "allowed"), execute("access-cache/read", List.class, keys));
            assertEquals(1L, execute("access-cache/invalidate", Long.class, keys, "60000"));
            assertEquals(0L, execute("access-cache/put-if-version", Long.class, keys, "0", "stale", "60000"));
            assertEquals(List.of("1", ""), execute("access-cache/read", List.class, keys));
        }

        @Test
        void bypassesPublicCacheWhileWritersAreActive() {
            List<String> keys = List.of("public:version", "public:writers");
            List<String> writeKeys = List.of(keys.getFirst(), keys.getLast(), "public:value:initial:item");
            assertEquals("initial", execute("public-cache/begin", String.class, keys, "initial", "1"));
            assertEquals(1L, execute("public-cache/put", Long.class, writeKeys, "initial", "value", "60000", "1"));
            assertEquals(List.of("initial", "value"),
                    execute("public-cache/read", List.class, keys, "ignored", "public:value:", "item", "1"));
            assertEquals(1L, execute("public-cache/protect", Long.class, keys, "writer-a", "1", "10000", "60000"));
            assertEquals(1L, execute("public-cache/protect", Long.class, keys, "writer-b", "1", "10000", "60000"));
            assertEquals("", execute("public-cache/begin", String.class, keys, "ignored", "1"));
            assertEquals(0L, execute("public-cache/put", Long.class, writeKeys, "writer-b", "stale", "60000", "1"));
            assertEquals(1L, execute("public-cache/invalidate", Long.class, keys, "next", "writer-a"));
            assertEquals(List.of("", ""),
                    execute("public-cache/read", List.class, keys, "ignored", "public:value:", "item", "1"));
            assertEquals(1L, execute("public-cache/invalidate", Long.class, keys, "final", "writer-b"));
            assertEquals(List.of("final", ""),
                    execute("public-cache/read", List.class, keys, "ignored", "public:value:", "item", "1"));
        }

        private <T> T execute(String path, Class<T> resultType, List<String> keys, String... args) {
            return redis.execute(RedisScripts.load("lua/" + path + ".lua", resultType), keys, (Object[]) args);
        }
    }
}
