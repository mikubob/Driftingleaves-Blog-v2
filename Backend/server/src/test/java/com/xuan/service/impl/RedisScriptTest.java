package com.xuan.service.impl;

import com.xuan.config.OAuthConfiguration;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.config.RedisConfiguration;
import com.xuan.constant.CacheConstant;
import com.xuan.context.WebSession;
import com.xuan.enumeration.OAuthOperation;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.ArticleMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.EmailService;
import com.xuan.service.ICaptchaService;
import com.xuan.service.impl.IpBlockService.IpBlockState;
import com.xuan.utils.RedisScriptUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.utils.TokenUtils;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Redis Lua 脚本与原子操作服务测试类 - 验证限流、票据、会话、验证码、阅读量及缓存服务的核心业务逻辑与边界场景
 * 覆盖类路径 Lua 脚本加载、Redis 断连降级，以及独立隔离 Redis 实例下的原子计数、一次性消费、OAuth 状态绑定与按域缓存清理等场景
 */
class RedisScriptTest {

    /**
     * 验证类路径下全部业务 Lua 脚本均能被正常读取且内容非空
     *
     * @param path 相对 lua 目录的脚本路径（不含扩展名）
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "ratelimit/not-found-check", "ratelimit/fixed-window",
            "ticket/code-consume", "ticket/compare-delete",
            "session/set-keep-ttl", "article/view", "article/confirm", "article/remove"
    })
    void loadsScriptFromClasspath(String path) {
        assertFalse(RedisScriptUtils.load("lua/" + path + ".lua", Long.class).getScriptAsString().isBlank());
    }

    /**
     * 验证 Redis 连接不可用时阅读量服务降级保留数据库快照值，不触发额外写库
     */
    @Test
    void disconnectedRedisKeepsSnapshot() {
        var redis = mock(StringRedisTemplate.class, call -> {
            throw new RedisConnectionFailureException("不可用");
        });
        ArticleMapper mapper = mock(ArticleMapper.class);
        ArticleViewService views = new ArticleViewService(redis, mapper, new AuthProperties());
        ArticlePublicVO article = ArticlePublicVO.builder().articleId(3L).viewCount(BigInteger.TEN).build();
        views.record(article);
        views.merge(List.of(article));
        assertEquals(BigInteger.TEN, article.getViewCount());
        verifyNoMoreInteractions(mapper);
    }

    /**
     * 独立 Redis 集成测试嵌套类
     * 启动临时隔离 Redis 进程，验证各业务 Lua 脚本的原子返回值、TTL 保持及缓存域隔离行为
     */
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

        /**
         * 测试类执行前启动带随机端口与随机密码的隔离 Redis 进程，并初始化连接模板
         */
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

        /**
         * 验证文章阅读量刷库失败重试、刷库期间并发新增访问累加以及文章永久删除后移除待刷记录的完整流程
         */
        @Test
        void flushViewsWithRetries() {
            // 1. 记录初始访问并配置首次同步失败、二次同步期间再触发一次新访问的替身行为
            ArticleMapper mapper = mock(ArticleMapper.class);
            ArticleViewService views = new ArticleViewService(redis, mapper, new AuthProperties());
            ArticlePublicVO article = ArticlePublicVO.builder().articleId(9L).viewCount(BigInteger.TEN).build();
            views.record(article);
            assertEquals(BigInteger.valueOf(11), article.getViewCount());
            when(mapper.syncViews(9L, BigInteger.valueOf(11)))
                    .thenThrow(new DataAccessResourceFailureException("提交后断线"))
                    .thenAnswer(call -> {
                        views.record(article);
                        return 1;
                    });

            // 2. 连续执行刷库，验证重试提交旧快照后继续刷出增量快照且无冗余写入
            views.flush();
            views.flush();
            views.flush();
            views.flush();
            verify(mapper, times(2)).syncViews(9L, BigInteger.valueOf(11));
            verify(mapper).syncViews(9L, BigInteger.valueOf(12));

            // 3. 验证列表合并读回最新计数值，文章永久删除后不再向数据库刷入任何变更
            article.setViewCount(BigInteger.TEN);
            views.merge(List.of(article));
            assertEquals(BigInteger.valueOf(12), article.getViewCount());
            views.record(article);
            views.remove(new ArticleViewService.Purged(List.of(9L)));
            views.flush();
            verifyNoMoreInteractions(mapper);
        }

