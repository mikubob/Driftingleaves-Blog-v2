package com.xuan.aspect;

import cn.dev33.satoken.exception.NotLoginException;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.SiteConfigConstant;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserUpdateDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.CategoryCreateDTO;
import com.xuan.dto.CategoryUpdateDTO;
import com.xuan.dto.ConfigWriteDTO;
import com.xuan.dto.ExperienceCreateDTO;
import com.xuan.dto.ExperienceWriteDTO;
import com.xuan.dto.LinkCreateDTO;
import com.xuan.dto.LinkWriteDTO;
import com.xuan.dto.MenuCreateDTO;
import com.xuan.dto.MenuUpdateDTO;
import com.xuan.dto.MessageEditDTO;
import com.xuan.dto.MusicCreateDTO;
import com.xuan.dto.MusicWriteDTO;
import com.xuan.dto.PermissionCreateDTO;
import com.xuan.dto.PermissionUpdateDTO;
import com.xuan.dto.RoleCreateDTO;
import com.xuan.dto.RoleGrantDTO;
import com.xuan.dto.RoleUpdateDTO;
import com.xuan.dto.SiteOwnerProfileWriteDTO;
import com.xuan.dto.SkillCreateDTO;
import com.xuan.dto.SkillWriteDTO;
import com.xuan.dto.SocialCreateDTO;
import com.xuan.dto.SocialWriteDTO;
import com.xuan.dto.TagWriteDTO;
import com.xuan.dto.UserRolesDTO;
import com.xuan.entity.BlogCategory;
import com.xuan.entity.BlogFriendLink;
import com.xuan.entity.BlogMusic;
import com.xuan.entity.BlogTag;
import com.xuan.entity.CvExperience;
import com.xuan.entity.CvSkill;
import com.xuan.entity.HomeSocialLink;
import com.xuan.entity.SiteOwnerProfile;
import com.xuan.entity.SysOperationLog;
import com.xuan.enumeration.OperationLogType;
import com.xuan.exception.BusinessException;
import com.xuan.mapper.OperationLogMapper;
import com.xuan.properties.AuthProperties;
import com.xuan.service.IOperationLogService;
import com.xuan.utils.IpUtils;
import com.xuan.utils.SessionUtils;
import com.xuan.vo.ArticleAdminDetailVO;
import com.xuan.vo.FileVO;
import com.xuan.vo.MenuVO;
import com.xuan.vo.MessagePrivateVO;
import com.xuan.vo.PermissionVO;
import com.xuan.vo.RoleVO;
import com.xuan.vo.UserAdminVO;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.PropertyAccessorFactory;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 操作日志切面 - 拦截管理端写操作并记录审计日志
 * 切面优先级为 200，运行于业务写事务内部：成功日志与业务数据在同一事务内同步提交，写入失败则整体回滚；事务回滚或异常时通过事务完成回调异步补写失败日志，并对入参与错误码执行白名单脱敏。
 */
@Aspect
@Component
@Order(200)
@RequiredArgsConstructor
public class OperationLogAspect {

    /**
     * 允许写入审计失败原因的安全业务错误码白名单
     */
    private static final Set<String> SAFE_ERRORS = Set.of(ErrorCodeConstant.VALIDATION_ERROR, ErrorCodeConstant.UNAUTHENTICATED, ErrorCodeConstant.FORBIDDEN,
            ErrorCodeConstant.ACCOUNT_DISABLED, ErrorCodeConstant.NOT_FOUND, ErrorCodeConstant.STATE_CONFLICT, ErrorCodeConstant.UNIQUE_CONFLICT,
            ErrorCodeConstant.REAUTH_REQUIRED, ErrorCodeConstant.SERVICE_UNAVAILABLE, ErrorCodeConstant.LAST_ADMIN, ErrorCodeConstant.RESOURCE_IN_USE,
            ErrorCodeConstant.PAYLOAD_TOO_LARGE, ErrorCodeConstant.EMAIL_CODE_INVALID);

