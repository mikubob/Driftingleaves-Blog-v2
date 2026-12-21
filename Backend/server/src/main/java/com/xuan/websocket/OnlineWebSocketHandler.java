package com.xuan.websocket;

import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.service.IOnlineService;
import com.xuan.websocket.OnlineBinding.Counts;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.locks.ReentrantLock;

/** 单实例在线人数。成员变更与快照计算同步，外部查询和网络写入在锁外执行。 */
@Slf4j
@Component
public class OnlineWebSocketHandler extends TextWebSocketHandler {

    private final IOnlineService onlineService;
    private final JsonMapper json;
    private final ObjectReader messages;
    private final Clock clock;
    private final ExecutorService executor;
    private final Map<String, Member> members = new HashMap<>();
    private Counts published = new Counts(0, 0);
    private boolean stopped;

    public OnlineWebSocketHandler(IOnlineService onlineService, JsonMapper json, Clock clock,
            @Qualifier("virtualTaskExecutor") ExecutorService executor) {
        this.onlineService = onlineService;
        this.json = json;
        this.messages = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        this.clock = clock;
        this.executor = executor;
    }

    @Override
    public synchronized void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(1024);
        session.setBinaryMessageSizeLimit(1024);
        Member member = new Member(session, clock.millis());
        if (stopped) {
            executor.execute(() -> close(member, CloseStatus.GOING_AWAY, null));
        } else {
            members.put(session.getId(), member);
        }
    }

    @Override
    protected synchronized void handleTextMessage(WebSocketSession session, TextMessage message) {
        Member member = members.get(session.getId());
        long now = clock.millis();
        if (member == null || expired(member, now)) {
            return;
        }
        if (message.getPayloadLength() > 1024) {
            remove(member, CloseStatus.TOO_BIG_TO_PROCESS, null);
            return;
        }
        if (now - member.windowAt >= 60_000) {
            member.windowAt = now;
            member.messages = 0;
        }
        if (++member.messages > 30) {
            fail(member, new BusinessException(429, ErrorCodeConstant.RATE_LIMITED, MessageConstant.ONLINE_RATE_LIMITED));
            return;
        }
        try {
            JsonNode body = messages.readTree(message.getPayload());
            String type = body.path("type").stringValue();
            if ("join".equals(type) && member.binding == null && !member.checking
                    && body.size() == 2 && body.path("ticket").isString()) {
                member.checking = true;
                executor.execute(() -> verify(member, body.path("ticket").stringValue()));
            } else if ("ping".equals(type) && member.binding != null && body.size() == 1) {
                member.lastSeen = now;
                executor.execute(() -> send(member, success("pong", null)));
            } else {
                rejectMessage(member);
            }
        } catch (JacksonException malformed) {
            rejectMessage(member);
        }
    }

    @Override
    protected synchronized void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        rejectMessage(members.get(session.getId()));
    }

    @Override
    public synchronized void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        remove(members.get(session.getId()), null, null);
    }

    @Override
    public synchronized void handleTransportError(WebSocketSession session, Throwable error) {
        fail(members.get(session.getId()), unavailable());
    }

    /** 首次加入核验并消费票据，复查只核对原会话与账号。 */
    private void verify(Member member, String ticket) {
        try {
            OnlineBinding binding = member.binding;
            if (ticket != null) {
                var attributes = member.session.getAttributes();
                binding = onlineService.consume(ticket, (String) attributes.get(OnlineHandshakeInterceptor.SITE_ATTRIBUTE),
                        (String) attributes.get(OnlineHandshakeInterceptor.ORIGIN_ATTRIBUTE));
            } else {
                onlineService.requireActive(binding);
            }

            synchronized (this) {
                long now = clock.millis();
                if (members.get(member.session.getId()) != member || expired(member, now)) {
                    return;
                }
                member.checking = false;
                member.checkedAt = now;
                if (ticket != null) {
                    member.binding = binding;
                    member.lastSeen = now;
                    publish(member);
                }
            }
        } catch (BusinessException error) {
            fail(member, error);
        } catch (JacksonException malformed) {
            rejectMessage(member);
        } catch (RuntimeException failure) {
            fail(member, unavailable());
        }
    }

    /** 心跳超时后不能通过迟到的 ping 或查询结果恢复计数。 */
    private boolean expired(Member member, long now) {
        if (!member.session.isOpen()) {
            remove(member, null, null);
        } else if (member.binding == null && now - member.lastSeen >= 5000) {
            rejectMessage(member);
        } else if (now - member.lastSeen >= 75_000) {
            remove(member, new CloseStatus(4000, MessageConstant.HEARTBEAT_CLOSE_REASON), null);
        } else {
            return false;
        }
        return true;
    }

    /** 每个已登录连接最多同时进行一次复查。 */
    @Scheduled(fixedDelay = 1000)
    public synchronized void sweep() {
        long now = clock.millis();
        for (Member member : List.copyOf(members.values())) {
            if (!expired(member, now) && member.binding != null && member.binding.getUserId() != null
                    && !member.checking && now - member.checkedAt >= 25_000) {
                member.checking = true;
                executor.execute(() -> verify(member, null));
            }
        }
    }

    /** 人数变化时广播给所有已加入的连接，否则只通知新连接。 */
    private void publish(Member joining) {
        Counts counts = OnlineBinding.count(members.values().stream().map(member -> member.binding).toList());
        boolean changed = !counts.equals(published);
        if (!changed && joining == null) {
            return;
        }
        published = counts;
        TextMessage frame = success("online.count", new Snapshot(Integer.toString(counts.users() + counts.guests()),
                Integer.toString(counts.users()), Integer.toString(counts.guests()),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)));
        for (Member member : members.values()) {
            if (member.binding != null && (changed || member == joining)) {
                member.latest = frame;
                executor.execute(() -> sendSnapshot(member, frame));
            }
        }
    }

    /** 虚拟线程执行顺序不固定，跳过已被更新的快照，避免旧人数覆盖新人数。 */
    private void sendSnapshot(Member member, TextMessage frame) {
        member.snapshotLock.lock();
        try {
            if (member.latest == frame) {
                send(member, frame);
            }
        } finally {
            member.snapshotLock.unlock();
        }
    }

    private void send(Member member, TextMessage frame) {
        try {
            member.session.sendMessage(frame);
        } catch (IOException | RuntimeException failure) {
            remove(member, CloseStatus.SERVER_ERROR, null);
        }
    }

    private void fail(Member member, BusinessException error) {
        CloseStatus status = error.getStatus() == 503 ? CloseStatus.SERVER_ERROR : CloseStatus.POLICY_VIOLATION;
        remove(member, status, error);
    }

    private synchronized void remove(Member member, CloseStatus status, BusinessException error) {
        if (member == null || !members.remove(member.session.getId(), member)) {
            return;
        }
        member.latest = null;
        if (status != null) {
            executor.execute(() -> close(member, status, error));
        }
        if (member.binding != null) {
            publish(null);
        }
    }

    private void close(Member member, CloseStatus status, BusinessException error) {
        if (error != null && member.session.isOpen()) {
            send(member, new TextMessage(json.writeValueAsString(
                    new Envelope("error", error.getCode(), error.getMessage(), null, List.of()))));
        }
        try {
            member.session.close(status);
        } catch (IOException | RuntimeException failure) {
            log.debug("在线成员已移除，关闭连接失败，异常类型={}", failure.getClass().getName());
        }
    }

    @PreDestroy
    public void stop() {
        List<Member> closing;
        synchronized (this) {
            stopped = true;
            closing = List.copyOf(members.values());
            members.clear();
        }
        for (Member member : closing) {
            member.latest = null;
            close(member, CloseStatus.GOING_AWAY, null);
        }
    }

    private TextMessage success(String type, Snapshot data) {
        return new TextMessage(json.writeValueAsString(
                new Envelope(type, ErrorCodeConstant.OK, MessageConstant.SUCCESS, data, List.of())));
    }

    private void rejectMessage(Member member) {
        fail(member, new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ONLINE_PROTOCOL_INVALID));
    }

    private BusinessException unavailable() {
        return new BusinessException(503, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ONLINE_UNAVAILABLE);
    }

    private record Snapshot(String onlineCount, String userCount, String guestCount, LocalDateTime serverTime) {}
    private record Envelope(String type, String code, String msg, Snapshot data, List<Object> errors) {}

    private static class Member {
        final WebSocketSession session;
        final ReentrantLock snapshotLock = new ReentrantLock();
        volatile TextMessage latest;
        OnlineBinding binding;
        long lastSeen;
        long checkedAt;
        long windowAt;
        int messages;
        boolean checking;

        Member(WebSocketSession session, long now) {
            this.session = new ConcurrentWebSocketSessionDecorator(session, 5000, 16 * 1024);
            lastSeen = now;
            windowAt = now;
        }
    }
}
