package com.xuan.websocket;

import com.xuan.constant.StatusConstant;
import com.xuan.entity.SysUser;
import com.xuan.integration.OnlineTicketStore;
import com.xuan.integration.SessionManager;
import com.xuan.mapper.UserMapper;
import com.xuan.model.OnlineBinding;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ExecutorService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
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
    private final JsonMapper json = JsonMapper.builder().build();
    private final OnlineTicketStore tickets = mock(OnlineTicketStore.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"), ZoneOffset.UTC);
    private final UserMapper users = mock(UserMapper.class);
    private final SessionManager sessions = mock(SessionManager.class);
    private final OnlineWebSocketHandler handler =
            new OnlineWebSocketHandler(tickets, sessions, users, json, clock, executor);
    private int nextId;

    @BeforeEach
    void queueTasks() {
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
            JsonNode data = json.readTree(frame.getPayload()).path("data");
            snapshots.put(session, data);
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
        JsonNode snapshot = snapshots.get(session);
        assertEquals(total, snapshot.path("onlineCount").asString());
        assertEquals(users, snapshot.path("userCount").asString());
        assertEquals(guests, snapshot.path("guestCount").asString());
    }
}