    /**
     * 各类请求 DTO 允许记录到审计日志的字段白名单
     * 新增 DTO 或业务字段时必须同步登记，严禁自动反射序列化全部字段而将密码、密钥等凭据带入日志。
     */
    private static final Map<Class<?>, Set<String>> DATA_FIELDS = Map.ofEntries(
            Map.entry(AdminUserCreateDTO.class, Set.of("username", "nickname", "email", "avatar", "intro", "status")),
            Map.entry(AdminUserUpdateDTO.class, Set.of("nickname", "email", "avatar", "intro")),
            Map.entry(UserRolesDTO.class, Set.of("roleIds")),
            Map.entry(ArticleWriteDTO.class, Set.of("title", "slug", "summary", "categoryId", "coverUrl", "articleType",
                    "originalUrl", "visibility", "isTop", "allowComment", "markdownContent", "tagIds")),
            Map.entry(CategoryCreateDTO.class, Set.of("categoryName", "slug", "description", "sortOrder", "status")),
            Map.entry(CategoryUpdateDTO.class, Set.of("categoryName", "slug", "description", "sortOrder")),
            Map.entry(TagWriteDTO.class, Set.of("tagName", "slug")),
            Map.entry(RoleCreateDTO.class, Set.of("roleCode", "roleName", "description", "dataScope", "status")),
            Map.entry(RoleUpdateDTO.class, Set.of("roleName", "description", "dataScope")),
            Map.entry(RoleGrantDTO.class, Set.of("permissionIds", "menuIds")),
            Map.entry(PermissionCreateDTO.class, Set.of("permissionCode", "permissionName", "module", "description", "status")),
            Map.entry(PermissionUpdateDTO.class, Set.of("permissionName", "module", "description")),
            Map.entry(MenuCreateDTO.class, Set.of("parentId", "menuCode", "menuName", "menuType", "routeName", "path",
                    "component", "icon", "permissionId", "sortOrder", "isVisible", "keepAlive", "status")),
            Map.entry(MenuUpdateDTO.class, Set.of("parentId", "menuName", "menuType", "routeName", "path",
                    "component", "icon", "permissionId", "sortOrder", "isVisible", "keepAlive")),
            Map.entry(LinkCreateDTO.class, Set.of("linkName", "url", "avatar", "description", "sortOrder", "status")),
            Map.entry(LinkWriteDTO.class, Set.of("linkName", "url", "avatar", "description", "sortOrder")),
            Map.entry(ConfigWriteDTO.class, Set.of("configValue", "description", "isPublic")),
            Map.entry(SiteOwnerProfileWriteDTO.class, Set.of("nickname", "tagline", "description", "avatar",
                    "website", "publicEmail", "githubUrl", "location")),
            Map.entry(SocialCreateDTO.class, Set.of("name", "icon", "url", "sortOrder", "status")),
            Map.entry(SocialWriteDTO.class, Set.of("name", "icon", "url", "sortOrder")),
            Map.entry(ExperienceCreateDTO.class, Set.of("experienceType", "title", "subtitle", "logoUrl", "content",
                    "startDate", "endDate", "sortOrder", "status")),
            Map.entry(ExperienceWriteDTO.class, Set.of("experienceType", "title", "subtitle", "logoUrl", "content",
                    "startDate", "endDate", "sortOrder")),
            Map.entry(SkillCreateDTO.class, Set.of("name", "description", "icon", "sortOrder", "status")),
            Map.entry(SkillWriteDTO.class, Set.of("name", "description", "icon", "sortOrder")),
            Map.entry(MusicCreateDTO.class, Set.of("title", "artist", "album", "overrideFields", "durationSeconds", "coverUrl", "audioUrl",
                    "lyricUrl", "lyricType", "sortOrder", "status")),
            Map.entry(MusicWriteDTO.class, Set.of("title", "artist", "album", "overrideFields", "durationSeconds", "coverUrl", "audioUrl",
                    "lyricUrl", "lyricType", "sortOrder")),
            Map.entry(MessageEditDTO.class, Set.of("content", "contentFormat", "notifyReply")));

    /**
     * 允许直接记录的标量参数名白名单
     */
    private static final Set<String> SCALAR_FIELDS = Set.of("id", "userId", "roleId", "permissionId", "menuId",
            "status", "key", "until", "expected");

    /**
     * 站点配置写入时允许记录的配置项键名白名单
     */
    private static final Set<String> CONFIG_FIELDS = Set.of("title", "description", "icp", "publicSecurityRecord",
            "startDate", SiteConfigConstant.ENABLED, SiteConfigConstant.REVIEW_REQUIRED);

    /**
     * 操作日志数据访问层，用于同事务同步写入成功日志
     */
    private final OperationLogMapper operationLogMapper;

