package com.xuan.policy;

import com.xuan.constant.AuthMessages;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.StatusConstant;
import com.xuan.entity.SysUser;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.UserMapper;
import com.xuan.model.OnlineBinding;
import com.xuan.session.SessionManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 在线身份检查，离开 HTTP 请求后仍检查原会话和账号，不凭统计标识恢复登录。
 */
@Component
@RequiredArgsConstructor
public class OnlineIdentityPolicy {
    private final SessionManager sessionManager;
    private final UserMapper userMapper;

    /**
     * 检查在线用户，重新查询原会话和账号启用状态，查询失败时不能改为访客继续。
     *
     * @param binding 连接绑定的原始身份
     */
    public void requireActive(OnlineBinding binding) {
        // 1. 匿名连接无需检查账号
        if (binding.getUserId() == null) {
            return;
        }
        // 2. 核对原会话及账号当前状态
        sessionManager.requireOriginalActive(binding.getUserId(), binding.getTokenHash(), binding.getExpiresAt());
        SysUser user = userMapper.selectById(binding.getUserId());
        if (user == null) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED.value(), ErrorCode.UNAUTHENTICATED, AuthMessages.LOGIN_REQUIRED);
        }
        if (user.getStatus() != StatusConstant.ENABLED) {
            throw new BusinessException(HttpStatus.FORBIDDEN.value(), ErrorCode.ACCOUNT_DISABLED, AuthMessages.ACCOUNT_DISABLED);
        }
    }
}
