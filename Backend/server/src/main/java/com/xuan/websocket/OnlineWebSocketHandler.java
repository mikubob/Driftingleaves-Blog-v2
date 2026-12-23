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

/**
 * 在线人数 WebSocket 处理器 - 负责单实例在线连接生命周期、票据加入校验、心跳保活与人数快照广播
 * 成员状态变更与去重快照计算在同步锁内保持一致，外部票据/会话复查及网络发送统一卸载到虚拟线程在锁外执行；并通过每连接快照锁与最新帧比对防止乱序发送旧人数覆盖新人数。
 */
@Slf4j
@Component
public class OnlineWebSocketHandler extends TextWebSocketHandler {

    /**
     * 在线业务服务，用于消费一次性票据与定时复查已登录会话活性
     */
    private final IOnlineService onlineService;

    /**
     * JSON 序列化器，用于编码响应消息与错误帧
     */
    private final JsonMapper json;

    /**
     * 严格模式 JSON 读取器，拒绝重复键的客户端消息帧
     */
    private final ObjectReader messages;

    /**
     * 全局 UTC 时钟，用于计算首帧超时、心跳超时与频控窗口
     */
    private final Clock clock;

    /**
     * 虚拟线程任务执行器，用于在锁外异步执行外部校验与网络 I/O
     */
    private final ExecutorService executor;

    /**
     * 当前活跃及待验证的 WebSocket 连接成员表（键为 WebSocket Session ID）
     */
    private final Map<String, Member> members = new HashMap<>();

    /**
     * 最近一次已对外广播的在线人数快照，用于判断人数是否发生变化
     */
    private Counts published = new Counts(0, 0);

    /**
     * 容器停机标志，置为 true 后拒绝登记新连接并平滑关闭已有连接
     */
    private boolean stopped;

    /**
     * 构造在线统计 WebSocket 处理器
     *
     * @param onlineService 在线票据核销与会话复查服务
     * @param json JSON 映射器
     * @param clock 全局 UTC 时钟
     * @param executor 后台虚拟线程执行器
     */
    public OnlineWebSocketHandler(IOnlineService onlineService, JsonMapper json, Clock clock,
            @Qualifier("virtualTaskExecutor") ExecutorService executor) {
        this.onlineService = onlineService;
        this.json = json;
        this.messages = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
        this.clock = clock;
        this.executor = executor;
    }

    /**
     * WebSocket 连接建立回调
     * 限制单帧文本与二进制消息最大 1024 字节，登记待加入成员；若服务正在停机则直接关闭连接。
     *
     * @param session 新建立的 WebSocket 会话
     */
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

    /**
     * 处理客户端发来的文本帧（仅接受 join 与 ping 两类严格格式协议）
     * 执行单连接超长拦截、每分钟 30 条消息频控以及状态机校验，票据验证与 pong 写回均交由虚拟线程在锁外执行。
     *
     * @param session 当前 WebSocket 会话
     * @param message 收到的文本消息帧
     */
    @Override
    protected synchronized void handleTextMessage(WebSocketSession session, TextMessage message) {
        // 1. 确认成员有效且未发生首帧或心跳超时
        Member member = members.get(session.getId());
        long now = clock.millis();
        if (member == null || expired(member, now)) {
            return;
        }

        // 2. 拦截超长消息帧并执行单连接每分钟 30 条消息频率限制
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

        // 3. 解析严格 JSON 消息，按未加入仅允许 join、已加入仅允许 ping 的状态机分派处理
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

    /**
     * 拒绝所有二进制消息帧，按非法协议关闭连接
     *
     * @param session 当前 WebSocket 会话
     * @param message 收到的二进制消息帧
     */
    @Override
    protected synchronized void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        rejectMessage(members.get(session.getId()));
    }