    /**
     * 操作日志业务服务，用于在事务回滚后独立写入失败日志
     */
    private final IOperationLogService operationLogService;

    /**
     * 会话工具类，用于获取当前操作人用户 ID
     */
    private final SessionUtils sessionUtils;

    /**
     * 认证安全配置，提供受信任代理网段以解析真实客户端 IP
     */
    private final AuthProperties authProperties;

    /**
     * 全局 UTC 时钟
     */
    private final Clock clock;

    /**
     * JSON 序列化器，用于序列化脱敏后的操作参数
     */
    private final JsonMapper jsonMapper;

    /**
     * 环绕拦截带 {@link OperationLog} 注解的写操作方法并完成审计落库
     * 先提取脱敏后的 JSON 参数供成功与失败日志共用，不记录响应体内容或原始异常信息。
     *
     * @param point 被拦截的方法连接点
     * @param operation 方法上的操作日志注解配置
     * @return 被拦截业务方法的执行返回值
     * @throws Throwable 业务方法抛出的原始异常或非写事务调用引发的状态异常
     */
    @Around("@annotation(operation)")
    public Object around(ProceedingJoinPoint point, OperationLog operation) throws Throwable {
        // 1. 校验当前处于活动写事务，避免成功日志脱离业务事务提交
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("操作审计必须在业务写事务内执行");
        }

        // 2. 组装基础审计记录，批量操作仅选中单条时降级记录为单条操作类型与目标 ID
        SysOperationLog log = new SysOperationLog();
        log.setUserId(sessionUtils.currentUserId());
        Map<String, Object> data = operationData(point);
        OperationLogType operationType = operation.type();
        if (data.get("ids") instanceof List<?> ids && ids.size() == 1) {
            operationType = operationType.getSingleType();
            log.setTargetId(Long.valueOf((String) ids.getFirst()));
        }
        log.setOperationType(operationType.getCode());
        log.setOperationTarget(operation.target());
        log.setPermissionCode(operation.permission());
        log.setOperationTime(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        if (operation.targetIdArgument() >= 0) {
            log.setTargetId((Long) point.getArgs()[operation.targetIdArgument()]);
        }
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            log.setIpAddress(IpUtils.clientIp(attributes.getRequest(), authProperties.getTrustedProxies()));
        }
        log.setOperationData(jsonMapper.writeValueAsString(data));

