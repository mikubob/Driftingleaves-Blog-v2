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

/** 通过加入、关闭连接和广播检查三站在线人数。 */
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

    @BeforeEach
    void queueTasks() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-09T00:00:00Z"));
        doAnswer(invocation -> {
            tasks.add(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any(Runnable.class));
    }

    @AfterEach
    void stopHandler() {
        handler.stop();
    }

    @Test
    void countsOneGuestAcrossThreeSitesAndKeepsOtherBrowsersSeparate() throws Exception {
        WebSocketSession home = join("home", BROWSER_ID, null);
        WebSocketSession blog = join("blog", BROWSER_ID, null);
        WebSocketSession cv = join("cv", BROWSER_ID, null);
        assertCounts(home, "1", "0", "1");
        assertCounts(blog, "1", "0", "1");
        assertCounts(cv, "1", "0", "1");

        join("cv", OTHER_BROWSER_ID, null);
        assertCounts(home, "2", "0", "2");
    }

    @Test
    void countsAccountOnceAndRestoresGuestWhenItsBrowserDisconnectsFromLogin() throws Exception {
        SysUser active = SysUser.builder().status(StatusConstant.ENABLED).build();
        when(users.selectById(12L)).thenReturn(active);
        when(users.selectById(13L)).thenReturn(active);
        WebSocketSession home = join("home", BROWSER_ID, null);
        join("cv", BROWSER_ID, null);
        WebSocketSession blog = join("blog", BROWSER_ID, 12L);
        assertCounts(home, "1", "1", "0");

        WebSocketSession secondBrowser = join("blog", OTHER_BROWSER_ID, 12L);
        assertCounts(secondBrowser, "1", "1", "0");
        join("blog", "c".repeat(32), 13L);
        assertCounts(home, "2", "2", "0");

        handler.afterConnectionClosed(blog, CloseStatus.NORMAL);
        runTasks();
        assertCounts(home, "3", "2", "1");

        handler.afterConnectionClosed(secondBrowser, CloseStatus.NORMAL);
        runTasks();
        assertCounts(home, "2", "1", "1");
    }

    @Test
    void fallsBackToSiteAndFingerprintWhenBrowserCookieIsUnavailable() throws Exception {
        WebSocketSession guest = join("home", null, null);
        join("home", null, null);
        join("cv", null, null);
        assertCounts(guest, "2", "0", "2");
    }

    @Test
    void distinguishesInvalidTicketsFromUnavailableStore() throws Exception {
        when(tickets.read("bad")).thenThrow(OnlineTicketStore.invalid());
        when(tickets.read("offline")).thenThrow(new IllegalStateException());
        verify(connect("bad", "blog", "https://blog.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(connect("offline", "blog", "https://blog.example.test")).close(CloseStatus.SERVER_ERROR);
    }

    @Test
    void rejectsDisabledAccountBeforeConsumingTicket() throws Exception {
        when(users.selectById(12L)).thenReturn(SysUser.builder().status(StatusConstant.DISABLED).build());
        WebSocketSession session = join("blog", BROWSER_ID, 12L);
        verify(sessions).requireOriginalActive(12L, null, 0L);
        verify(session).close(CloseStatus.POLICY_VIOLATION);
        verify(tickets, never()).consume(any(), any());
    }

    @Test
    void refreshesHeartbeatAndRejectsLatePing() throws Exception {
        WebSocketSession guest = join("home", BROWSER_ID, null);
        WebSocketSession observer = join("cv", OTHER_BROWSER_ID, null);
        when(clock.millis()).thenReturn(25_000L);
        var ping = new TextMessage("{\"type\":\"ping\"}");
        handler.handleTextMessage(guest, ping);
        runTasks();
        assertEquals("pong", snapshots.get(guest).path("type").stringValue());
        when(clock.millis()).thenReturn(75_000L);
        handler.handleTextMessage(observer, ping);
        runTasks();
        verify(observer).close(new CloseStatus(4000, "心跳超时"));
        assertCounts(guest, "1", "0", "1");
    }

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

    @Test
    void removesFailedSenderAndPublishesCorrectedSnapshot() throws Exception {
        WebSocketSession failed = join("home", BROWSER_ID, null);
        doThrow(new IOException()).when(failed).sendMessage(any(TextMessage.class));
        WebSocketSession other = join("cv", OTHER_BROWSER_ID, null);
        verify(failed).close(CloseStatus.SERVER_ERROR);
        assertCounts(other, "1", "0", "1");
    }

    @Test
    void expiresUnjoinedConnectionsAndClosesMembersAtShutdown() throws Exception {
        WebSocketSession idle = mock(WebSocketSession.class);
        when(idle.getId()).thenReturn("idle");
        when(idle.isOpen()).thenReturn(true);
        handler.afterConnectionEstablished(idle);
        WebSocketSession guest = join("blog", BROWSER_ID, null);
        when(clock.millis()).thenReturn(5_000L);
        handler.sweep();
        runTasks();
        verify(idle).close(CloseStatus.POLICY_VIOLATION);
        handler.stop();
        verify(guest).close(CloseStatus.GOING_AWAY);
    }

    @Test
    void rejectsMismatchedSiteAndOriginBeforeTicketConsumption() throws Exception {
        String value = json.writeValueAsString(OnlineBinding.builder().siteCode("home")
                .origin("https://home.example.test").browserId(BROWSER_ID).build());
        when(tickets.read("wrong")).thenReturn(value);
        verify(connect("wrong", "cv", "https://home.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(connect("wrong", "home", "https://cv.example.test")).close(CloseStatus.POLICY_VIOLATION);
        verify(tickets, never()).consume(any(), any());
    }

    @Test
    void rejectsDuplicateFieldsAndLimitsHeartbeats() throws Exception {
        WebSocketSession invalid = join("home", BROWSER_ID, null);
        handler.handleTextMessage(invalid, new TextMessage("{\"type\":\"ping\",\"type\":\"ping\"}"));
        runTasks();
        verify(invalid).close(CloseStatus.POLICY_VIOLATION);
        WebSocketSession guest = join("cv", OTHER_BROWSER_ID, null);
        for (int index = 0; index < 30; index++) {
            handler.handleTextMessage(guest, new TextMessage("{\"type\":\"ping\"}"));
            runTasks();
        }
        assertEquals("RATE_LIMITED", snapshots.get(guest).path("code").stringValue());
        verify(guest).close(CloseStatus.POLICY_VIOLATION);
    }

    private static JsonMapper webMapper() {
        var builder = JsonMapper.builder();
        new WebMvcConfiguration(null, null).webJsonCustomizer().customize(builder);
        return builder.build();
    }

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

    private void runTasks() {
        while (!tasks.isEmpty()) {
            tasks.remove().run();
        }
    }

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