        /**
         * 测试类结束后关闭 Redis 连接工厂、终止隔离进程并清理临时数据目录
         */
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

        /**
         * 轮询等待 Windows 释放 Redis 临时数据目录锁后再删除目录，超时则保留原始异常抛出
         */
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

        /**
         * 验证登录前置检查不扣减失败额度、失败计数触发 429 限流，且被拒邮件请求不会重复计入 IP 限流次数
         */
        @Test
        void sharesLoginFailuresWithoutChargingChecksOrRejectedEmails() {
            var auth = new AuthProperties();
            auth.getRate().setLoginFailures(1);
            var request = new MockHttpServletRequest();
            var limits = new RateLimitConfiguration(redis, auth, mock(SessionUtils.class));
            limits.checkLogin(request, "Reader");
            limits.checkLogin(request, "Reader");
            limits.loginFailed(request, "Reader");
            String account = auth.getRedisPrefix() + "rate:login:identity:" + TokenUtils.digest("127.0.0.1:reader");
            assertEquals("1", redis.opsForValue().get(account));
            var rejected = assertThrows(BusinessException.class, () -> limits.checkLogin(request, "other"));
            assertEquals(429, rejected.getStatus());
            assertTrue(rejected.getRetryAfter() > 0);

            limits.email(request, "Reader@example.test");
            assertThrows(BusinessException.class, () -> limits.email(request, " reader@example.test "));
            String address = auth.getRedisPrefix() + "rate:email:ip:" + TokenUtils.digest("127.0.0.1");
            assertEquals("1", redis.opsForValue().get(address));
        }

        /**
         * 验证图形验证码按用途隔离键空间，且答错一次即销毁验证码防止暴力重放
         */
        @Test
        void isolatesCaptchaPurposesAndConsumesWrongAnswers() {
            var auth = new AuthProperties();
            var service = new CaptchaServiceImpl(redis, auth, mock(EmailService.class));
            var captcha = service.createArithmeticCaptcha();
            String id = captcha.getCaptchaId();
            String key = auth.getRedisPrefix() + "captcha:math:" + TokenUtils.digest(id);
            String answer = redis.opsForValue().get(key);
            assertTrue(answer != null && !answer.isBlank());
            assertThrows(BusinessException.class, () -> service.verifyMobile(id, answer));
            assertEquals(answer, redis.opsForValue().get(key));
            assertThrows(BusinessException.class, () -> service.verifyArithmetic(id, "wrong"));
            assertThrows(BusinessException.class, () -> service.verifyArithmetic(id, answer));
            assertFalse(redis.hasKey(key));
        }

        /**
         * 验证固定窗口限流脚本在任一键超限时返回等待时间且不对其他维度键重复累加计数
         */
        @Test
        void appliesFixedWindowsWithoutCountingRejectedHits() {
            List<String> keys = List.of("window:ip", "window:account");
            assertEquals(0L, execute("ratelimit/fixed-window", Long.class, keys, "consume", "60", "1", "2"));
            assertTrue(execute("ratelimit/fixed-window", Long.class, keys, "consume", "60", "1", "2") > 0);
            assertTrue(execute("ratelimit/fixed-window", Long.class, keys, "check", "60", "1", "1") > 0);
            assertEquals("1", redis.opsForValue().get(keys.get(1)));
        }

        /**
         * 验证高频 404 探测达到阈值后返回 429 并写入 IP 封禁状态，后续请求校验直接返回 403
         */
        @Test
        void blocksRepeatedNotFoundReports() {
            var limits = new RateLimitConfiguration(redis, new AuthProperties(), mock(SessionUtils.class));
            String ip = "127.0.0.1";
            limits.checkBlocked(ip);
            for (int count = 0; count < 20; count++) {
                limits.recordNotFound(ip);
            }
            var request = new MockHttpServletRequest("GET", "/missing");
            var limited = assertThrows(BusinessException.class, () -> limits.recordNotFoundResponse(request));
            assertEquals(429, limited.getStatus());
            assertEquals(86400, limited.getRetryAfter());
            var blocked = assertThrows(BusinessException.class, () -> limits.checkBlocked(ip));
            assertEquals(403, blocked.getStatus());
            assertTrue(blocked.getRetryAfter() > 0);
        }

