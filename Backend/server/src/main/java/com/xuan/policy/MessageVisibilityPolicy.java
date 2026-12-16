package com.xuan.policy;

import cn.hutool.core.collection.CollUtil;
import com.xuan.constant.MessageCodes;
import com.xuan.constant.ReviewStatus;
import com.xuan.model.MessageNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 根据各级留言的审核状态和首条私密留言的作者判断前台可见性，管理员身份不放宽限制。 */
public final class MessageVisibilityPolicy {

    private MessageVisibilityPolicy() {
    }

    /** 按留言 ID 建立索引，方便逐级查找上级留言。 */
    public static Map<Long, MessageNode> index(List<MessageNode> nodes) {
        Map<Long, MessageNode> result = new HashMap<>();
        nodes.forEach(node -> result.put(node.getMessageId(), node));
        return result;
    }

    /** 从根留言逐级检查当前读者能否查看留言，上级缺失或出现循环时返回 false。 */
    public static boolean visible(long id, Map<Long, MessageNode> nodes, Long viewer) {
        List<MessageNode> path = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        MessageNode row = nodes.get(id);
        while (row != null) {
            if (!seen.add(row.getMessageId())) {
                return false;
            }
            path.add(row);
            if (row.getParentId() == null) {
                break;
            }
            row = nodes.get(row.getParentId());
            if (row == null) {
                return false;
            }
        }
        if (CollUtil.isEmpty(path)) {
            return false;
        }
        Collections.reverse(path);
        Long recipient = null;
        for (MessageNode node : path) {
            boolean own = Objects.equals(viewer, node.getUserId());
            if (node.getStatus() != ReviewStatus.APPROVED && !own) {
                return false;
            }
            if (recipient == null && node.getIsSecret() == MessageCodes.SECRET) {
                recipient = node.getUserId();
            }
            if (recipient != null && !Objects.equals(viewer, recipient) && !own) {
                return false;
            }
        }
        return true;
    }
}
