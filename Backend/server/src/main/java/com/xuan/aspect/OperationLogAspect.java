package com.xuan.aspect;

import cn.dev33.satoken.exception.NotLoginException;
import com.xuan.annotation.OperationLog;
import com.xuan.constant.ErrorCode;
import com.xuan.constant.SiteConfigKeys;
import com.xuan.constant.StatusConstant;
import com.xuan.dto.AdminUserCreateDTO;
import com.xuan.dto.AdminUserUpdateDTO;
import com.xuan.dto.ArticleWriteDTO;
import com.xuan.dto.BatchItemDTO;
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
import com.xuan.model.ResourceVersion;
import com.xuan.properties.AuthProperties;
import com.xuan.session.SessionManager;
import com.xuan.utils.IpUtils;
import com.xuan.vo.ArticleProfileVO;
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
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 记录操作日志，成功日志与业务一起提交，写入失败就回滚；失败日志在回滚后另写。
 */
@Aspect
@Component
@Order(200)
@RequiredArgsConstructor
public class OperationLogAspect {

    private static final Set<String> SAFE_ERRORS = Set.of(ErrorCode.VALIDATION_ERROR, ErrorCode.UNAUTHENTICATED, ErrorCode.FORBIDDEN,
            ErrorCode.ACCOUNT_DISABLED, ErrorCode.NOT_FOUND, ErrorCode.STATE_CONFLICT, ErrorCode.UNIQUE_CONFLICT, ErrorCode.PRECONDITION_REQUIRED,
            ErrorCode.REVISION_CONFLICT, ErrorCode.REAUTH_REQUIRED, ErrorCode.SERVICE_UNAVAILABLE, ErrorCode.LAST_ADMIN, ErrorCode.RESOURCE_IN_USE,
            ErrorCode.PAYLOAD_TOO_LARGE, ErrorCode.EMAIL_CODE_INVALID);
    // 明确列出业务字段，新增 DTO 或字段时需要同步登记，不能自动把凭据带进日志。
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
    private static final Set<String> SCALAR_FIELDS = Set.of("id", "userId", "roleId", "permissionId", "menuId",
            "status", "key", "until", "revision", "expected", "sessionId");
    private static final Set<String> CONFIG_FIELDS = Set.of("title", "description", "icp", "publicSecurityRecord",
            "startDate", SiteConfigKeys.ENABLED, SiteConfigKeys.REVIEW_REQUIRED);
    private final OperationLogMapper operationLogMapper;
    private final FailureAuditWriter failureAuditWriter;
    private final SessionManager sessionManager;
    private final AuthProperties authProperties;
    private final Clock clock;
    private final JsonMapper jsonMapper;

