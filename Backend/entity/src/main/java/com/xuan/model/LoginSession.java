package com.xuan.model;

import com.xuan.vo.SessionVO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;

/**
 * 保存登录事务的内部结果，令牌只交给对应的登录入口，不在日志中输出。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginSession implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 登录令牌
    private String token;

    // 会话响应数据
    private SessionVO response;

    /**
     * 仅输出类型名，避免泄露登录凭据。
     *
     * @return 隐藏令牌后的会话摘要
     */
    @Override
    public String toString() {
        return "LoginSession";
    }
}