        /**
         * 验证公开接口读取按普通浏览、带关键词搜索与附件下载分别计入独立限流桶
         */
        @Test
        void chargesSearchAndAttachmentToSeparatePublicQuotas() {
            var auth = new AuthProperties();
            var limits = new RateLimitConfiguration(redis, auth, mock(SessionUtils.class));
            var request = new MockHttpServletRequest();
            request.setServletPath("/blog/articles");
            request.addParameter("keyword", "test");
            limits.publicRead(request);
            request.setServletPath("/blog/articles/1/files/2/content");
            limits.publicRead(request);
            String prefix = auth.getRedisPrefix() + "rate:interface:";
            String suffix = ":ip:" + TokenUtils.digest(request.getRemoteAddr());
            for (String operation : List.of("public-get", "public-search", "public-file")) {
                assertEquals("1", redis.opsForValue().get(prefix + operation + suffix));
            }
        }

        /**
         * 验证验证码一次性原子读取脚本仅成功一次，以及票据比对删除脚本拒绝错误值且仅删除匹配值一次
         */
        @Test
        void consumesCodesOnceAndRejectsMismatchedTickets() {
            String code = "ticket/code-consume";
            redis.opsForValue().set(code, "answer");
            assertEquals("answer", execute(code, String.class, List.of(code)));
            assertNull(execute(code, String.class, List.of(code)));

            String ticket = "ticket/compare-delete";
            redis.opsForValue().set(ticket, "ticket");
            assertEquals(0L, execute(ticket, Long.class, List.of(ticket), "wrong"));
            assertEquals(1L, execute(ticket, Long.class, List.of(ticket), "ticket"));
            assertEquals(0L, execute(ticket, Long.class, List.of(ticket), "ticket"));
        }

        /**
         * 验证邮箱验证码以摘要形式存入 Redis 且仅可核销一次，邮件投递异常时立即撤销已写入的验证码
         */
        @Test
        void consumesDeliveredCodeOnceAndRevokesFailedDelivery() {
            // 1. 准备验证码服务与截取真实 6 位验证码的邮件发送替身
            String email = "reader@example.test";
            var auth = new AuthProperties();
            String key = auth.getRedisPrefix() + "email-code:login:" + TokenUtils.digest(email);
            var code = new AtomicReference<String>();
            var mail = mock(EmailService.class);
            var store = new CaptchaServiceImpl(redis, auth, mail);
            doAnswer(call -> {
                String to = call.getArgument(0);
                String text = call.getArgument(2);
                String html = call.getArgument(3);
                assertEquals(email, to);
                var matcher = Pattern.compile("[0-9]{6}").matcher(text);
                assertTrue(matcher.find());
                code.set(matcher.group());
                assertTrue(html.contains(code.get()));
                assertEquals(TokenUtils.digest(code.get()), redis.opsForValue().get(key));
                return null;
            }).when(mail).send(anyString(), anyString(), anyString(), anyString());

            // 2. 验证成功发送后验证码仅能核销一次
            store.sendEmail(email, ICaptchaService.LOGIN);
            store.verifyEmail(email, ICaptchaService.LOGIN, code.get());
            assertThrows(BusinessException.class, () -> store.verifyEmail(email, ICaptchaService.LOGIN, code.get()));

            // 3. 模拟发送阶段抛错，确认已预存的验证码被补偿清除
            doAnswer(call -> {
                assertTrue(redis.hasKey(key));
                throw new IllegalStateException("模拟投递失败");
            }).when(mail).send(anyString(), anyString(), anyString(), anyString());
            assertThrows(IllegalStateException.class, () -> store.sendEmail(email, ICaptchaService.LOGIN));
            assertFalse(redis.hasKey(key));
        }