    /**
     * 连接关闭回调，移除成员并在必要时触发在线人数重算广播
     *
     * @param session 已关闭的 WebSocket 会话
     * @param status 关闭状态码
     */
    @Override
    public synchronized void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        remove(members.get(session.getId()), null, null);
    }

    /**
     * 底层传输异常回调，按服务不可用移除并清理连接
     *
     * @param session 发生异常的 WebSocket 会话
     * @param error 底层传输异常
     */
    @Override
    public synchronized void handleTransportError(WebSocketSession session, Throwable error) {
        fail(members.get(session.getId()), unavailable());
    }

    /**
     * 在锁外执行首次加入票据核销或定时登录会话活性复查
     * 传入非空票据时执行首次核销并绑定身份；传入 null 时仅复查原登录账号与令牌仍处于有效状态。
     *
     * @param member 目标连接成员
     * @param ticket 首次加入携带的一次性票据；定时复查传 null
     */
    private void verify(Member member, String ticket) {
        try {
            // 1. 锁外执行 Redis/数据库核验，避免阻塞其他连接的消息与广播同步块
            OnlineBinding binding = member.binding;
            if (ticket != null) {
                var attributes = member.session.getAttributes();
                binding = onlineService.consume(ticket, (String) attributes.get(OnlineHandshakeInterceptor.SITE_ATTRIBUTE),
                        (String) attributes.get(OnlineHandshakeInterceptor.ORIGIN_ATTRIBUTE));
            } else {
                onlineService.requireActive(binding);
            }

            // 2. 回到同步块复核连接未断开且未超时，更新校验时间并在首次加入时触发广播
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

    /**
     * 检查并清理已断开、首帧 join 超时（5 秒）或心跳超时（75 秒）的连接
     * 心跳超时后立即移除，确保无法通过迟到的 ping 或在途复查结果恢复计数。
     *
     * @param member 待检查的连接成员
     * @param now 当前 UTC 毫秒时间戳
     * @return 已失效并触发清理返回 true，仍存活返回 false
     */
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

    /**
     * 每秒定时巡检所有在线连接：清理超时连接并对已登录连接每 25 秒复查一次原会话活性
     * 通过 checking 标志保证每个已登录连接同一时刻最多只有一个在途复查任务。
     */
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

    /**
     * 重新汇总在线人数并按需异步推送给目标连接
     * 当去重人数发生变化时向全体已加入连接广播最新快照；人数未变时仅向刚加入的新连接单播当前快照。
     *
     * @param joining 本次新加入的连接成员；因断开触发重算时为 null
     */
    private void publish(Member joining) {
        // 1. 重新计算去重人数，人数未变且无新加入成员时跳过广播
        Counts counts = OnlineBinding.count(members.values().stream().map(member -> member.binding).toList());
        boolean changed = !counts.equals(published);
        if (!changed && joining == null) {
            return;
        }

        // 2. 构造统一的 online.count 文本帧并更新成员最新帧引用，由虚拟线程异步投递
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

    /**
     * 串行发送成员的最新人数快照帧
     * 虚拟线程调度顺序不固定，加锁后若发现已有更新的快照覆盖了 {@code member.latest} 则跳过本次旧帧，避免旧人数倒流覆盖新人数。
     *
     * @param member 目标连接成员
     * @param frame 待发送的快照文本帧
     */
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

    /**
     * 向单个连接发送文本帧，发送失败时按服务端异常移除该连接
     *
     * @param member 目标连接成员
     * @param frame 待发送的文本消息帧
     */
    private void send(Member member, TextMessage frame) {
        try {
            member.session.sendMessage(frame);
        } catch (IOException | RuntimeException failure) {
            remove(member, CloseStatus.SERVER_ERROR, null);
        }
    }

    /**
     * 根据业务异常状态码映射 WebSocket 关闭码并移除连接
     *
     * @param member 目标连接成员
     * @param error 触发断连的业务异常
     */
    private void fail(Member member, BusinessException error) {
        CloseStatus status = error.getStatus() == 503 ? CloseStatus.SERVER_ERROR : CloseStatus.POLICY_VIOLATION;
        remove(member, status, error);
    }

    /**
     * 从成员表原子移除连接，异步发送错误并关闭底层会话，必要时重算并广播在线人数
     *
     * @param member 待移除的连接成员
     * @param status 需要发送的 WebSocket 关闭状态，null 表示连接已由对端关闭
     * @param error 需要先发送给客户端的错误帧信息，可为 null
     */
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

    /**
     * 在锁外先写出可选错误帧再关闭 WebSocket 会话
     *
     * @param member 目标连接成员
     * @param status WebSocket 关闭状态
     * @param error 可选业务错误详情
     */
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

    /**
     * 容器停机清理回调
     * 标记停止状态并清空成员表后，逐一向在连客户端发送 GOING_AWAY 平滑关闭连接。
     */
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

    /**
     * 组装统一成功响应信封文本帧
     *
     * @param type 消息类型（如 pong、online.count）
     * @param data 在线人数快照负载，pong 响应传 null
     * @return 序列化后的 WebSocket 文本消息帧
     */
    private TextMessage success(String type, Snapshot data) {
        return new TextMessage(json.writeValueAsString(
                new Envelope(type, ErrorCodeConstant.OK, MessageConstant.SUCCESS, data, List.of())));
    }

    /**
     * 按协议非法（400）断开指定连接
     *
     * @param member 违规连接成员
     */
    private void rejectMessage(Member member) {
        fail(member, new BusinessException(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.ONLINE_PROTOCOL_INVALID));
    }

    /**
     * 构造在线统计服务暂不可用（503）业务异常
     *
     * @return 503 服务不可用异常
     */
    private BusinessException unavailable() {
        return new BusinessException(503, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.ONLINE_UNAVAILABLE);
    }

    /**
     * 在线人数广播数据快照记录
     *
     * @param onlineCount 当前总在线人数（字符串表示）
     * @param userCount 当前在线登录用户数（字符串表示）
     * @param guestCount 当前在线匿名访客数（字符串表示）
     * @param serverTime 服务端 UTC 快照时间
     */
    private record Snapshot(String onlineCount, String userCount, String guestCount, LocalDateTime serverTime) {}

    /**
     * WebSocket 统一消息信封记录
     *
     * @param type 帧消息类型（online.count、pong、error）
     * @param code 业务状态码
     * @param msg 提示消息
     * @param data 负载数据
     * @param errors 字段错误列表
     */
    private record Envelope(String type, String code, String msg, Snapshot data, List<Object> errors) {}

    /**
     * 单个在线连接状态封装类 - 维护并发安全发送包装器、心跳窗口、频控计数与快照发送锁
     */
    private static class Member {
        /**
         * 具备发送超时（5 秒）与写缓冲区上限（16 KiB）的并发安全会话装饰器
         */
        final WebSocketSession session;

        /**
         * 保护单连接在线人数快照按序发送的互斥锁
         */
        final ReentrantLock snapshotLock = new ReentrantLock();

        /**
         * 最近待发送的在线人数快照帧引用，用于丢弃乱序到达的旧快照
         */
        volatile TextMessage latest;

        /**
         * 加入校验通过后的在线身份绑定信息，完成 join 前为 null
         */
        OnlineBinding binding;

        /**
         * 最近一次建立连接、成功加入或收到合法 ping 的时间戳（UTC 毫秒）
         */
        long lastSeen;

        /**
         * 最近一次完成登录会话活性复查的时间戳（UTC 毫秒）
         */
        long checkedAt;

        /**
         * 当前单连接消息频控 60 秒窗口起点（UTC 毫秒）
         */
        long windowAt;

        /**
         * 当前 60 秒窗口内已接收到的客户端消息条数
         */
        int messages;

        /**
         * 是否已有在途的异步票据验证或会话复查任务
         */
        boolean checking;

        /**
         * 初始化连接成员状态并包装并发安全会话
         *
         * @param session 原始 WebSocket 会话
         * @param now 连接建立时的 UTC 毫秒时间戳
         */
        Member(WebSocketSession session, long now) {
            this.session = new ConcurrentWebSocketSessionDecorator(session, 5000, 16 * 1024);
            lastSeen = now;
            windowAt = now;
        }
    }
}
