package com.xuan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 第三方账号绑定实体类 - 表示本站用户与外部 OAuth 平台的身份绑定信息
 * 映射 sys_user_oauth 表，基于 JustAuth 维护平台来源与唯一用户标识；每名用户在每个平台仅绑定一个账号，不持久化第三方 Token
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("sys_user_oauth")
public class SysUserOAuth implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，第三方账号绑定ID
     */
    @TableId(value = "oauth_id", type = IdType.AUTO)
    private Long oauthId;

    /**
     * 关联的本站用户ID，Sa-Token 使用该ID建立登录会话
     */
    @TableField("user_id")
    private Long userId;

    /**
     * JustAuth 第三方平台标识，由服务端统一规范为 QQ、GITHUB 等大写字符串
     */
    @TableField("source")
    private String source;

    /**
     * JustAuth 返回的第三方稳定用户唯一标识，保留大小写，不得使用昵称或邮箱替代
     */
    @TableField("uuid")
    @ToString.Exclude
    private String uuid;

    /**
     * 绑定创建时间，由数据库自动填充，应用层无需赋值
     */
    @TableField("create_time")
    private LocalDateTime createTime;
}