        // 3. 注册事务完成回调，确保业务异常、外层回滚或提交阶段失败都能补记失败日志
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务结束回调
             * 当事务状态不是已提交时，补充默认失败码并触发失败日志写入。
             *
             * @param status 事务完成状态码
             */
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    log.setResult(StatusConstant.LOG_FAILURE);
                    if (log.getErrorMessage() == null) {
                        log.setErrorMessage("TRANSACTION_NOT_COMMITTED");
                    }
                    operationLogService.writeFailure(log);
                }
            }
        });
        try {
            // 4. 执行目标业务方法，并在创建操作缺少目标 ID 时从返回值提取主键
            Object result = point.proceed();
            if (log.getTargetId() == null) {
                log.setTargetId(createdId(result));
            }

            // 5. 在当前业务事务提交前同步写入成功日志，确保日志与业务变更原子一致
            log.setResult(StatusConstant.LOG_SUCCESS);
            operationLogMapper.insertLog(log);
            return result;
        } catch (Throwable error) {
            // 6. 仅记录脱敏后的安全错误码，原始异常继续向上抛出交由外层事务回滚
            log.setErrorMessage(safeError(error));
            throw error;
        }
    }

    /**
     * 提取允许记入审计日志的请求参数
     * 仅保留白名单 DTO 字段、标量参数及批量 ID 列表，文件上传仅记录元信息而不读取文件内容。
     *
     * @param point 被拦截的方法连接点
     * @return 脱敏后的参数键值映射
     */
    private Map<String, Object> operationData(ProceedingJoinPoint point) {
        String[] names = ((MethodSignature) point.getSignature()).getParameterNames();
        Object[] arguments = point.getArgs();
        Map<String, Object> data = new LinkedHashMap<>();
        for (int index = 0; index < arguments.length; index++) {
            Object argument = arguments[index];
            String name = names[index];
            if (argument instanceof List<?> selected && ("items".equals(name) || "ids".equals(name))) {
                List<?> ids = selected.stream().filter(String.class::isInstance).toList();
                data.put("ids", ids);
                data.put("selectedCount", Integer.toString(ids.size()));
            } else if (argument instanceof MultipartFile file) {
                data.put(name, new Upload(file.getOriginalFilename(), file.getContentType(), Long.toString(file.getSize())));
            } else if (argument != null && DATA_FIELDS.containsKey(argument.getClass())) {
                data.put(name, auditFields(argument));
            } else if (SCALAR_FIELDS.contains(name) && (argument == null || argument instanceof String
                    || argument instanceof Long || argument instanceof Integer)) {
                data.put(name, argument);
            }
        }
        return data;
    }

    /**
     * 上传文件审计摘要记录 - 仅保留文件名、内容类型与字节大小
     *
     * @param originalFilename 原始上传文件名
     * @param contentType 文件 MIME 类型
     * @param sizeBytes 文件大小（字节，字符串表示）
     */
    private record Upload(String originalFilename, String contentType, String sizeBytes) {
    }

    /**
     * 按白名单提取指定 DTO 对象的审计字段
     * 严格过滤未登记属性，避免凭据泄露；针对配置写入对象还需按配置键白名单二次筛选。
     *
     * @param argument 已登记的 DTO 参数实例
     * @return 仅包含白名单字段的键值映射
     */
    private Map<String, Object> auditFields(Object argument) {
        Map<String, Object> result = new LinkedHashMap<>();
        var properties = PropertyAccessorFactory.forBeanPropertyAccess(argument);
        for (String field : DATA_FIELDS.get(argument.getClass())) {
            Object value = properties.getPropertyValue(field);
            if (argument instanceof ConfigWriteDTO && value instanceof Map<?, ?> config) {
                Map<String, Object> fields = new LinkedHashMap<>();
                for (String key : CONFIG_FIELDS) {
                    Object item = config.get(key);
                    if (item instanceof String || item instanceof Number || item instanceof Boolean) {
                        fields.put(key, item);
                    }
                }
                value = fields;
            }
            result.put(field, value);
        }
        return result;
    }

    /**
     * 从已知创建接口的返回对象中提取新建资源的主键 ID
     *
     * @param value 目标业务方法的返回值
     * @return 提取到的主键 ID；返回值为空或类型不在已知清单内时返回 null
     */
    private Long createdId(Object value) {
        if (value == null) {
            return null;
        }
        // 仅从已知响应对象中提取主键，避免依赖不稳定的反射推断
        return switch (value) {
            case UserAdminVO user -> user.getUserId();
            case RoleVO role -> role.getRoleId();
            case PermissionVO permission -> permission.getPermissionId();
            case MenuVO menu -> menu.getMenuId();
            case ArticleAdminDetailVO article -> article.getArticleId();
            case BlogCategory category -> category.getCategoryId();
            case BlogTag tag -> tag.getTagId();
            case BlogFriendLink link -> link.getLinkId();
            case FileVO file -> file.getFileId();
            case MessagePrivateVO row -> row.getMessageId();
            case SiteOwnerProfile row -> row.getProfileId();
            case HomeSocialLink row -> row.getSocialId();
            case CvExperience row -> row.getExperienceId();
            case CvSkill row -> row.getSkillId();
            case BlogMusic row -> row.getMusicId();
            default -> null;
        };
    }

    /**
     * 将异常映射为允许写入审计日志的脱敏错误码
     * 仅保留安全错误码白名单中的固定枚举值，绝不保存原始异常消息或堆栈。
     *
     * @param error 业务方法抛出的异常对象
     * @return 脱敏后的标准错误码
     */
    private String safeError(Throwable error) {
        // 1. 保留未登录异常和白名单内的已知业务错误码
        if (error instanceof NotLoginException) {
            return ErrorCodeConstant.UNAUTHENTICATED;
        }
        if (error instanceof BusinessException business && SAFE_ERRORS.contains(business.getCode())) {
            return business.getCode();
        }
        // 2. 其余数据库与系统异常统一归类，避免将敏感 SQL 或异常原文落库
        if (error instanceof DuplicateKeyException) {
            return ErrorCodeConstant.UNIQUE_CONFLICT;
        }
        return error instanceof DataAccessException ? ErrorCodeConstant.SERVICE_UNAVAILABLE : ErrorCodeConstant.INTERNAL_ERROR;
    }
}