        /**
         * 验证三方登录 state 严格绑定发起浏览器令牌，拒绝跨浏览器回调并在合法拒绝回调后一次性销毁 state
         *
         * @param source 三方登录平台标识（GITHUB、GITEE、QQ）
         */
        @ParameterizedTest
        @ValueSource(strings = {"GITHUB", "GITEE", "QQ"})
        void bindsOAuthStateToBrowserAndConsumesDenialOnce(String source) {
            var sites = new PublicSiteProperties();
            sites.setBlogBaseUrl("https://blog.example.test");
            var auth = new AuthProperties();
            var provider = new AuthProperties.Provider();
            provider.setEnabled(true);
            provider.setClientId("example");
            provider.setClientSecret(TokenUtils.random());
            provider.setRedirectUri(sites.origin("blog") + "/api/v1/blog/auth/oauth/" + source + "/callback");
            auth.getProviders().put(source, provider);
            var service = new OAuthServiceImpl(new OAuthConfiguration(auth, sites), auth, redis, null, null,
                    sites, Clock.systemUTC());
            String browser = TokenUtils.random();
            String url = service.authorize(WebSession.BLOG, source, OAuthOperation.LOGIN, browser).getAuthorizationUrl();
            String state = UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("state");
            assertTrue(service.containsKey(state));
            assertThrows(BusinessException.class,
                    () -> service.callback(WebSession.BLOG, source, state, null, "denied", TokenUtils.random()));
            assertEquals(sites.origin("blog") + "/oauth/complete#error=OAUTH_DENIED",
                    service.callback(WebSession.BLOG, source, state, null, "denied", browser));
            assertFalse(service.containsKey(state));
            assertThrows(BusinessException.class,
                    () -> service.callback(WebSession.BLOG, source, state, null, "denied", browser));
        }

        /**
         * 验证订阅确认票据与退订票据按类型隔离，确认票据消费一次即失效而退订票据可重复读取
         */
        @Test
        void consumesOnlyMatchingSubscriptionTicket() {
            var auth = new AuthProperties();
            var store = new SubscriptionServiceImpl(null, null, null, null, null, null, redis, auth, null, null, null);
            var mail = new EmailServiceImpl(null, null, null, redis, auth, null, null, null, null, null, null, null);
            String ticket = mail.issue("confirm", "payload", Duration.ofDays(1));
            String key = auth.getRedisPrefix() + "subscription:confirm:" + TokenUtils.digest(ticket);
            assertTrue(redis.getExpire(key) > 0 && redis.getExpire(key) <= 86400);
            assertThrows(BusinessException.class, () -> store.readUnsubscribe(ticket));
            assertEquals("payload", store.consumeConfirmation(ticket));
            assertThrows(BusinessException.class, () -> store.consumeConfirmation(ticket));
            String unsubscribe = mail.issue("unsubscribe", "link", Duration.ofDays(30));
            assertEquals("link", store.readUnsubscribe(unsubscribe));
            assertEquals("link", store.readUnsubscribe(unsubscribe));
        }

        /**
         * 验证会话更新脚本在会话不存在时不复活键，存在时更新值并保留原有剩余过期时间
         */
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

        /**
         * 验证 Spring Cache 与 RedisTemplate 共用 JSON 序列化器，写入后 TTL 生效且驱逐立即删除键
         */
        @Test
        void usesSharedJsonAndEvictsImmediately() {
            RedisConfiguration config = new RedisConfiguration();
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

        /**
         * 验证清空单个缓存域时仅删除当前命名空间下的键，不影响其他缓存域数据
         */
        @Test
        void clearsOnlyOneDomain() {
            RedisConfiguration config = new RedisConfiguration();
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

        /**
         * 加载并执行指定路径的 Lua 脚本
         *
         * @param path 相对 lua 目录的脚本路径（不含扩展名）
         * @param resultType 期望返回结果类型
         * @param keys 传递给脚本的 Redis 键列表
         * @param args 传递给脚本的参数列表
         * @param <T> 脚本返回值泛型
         * @return Lua 脚本执行结果
         */
        private <T> T execute(String path, Class<T> resultType, List<String> keys, String... args) {
            return redis.execute(RedisScriptUtils.load("lua/" + path + ".lua", resultType), keys, (Object[]) args);
        }
    }
}
