package com.xuan.websocket;

import com.xuan.config.RateLimitConfiguration;
import com.xuan.config.WebMvcConfiguration;
import com.xuan.constant.StatusConstant;
import com.xuan.entity.SysUser;
import com.xuan.mapper.UserMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.properties.PublicSiteProperties;
import com.xuan.service.IUserService;
import com.xuan.service.impl.OnlineServiceImpl;
import com.xuan.utils.SessionUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 在线人数 WebSocket 处理器测试类 - 验证 OnlineWebSocketHandler 的三站在线去重计数、心跳巡检与异常关闭行为
 * 覆盖同浏览器跨三站访客合并、登录账号去重与断连恢复访客、无 Cookie 回退、票据/账号/来源校验、心跳超时与限流、发送失败剔除及优雅停机等场景
 */
class OnlineWebSocketHandlerTest {
    private static final String BROWSER_ID = "a".repeat(32);
    private static final String OTHER_BROWSER_ID = "b".repeat(32);

    private final Queue<Runnable> tasks = new ArrayDeque<>();
    private final Map<WebSocketSession, JsonNode> snapshots = new HashMap<>();
    private final JsonMapper json = webMapper();
    private final OnlineTicketStore tickets = mock(OnlineTicketStore.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final Clock clock = mock(Clock.class);
    private final UserMapper users = mock(UserMapper.class);
    private final SessionUtils sessions = mock(SessionUtils.class);
    private final OnlineServiceImpl service = new OnlineServiceImpl(new PublicSiteProperties(), new AuthProperties(),
            mock(RateLimitConfiguration.class), sessions, mock(IUserService.class), tickets, json, clock, users);
    private final OnlineWebSocketHandler handler = new OnlineWebSocketHandler(service, json, clock, executor);
    private int nextId;

    /**
     * 固定测试时钟并将异步执行器任务收集到队列中，便于按确定顺序同步驱动
     */
    @BeforeEach
    void queueTasks() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-09T00:00:00Z"));
        doAnswer(invocation -> {
            tasks.add(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any(Runnable.class));
    }

    /**
     * 测试结束后停止在线处理器以清理内部连接状态
     */
    @AfterEach
    void stopHandler() {
        handler.stop();
    }

    /**
     * 验证同一浏览器跨主页、博客与简历三站连接合并为 1 名访客，不同浏览器独立计数
     */
    @Test
    void countsOneGuestAcrossThreeSitesAndKeepsOtherBrowsersSeparate() throws Exception {
        // 1. 同一浏览器分别接入三个站点，三端快照均显示 1 名访客
        WebSocketSession home = join("home", BROWSER_ID, null);
        WebSocketSession blog = join("blog", BROWSER_ID, null);
        WebSocketSession cv = join("cv", BROWSER_ID, null);
        assertCounts(home, "1", "0", "1");
        assertCounts(blog, "1", "0", "1");
        assertCounts(cv, "1", "0", "1");

        // 2. 另一浏览器接入后，广播快照更新为 2 名访客
        join("cv", OTHER_BROWSER_ID, null);
        assertCounts(home, "2", "0", "2");
    }

    /**
     * 验证同一登录账号多浏览器仅计 1 人，且登录连接断开后同浏览器剩余匿名连接自动恢复为访客计数
     */
    @Test
    void countsAccountOnceAndRestoresGuestWhenItsBrowserDisconnectsFromLogin() throws Exception {
        // 1. 同浏览器先在 home/cv 匿名接入，再在 blog 登录为账号 12，验证访客转为 1 名登录用户
        SysUser active = SysUser.builder().status(StatusConstant.ENABLED).build();
        when(users.selectById(12L)).thenReturn(active);
        when(users.selectById(13L)).thenReturn(active);
        WebSocketSession home = join("home", BROWSER_ID, null);
        join("cv", BROWSER_ID, null);
        WebSocketSession blog = join("blog", BROWSER_ID, 12L);
        assertCounts(home, "1", "1", "0");

        // 2. 账号 12 在第二浏览器重复登录不增加人数，账号 13 接入后登录用户增至 2
        WebSocketSession secondBrowser = join("blog", OTHER_BROWSER_ID, 12L);
        assertCounts(secondBrowser, "1", "1", "0");
        join("blog", "c".repeat(32), 13L);
        assertCounts(home, "2", "2", "0");

        // 3. 断开首个浏览器的登录连接后该浏览器恢复计为访客；再断开第二浏览器后账号 12 下线
        handler.afterConnectionClosed(blog, CloseStatus.NORMAL);
        runTasks();
        assertCounts(home, "3", "2", "1");

        handler.afterConnectionClosed(secondBrowser, CloseStatus.NORMAL);
        runTasks();
        assertCounts(home, "2", "1", "1");
    }

    /**
     * 验证无法获取浏览器标识 Cookie 时按站点与指纹组合去重计数
     */
    @Test
    void fallsBackToSiteAndFingerprintWhenBrowserCookieIsUnavailable() throws Exception {
        WebSocketSession guest = join("home", null, null);
        join("home", null, null);
        join("cv", null, null);
        assertCounts(guest, "2", "0", "2");
    }

    /**
     * 验证票据无效关闭码为 POLICY_VIOLATION，票据存储异常关闭码为 SERVER_ERROR
     */
    @Test
    void distinguishesInvalidTicketsFromUnavailableStore() throws Exception {
        when(tickets.read("bad")).thenThrow(OnlineTicketStore.invalid());
        when(tickets.read("offline")).thenThrow(new IllegalStateException());
        verify(connect("bad", "blog", "https://blog.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(connect("offline", "blog", "https://blog.example.test")).close(CloseStatus.SERVER_ERROR);
    }

    /**
     * 验证被禁用账号在核销票据前即被拒绝并关闭连接，不消费一次性票据
     */
    @Test
    void rejectsDisabledAccountBeforeConsumingTicket() throws Exception {
        when(users.selectById(12L)).thenReturn(SysUser.builder().status(StatusConstant.DISABLED).build());
        WebSocketSession session = join("blog", BROWSER_ID, 12L);
        verify(sessions).requireOriginalActive(12L, null, 0L);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
        verify(tickets, never()).consume(any(), any());
    }

    /**
     * 验证正常心跳返回 pong 并续期，超时后的迟到心跳触发 4000 关闭并更新剩余在线人数
     */
    @Test
    void refreshesHeartbeatAndRejectsLatePing() throws Exception {
        // 1. 建立两个访客连接，在 25 秒时为 guest 发送心跳并验证回复 pong
        WebSocketSession guest = join("home", BROWSER_ID, null);
        WebSocketSession observer = join("cv", OTHER_BROWSER_ID, null);
        when(clock.millis()).thenReturn(25_000L);
        var ping = new TextMessage("{\"type\":\"ping\"}");
        handler.handleTextMessage(guest, ping);
        runTasks();
        assertEquals("pong", snapshots.get(guest).path("type").stringValue());

        // 2. 推进时钟至 75 秒，未续期的 observer 发送心跳被判超时关闭，guest 收到更新后的 1 人快照
        when(clock.millis()).thenReturn(75_000L);
        handler.handleTextMessage(observer, ping);
        runTasks();
        verify(observer).close(new CloseStatus(4000, "心跳超时"));
        assertCounts(guest, "1", "0", "1");
    }

    /**
     * 验证定时巡检复核登录账号失效时关闭登录连接，并使同浏览器匿名连接恢复为访客
     */
    @Test
    void rechecksLoginAndRestoresAnonymousBrowserOnRevocation() throws Exception {
        when(users.selectById(12L)).thenReturn(SysUser.builder().status(StatusConstant.ENABLED).build()).thenReturn(null);
        WebSocketSession guest = join("home", BROWSER_ID, null);
        WebSocketSession login = join("blog", BROWSER_ID, 12L);
        when(clock.millis()).thenReturn(25_000L);
        handler.sweep();
        runTasks();
        verify(login).close(CloseStatus.POLICY_VIOLATION);
        assertCounts(guest, "1", "0", "1");
    }

    /**
     * 验证向某个连接推送快照失败时将其剔除关闭，并向其他正常连接补发修正后的在线快照
     */
    @Test
    void removesFailedSenderAndPublishesCorrectedSnapshot() throws Exception {
        WebSocketSession failed = join("home", BROWSER_ID, null);
        doThrow(new IOException()).when(failed).sendMessage(any(TextMessage.class));
        WebSocketSession other = join("cv", OTHER_BROWSER_ID, null);
        verify(failed).close(CloseStatus.SERVER_ERROR);
        assertCounts(other, "1", "0", "1");
    }

    /**
     * 验证定时巡检关闭超时未发送 join 的空闲连接，且处理器停机时以 GOING_AWAY 关闭活跃成员
     */
    @Test
    void expiresUnjoinedConnectionsAndClosesMembersAtShutdown() throws Exception {
        // 1. 建立一个未完成 join 的空闲连接与一个正常访客连接
        WebSocketSession idle = mock(WebSocketSession.class);
        when(idle.getId()).thenReturn("idle");
        when(idle.isOpen()).thenReturn(true);
        handler.afterConnectionEstablished(idle);
        WebSocketSession guest = join("blog", BROWSER_ID, null);

        // 2. 巡检清理超时未加入连接，随后调用 stop 验证正常成员收到 GOING_AWAY
        when(clock.millis()).thenReturn(5_000L);
        handler.sweep();
        runTasks();
        verify(idle).close(CloseStatus.POLICY_VIOLATION);
        handler.stop();
        verify(guest).close(CloseStatus.GOING_AWAY);
    }

    /**
     * 验证票据绑定的站点或来源与握手属性不匹配时直接拒绝关闭，且不消费票据
     */
    @Test
    void rejectsMismatchedSiteAndOriginBeforeTicketConsumption() throws Exception {
        String value = json.writeValueAsString(OnlineBinding.builder().siteCode("home")
                .origin("https://home.example.test").browserId(BROWSER_ID).build());
        when(tickets.read("wrong")).thenReturn(value);
        verify(connect("wrong", "cv", "https://home.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(connect("wrong", "home", "https://cv.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(tickets, never()).consume(any(), any());
    }

    /**
     * 验证重复 JSON 键消息直接关闭连接，且高频发送心跳超过上限后返回 RATE_LIMITED 并断开连接
     */
    @Test
    void rejectsDuplicateFieldsAndLimitsHeartbeats() throws Exception {
        // 1. 发送含重复 key 的 JSON 消息触发策略违例关闭
        WebSocketSession invalid = join("home", BROWSER_ID, null);
        handler.handleTextMessage(invalid, new TextMessage("{\"type\":\"ping\",\"type\":\"ping\"}"));
        runTasks();
        verify(invalid).close(CloseStatus.POLICY_VIOLATION);

        // 2. 连续发送 30 次心跳触达频率阈值，验证返回 RATE_LIMITED 并关闭连接
        WebSocketSession guest = join("cv", OTHER_BROWSER_ID, null);
        for (int index = 0; index < 30; index++) {
            handler.handleTextMessage(guest, new TextMessage("{\"type\":\"ping\"}"));
            runTasks();
        }
        assertEquals("RATE_LIMITED", snapshots.get(guest).path("code").stringValue());
        verify(guest).close(CloseStatus.POLICY_VIOLATION);
    }

    /**
     * 构建应用了 WebMvcConfiguration 定制规则的 JSON 映射器
     *
     * @return 配置完成的 JsonMapper
     */
    private static JsonMapper webMapper() {
        var builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        return builder.build();
    }

    /**
     * 预置指定站点、浏览器与用户的在线票据并完成建连加入流程
     *
     * @param site      站点编码
     * @param browserId 浏览器标识（可为 null）
     * @param userId    登录用户 ID（匿名访客为 null）
     * @return 已接入处理的模拟 WebSocket 会话
     */
    private WebSocketSession join(String site, String browserId, Long userId) throws Exception {
        String id = Integer.toString(++nextId);
        String origin = "https://" + site + ".example.test";
        OnlineBinding binding = OnlineBinding.builder()
                .siteCode(site)
                .origin(origin)
                .fingerprint(browserId == null ? "site-local-fingerprint" : site + "-local-fingerprint")
                .browserId(browserId)
                .userId(userId)
                .build();
        when(tickets.read(id)).thenReturn(json.writeValueAsString(binding));
        return connect(id, site, origin);
    }

    /**
     * 构造模拟 WebSocket 会话、触发握手建立与 join 消息并执行全部排队任务
     *
     * @param id     会话与票据标识
     * @param site   握手站点属性
     * @param origin 握手来源属性
     * @return 模拟 WebSocket 会话对象
     */
    private WebSocketSession connect(String id, String site, String origin) throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(Map.of("onlineSite", site, "onlineOrigin", origin));
        doAnswer(invocation -> {
            TextMessage frame = invocation.getArgument(0);
            snapshots.put(session, json.readTree(frame.getPayload()));
            return null;
        }).when(session).sendMessage(any(TextMessage.class));

        handler.afterConnectionEstablished(session);
        handler.handleTextMessage(session, new TextMessage(json.writeValueAsString(Map.of("type", "join", "ticket", id))));
        runTasks();
        return session;
    }

    /**
     * 顺序执行任务队列中已提交的全部异步广播与关闭任务
     */
    private void runTasks() {
        while (!tasks.isEmpty()) {
            tasks.remove().run();
        }
    }

    /**
     * 断言指定会话最新收到的在线人数广播帧格式与人数统计一致
     *
     * @param session 待校验的 WebSocket 会话
     * @param total   预期总在线人数
     * @param users   预期登录用户数
     * @param guests  预期匿名访客数
     */
    private void assertCounts(WebSocketSession session, String total, String users, String guests) {
        JsonNode frame = snapshots.get(session);
        assertEquals("online.count", frame.path("type").stringValue());
        assertEquals("OK", frame.path("code").stringValue());
        assertEquals("成功", frame.path("msg").stringValue());
        JsonNode snapshot = frame.path("data");
        assertEquals("2026-12-09T00:00:00.000Z", snapshot.path("serverTime").stringValue());
        assertEquals(total, snapshot.path("onlineCount").stringValue());
        assertEquals(users, snapshot.path("userCount").stringValue());
        assertEquals(guests, snapshot.path("guestCount").stringValue());
    }
}