    /**
     * 记录本次操作，先保存 JSON 参数供成功和失败日志共用，不记录响应或异常原文。
     *
     * @param point 被拦截的方法调用
     * @param operation 审计注解配置
     * @return 被拦截方法的返回值
     */
    @Around("@annotation(operation)")
    public Object around(ProceedingJoinPoint point, OperationLog operation) throws Throwable {
        // 1. 确认处于业务写事务并保存审计数据，批量只选一条时记成单条操作。
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("操作审计必须在业务写事务内执行");
        }
        SysOperationLog log = new SysOperationLog();
        log.setUserId(sessionManager.currentUserId());
        ObjectNode data = operationData(point);
        OperationLogType operationType = operation.type();
        if (data.path("ids").size() == 1) {
            operationType = operationType.getSingleType();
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

        // 2. 先登记事务结束回调，业务、外层事务或提交阶段出错都能记录失败。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务未成功提交时，提交失败日志任务。
             */
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    log.setResult(StatusConstant.LOG_FAILURE);
                    if (log.getErrorMessage() == null) {
                        log.setErrorMessage("TRANSACTION_NOT_COMMITTED");
                    }
                    failureAuditWriter.write(log);
                }
            }
        });
        try {
            Object result = point.proceed();
            if (log.getTargetId() == null) {
                log.setTargetId(createdId(result));
            }

            // 3. 成功日志要在提交前写进同一事务，不能异步保存。
            log.setResult(StatusConstant.LOG_SUCCESS);
            operationLogMapper.insertLog(log);
            return result;
        } catch (Throwable error) {
            // 4. 只留下允许记录的失败原因，原异常继续交给外层事务处理。
            log.setErrorMessage(safeError(error));
            throw error;
        }
    }

    /**
     * 提取日志参数，只保存已登记的业务字段，上传只记录文件信息。
     */
    private ObjectNode operationData(ProceedingJoinPoint point) {
        // 1. 遍历切点参数，仅按白名单提取脱敏后的审计摘要。
        String[] names = ((MethodSignature) point.getSignature()).getParameterNames();
        Object[] arguments = point.getArgs();
        ObjectNode data = jsonMapper.createObjectNode();
        for (int index = 0; index < arguments.length; index++) {
            Object argument = arguments[index];
            String name = names[index];

            // 1.1 批量目标只记 ID 列表和选中条数。
            if (argument instanceof List<?> selected && ("items".equals(name) || "ids".equals(name))) {
                ArrayNode ids = jsonMapper.createArrayNode();
                for (Object value : selected) {
                    if (value instanceof BatchItemDTO item) {
                        ids.add(item.getId());
                    } else if (value instanceof String id) {
                        ids.add(id);
                    }
                }
                data.set("ids", ids);
                data.put("selectedCount", Integer.toString(ids.size()));
                continue;
            }

            // 1.2 上传文件只记文件名、类型与字节数，不记二进制内容。
            if (argument instanceof MultipartFile file) {
                ObjectNode metadata = jsonMapper.createObjectNode();
                metadata.put("originalFilename", file.getOriginalFilename());
                metadata.put("contentType", file.getContentType());
                metadata.put("sizeBytes", Long.toString(file.getSize()));
                data.set(name, metadata);
                continue;
            }

            // 1.3 已登记 DTO 仅保留白名单字段；站点配置额外过滤内层允许键。
            if (argument != null && DATA_FIELDS.containsKey(argument.getClass())) {
                ObjectNode value = jsonMapper.valueToTree(argument);
                value.retain(DATA_FIELDS.get(argument.getClass()));
                if (argument instanceof ConfigWriteDTO && value.get("configValue") instanceof ObjectNode config) {
                    ObjectNode fields = jsonMapper.createObjectNode();
                    for (String field : CONFIG_FIELDS) {
                        JsonNode fieldValue = config.get(field);
                        if (fieldValue != null && fieldValue.isValueNode()) {
                            fields.set(field, fieldValue);
                        }
                    }
                    value.set("configValue", fields);
                }
                data.set(name, value);
                continue;
            }

            // 1.4 标量参数仅记录白名单中的简单值。
            if (SCALAR_FIELDS.contains(name)
                    && (argument == null || argument instanceof String
                    || argument instanceof Long || argument instanceof Integer)) {
                data.set(name, jsonMapper.valueToTree(argument));
            }
        }
        return data;
    }

    /**
     * 从已知的创建结果中获取目标 ID。
     */
    private Long createdId(Object value) {
        // 1. 先解开资源版本包装
        if (value == null) {
            return null;
        }
        if (value instanceof ResourceVersion<?> resource) {
            return createdId(resource.getValue());
        }
        // 2. 仅提取已知响应类型的主键
        return switch (value) {
            case UserAdminVO user -> user.getUserId();
            case RoleVO role -> role.getRoleId();
            case PermissionVO permission -> permission.getPermissionId();
            case MenuVO menu -> menu.getMenuId();
            case ArticleProfileVO article -> article.getArticle().getArticleId();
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
     * 获取可记录的错误码，只保留名单中的固定值，不保存异常原文。
     */
    private String safeError(Throwable error) {
        // 1. 保留登录状态和白名单内的业务错误码
        if (error instanceof NotLoginException) {
            return ErrorCode.UNAUTHENTICATED;
        }
        if (error instanceof BusinessException business && SAFE_ERRORS.contains(business.getCode())) {
            return business.getCode();
        }
        // 2. 其余异常只记录分类，避免泄露原文
        if (error instanceof DuplicateKeyException) {
            return ErrorCode.UNIQUE_CONFLICT;
        }
        return error instanceof DataAccessException ? ErrorCode.SERVICE_UNAVAILABLE : ErrorCode.INTERNAL_ERROR;
    }
}
