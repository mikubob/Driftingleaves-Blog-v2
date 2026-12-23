package com.xuan.handler;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import com.xuan.config.RateLimitConfiguration;
import com.xuan.constant.ErrorCodeConstant;
import com.xuan.constant.HttpConstant;
import com.xuan.constant.MessageConstant;
import com.xuan.exception.BusinessException;
import com.xuan.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.catalina.connector.ClientAbortException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingRequestValueException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException.Reference;
import tools.jackson.core.JacksonException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 全局异常处理器 - 统一捕获控制器与业务层异常并转换为标准 JSON 错误响应
 * 严格保留语义化 HTTP 状态码与业务错误码，在 404 时联动高频 404 防护计数，并确保绝不向客户端泄露用户输入原文、SQL 语句、第三方原始响应或异常堆栈。
 */
@RestControllerAdvice
@Slf4j
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    /**
     * 限流与 404 计数防护配置组件
     */
    private final RateLimitConfiguration rateLimits;

    /**
     * MySQL 唯一索引冲突异常消息中提取唯一键名称的正则
     */
    private static final Pattern UNIQUE_KEY = Pattern.compile("for key ['`](?:[^'`]+\\.)?([^'`]+)['`]\\s*$");

    /**
     * 处理上传文件超出体积上限异常，返回 413 且不暴露服务端临时目录信息
     *
     * @return 413 上传大小超限响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> uploadTooLarge() {
        return error(413, ErrorCodeConstant.PAYLOAD_TOO_LARGE, MessageConstant.UPLOAD_TOO_LARGE);
    }

    /**
     * 处理 multipart 上传格式损坏或缺少文件字段异常，统一返回 400 参数错误
     *
     * @return 400 上传格式错误响应
     */
    @ExceptionHandler({MultipartException.class, MissingServletRequestPartException.class})
    public ResponseEntity<Result<Void>> multipart() {
        return error(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.UNREADABLE_UPLOAD);
    }

    /**
     * 处理主动抛出的业务异常，保留原始 HTTP 状态码、业务错误码与字段明细
     * 当状态码为 404 时联动累计 404 频控计数，限流类异常补充 Retry-After 响应头。
     *
     * @param exception 包含 HTTP 状态与业务错误码的业务异常
     * @param request 当前 HTTP 请求（404 计数时用于解析客户端真实 IP）
     * @return 按原业务状态组装的统一错误响应
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> business(BusinessException exception, HttpServletRequest request) {
        // 1. 业务 404 触发防扫描计数；若本次触发限流阈值则切换为 429 响应异常
        if (exception.getStatus() == HttpStatus.NOT_FOUND.value()) {
            try {
                rateLimits.recordNotFoundResponse(request);
            } catch (BusinessException limited) {
                exception = limited;
            }
        }

        // 2. 严格保留业务异常本身的 HTTP 状态码，不将错误包装为 200
        ResponseEntity.BodyBuilder response = ResponseEntity.status(exception.getStatus())
                .contentType(MediaType.APPLICATION_JSON);

        // 3. 限流或封禁场景补充 Retry-After 等待秒数头，输出统一错误体
        if (exception.getRetryAfter() != null) {
            response.header(HttpConstant.HEADER_RETRY_AFTER, exception.getRetryAfter().toString());
        }
        return response.body(new Result<>(exception.getCode(), exception.getMessage(), null, exception.getErrors()));
    }

    /**
     * 处理 {@code @Valid} 请求体对象字段校验失败异常
     * 仅提取字段名与本地化校验提示，绝不回显密码或敏感错误输入值。
     *
     * @param exception 请求体字段校验异常
     * @return 含字段错误明细的 400 响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> validation(MethodArgumentNotValidException exception) {
        // 仅提取字段名和规范化文案，不回显用户提交的原始值
        List<Result.FieldError> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new Result.FieldError(error.getField(),
                        MessageConstant.fieldError(error.getField(), error.getDefaultMessage()))).toList();
        return validationErrors(errors);
    }

    /**
     * 统一处理请求参数缺失、类型不匹配、约束违规与 JSON 请求体反序列化失败
     *
     * @param exception 参数绑定、校验或反序列化异常
     * @return 400 参数校验错误响应
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestValueException.class,
            MethodArgumentTypeMismatchException.class, ConstraintViolationException.class,
            HandlerMethodValidationException.class})
    public ResponseEntity<Result<Void>> invalid(Exception exception) {
        // 1. 识别单个查询参数类型不匹配、必填参数缺失及必填请求头缺失
        if (exception instanceof MethodArgumentTypeMismatchException mismatch) {
            return validationErrors(List.of(new Result.FieldError(mismatch.getName(),
                    MessageConstant.INVALID_PARAMETER_FORMAT.formatted(MessageConstant.fieldName(mismatch.getName())))));
        }
        if (exception instanceof MissingServletRequestParameterException missing) {
            return validationErrors(List.of(new Result.FieldError(missing.getParameterName(),
                    MessageConstant.REQUIRED_PARAMETER.formatted(MessageConstant.fieldName(missing.getParameterName())))));
        }
        if (exception instanceof MissingRequestHeaderException missing) {
            String field = MessageConstant.fieldName(missing.getHeaderName());
            return error(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.REQUIRED_HEADER.formatted(field));
        }

        // 2. 提取 Bean Validation 与 Spring 方法级参数约束校验错误列表
        if (exception instanceof ConstraintViolationException violations) {
            List<Result.FieldError> errors = violations.getConstraintViolations().stream()
                    .map(violation -> new Result.FieldError(violation.getPropertyPath().toString(),
                            MessageConstant.fieldError(violation.getPropertyPath().toString(), violation.getMessage())))
                    .toList();
            return validationErrors(errors);
        }
        if (exception instanceof HandlerMethodValidationException validation) {
            List<Result.FieldError> errors = new ArrayList<>();
            for (ParameterValidationResult parameter : validation.getParameterValidationResults()) {
                String field = parameter.getMethodParameter().getParameterName();
                for (MessageSourceResolvable detail : parameter.getResolvableErrors()) {
                    errors.add(new Result.FieldError(field, MessageConstant.fieldError(field, detail.getDefaultMessage())));
                }
            }
            return validationErrors(errors);
        }

        // 3. 解析 Jackson JSON 反序列化出错的具体字段路径，其余情况返回通用请求体格式错误
        if (exception instanceof HttpMessageNotReadableException) {
            for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof JacksonException json && !json.getPath().isEmpty()) {
                    String field = "request";
                    for (Reference reference : json.getPath()) {
                        if (reference.getPropertyName() != null) {
                            field = reference.getPropertyName();
                        }
                    }
                    return validationErrors(List.of(new Result.FieldError(field,
                            MessageConstant.INVALID_BODY_FIELD_FORMAT.formatted(MessageConstant.fieldName(field)))));
                }
            }
        }
        return error(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.INVALID_BODY);
    }

    /**
     * 处理 Sa-Token 未登录或会话失效异常，返回 401 提示重新登录
     *
     * @return 401 未认证响应
     */
    @ExceptionHandler(NotLoginException.class)
    public ResponseEntity<Result<Void>> unauthenticated() {
        return error(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
    }

    /**
     * 处理 Sa-Token 缺少权限或角色异常，返回 403 拒绝访问
     *
     * @return 403 权限不足响应
     */
    @ExceptionHandler({NotPermissionException.class, NotRoleException.class})
    public ResponseEntity<Result<Void>> forbidden() {
        return error(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.OPERATION_FORBIDDEN);
    }

    /**
     * 处理数据库唯一索引冲突异常，返回 409 并映射为友好字段提示
     * 绝不直接透出底层 SQL 语句、表名或重复值原文。
     *
     * @param exception Spring 数据层唯一键冲突异常
     * @return 409 唯一冲突响应（能匹配已知唯一索引时附带对应字段错误）
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<Void>> unique(DuplicateKeyException exception) {
        // 1. 沿异常链查找 MySQL 1062 重复键错误并提取唯一索引名
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (!(cause instanceof SQLException sql) || sql.getErrorCode() != 1062 || sql.getMessage() == null) {
                continue;
            }
            Matcher match = UNIQUE_KEY.matcher(sql.getMessage());
            if (!match.find()) {
                continue;
            }

            // 2. 将已知唯一索引名映射为可读字段冲突提示
            Result.FieldError field = duplicateField(match.group(1));
            if (field != null) {
                return ResponseEntity.status(HttpStatus.CONFLICT.value()).contentType(MediaType.APPLICATION_JSON)
                        .body(new Result<>(ErrorCodeConstant.UNIQUE_CONFLICT, field.message(), null, List.of(field)));
            }
        }

        // 3. 未识别具体唯一键时返回通用记录冲突提示
        return error(409, ErrorCodeConstant.UNIQUE_CONFLICT, MessageConstant.DUPLICATE_RECORD);
    }

    /**
     * 将数据库声明的唯一索引名映射为面向前端的字段错误提示
     *
     * @param key 数据库唯一索引名称
     * @return 对应的字段错误对象；未知索引返回 null
     */
    private Result.FieldError duplicateField(String key) {
        return switch (key) {
            case "uk_article_slug" -> new Result.FieldError("slug", MessageConstant.SLUG_CONFLICT);
            case "uk_category_name" -> new Result.FieldError("categoryName", MessageConstant.CATEGORY_NAME_CONFLICT);
            case "uk_category_slug" -> new Result.FieldError("slug", MessageConstant.CATEGORY_SLUG_CONFLICT);
            case "uk_tag_name" -> new Result.FieldError("tagName", MessageConstant.TAG_NAME_CONFLICT);
            case "uk_tag_slug" -> new Result.FieldError("slug", MessageConstant.TAG_SLUG_CONFLICT);
            case "uk_user_username" -> new Result.FieldError("username", MessageConstant.USERNAME_CONFLICT);
            case "uk_user_email" -> new Result.FieldError("email", MessageConstant.EMAIL_CONFLICT);
            case "uk_role_code" -> new Result.FieldError("roleCode", MessageConstant.ROLE_CODE_CONFLICT);
            case "uk_permission_code" -> new Result.FieldError("permissionCode", MessageConstant.PERMISSION_CODE_CONFLICT);
            case "uk_menu_code" -> new Result.FieldError("menuCode", MessageConstant.MENU_CODE_CONFLICT);
            case "uk_menu_route_name" -> new Result.FieldError("routeName", MessageConstant.ROUTE_NAME_CONFLICT);
            case "uk_menu_path" -> new Result.FieldError("path", MessageConstant.ROUTE_PATH_CONFLICT);
            case "uk_oauth_identity" -> new Result.FieldError("source", MessageConstant.OAUTH_IDENTITY_CONFLICT);
            case "uk_oauth_user_source" -> new Result.FieldError("source", MessageConstant.OAUTH_PROVIDER_CONFLICT);
            case "uk_rss_user" -> new Result.FieldError("userId", MessageConstant.USER_SUBSCRIPTION_CONFLICT);
            case "uk_rss_email" -> new Result.FieldError("email", MessageConstant.SUBSCRIPTION_EMAIL_CONFLICT);
            case "uk_file_storage" -> new Result.FieldError("file", MessageConstant.FILE_STORAGE_CONFLICT);
            case "uk_visitor_fingerprint" -> new Result.FieldError("fingerprint", MessageConstant.VISITOR_CONFLICT);
            case "uk_comment_article" -> new Result.FieldError("articleId", MessageConstant.ARTICLE_COMMENT_CONFLICT);
            default -> null;
        };
    }

    /**
     * 汇总字段错误列表并拼接为可直接展示的顶层提示文案
     * 使前端无需再自行拼接英文字段名即可直接展示完整原因。
     *
     * @param errors 字段错误列表
     * @return 400 参数校验失败响应
     */
    private ResponseEntity<Result<Void>> validationErrors(List<Result.FieldError> errors) {
        String message = errors.stream().map(Result.FieldError::message).distinct().collect(Collectors.joining("；"));
        if (message.isBlank()) {
            message = MessageConstant.INVALID_FIELDS;
        }
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                .body(new Result<>(ErrorCodeConstant.VALIDATION_ERROR, message, null, errors));
    }

    /**
     * 处理数据库访问或事务基础设施异常，返回 503 服务暂不可用
     * 日志仅记录异常类名、SQLState、数据库错误码与顶层定位栈帧，避免异常消息泄露 SQL 参数或连接凭据。
     *
     * @param exception 数据访问或事务异常
     * @return 503 服务不可用响应
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<Result<Void>> unavailable(Exception exception) {
        // 仅输出脱敏诊断信息，严禁打印原始异常消息以防泄露 SQL 参数或凭据
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        StackTraceElement[] frames = cause.getStackTrace();
        StackTraceElement location = frames.length == 0 ? null : frames[0];
        if (cause instanceof SQLException sql) {
            log.error("基础服务异常：类型={}，根因类型={}，SQLState={}，数据库错误码={}，位置={}",
                    exception.getClass().getName(), cause.getClass().getName(), sql.getSQLState(), sql.getErrorCode(), location);
        } else {
            log.error("基础服务异常：类型={}，根因类型={}，位置={}",
                    exception.getClass().getName(), cause.getClass().getName(), location);
        }
        return error(503, ErrorCodeConstant.SERVICE_UNAVAILABLE, MessageConstant.SERVICE_UNAVAILABLE);
    }

    /**
     * 处理路由或静态资源不存在异常，交由业务异常分支统一返回 404 并计入 404 防护计数
     *
     * @param request 当前 HTTP 请求
     * @return 404 接口不存在或 429 限流响应
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<Result<Void>> missing(HttpServletRequest request) {
        return business(new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.ENDPOINT_NOT_FOUND), request);
    }

    /**
     * 处理 HTTP 请求方法不被接口支持异常，返回 405
     *
     * @return 405 方法不允许响应
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> method() {
        return error(405, ErrorCodeConstant.METHOD_NOT_ALLOWED, MessageConstant.METHOD_NOT_ALLOWED);
    }

    /**
     * 处理请求体 Content-Type 媒体类型不受支持异常，返回 415
     *
     * @return 415 不支持的媒体类型响应
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> mediaType() {
        return error(415, ErrorCodeConstant.UNSUPPORTED_MEDIA_TYPE, MessageConstant.UNSUPPORTED_MEDIA_TYPE);
    }

    /**
     * 静默处理客户端主动断开连接引发的异常
     * 不再向已关闭响应流写出内容，避免图片/音频等二进制响应触发二次内容协商或序列化异常。
     *
     * @param exception 客户端连接中断异常
     */
    @ExceptionHandler({AsyncRequestNotUsableException.class, ClientAbortException.class})
    public void clientAborted(Exception exception) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        log.debug("客户端已断开连接：类型={}，根因类型={}", exception.getClass().getName(), cause.getClass().getName());
    }

    /**
     * 兜底处理未预期系统异常，返回 500 通用错误提示
     * 日志仅记录脱敏后的异常类型与首行代码位置，响应体不包含任何内部堆栈或输入细节。
     *
     * @param exception 未被专门处理器捕获的兜底异常
     * @return 500 内部错误响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> unexpected(Exception exception) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        StackTraceElement[] frames = cause.getStackTrace();
        log.error("未预期异常：类型={}，根因类型={}，位置={}", exception.getClass().getName(),
                cause.getClass().getName(), frames.length == 0 ? null : frames[0]);
        return error(500, ErrorCodeConstant.INTERNAL_ERROR, MessageConstant.INTERNAL_ERROR);
    }

    /**
     * 按指定 HTTP 状态码、业务错误码与提示文案组装统一 JSON 错误响应
     *
     * @param status HTTP 状态码
     * @param code 业务错误码
     * @param message 错误提示文案
     * @return 标准 JSON 错误响应实体
     */
    private ResponseEntity<Result<Void>> error(int status, String code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Result.error(code, message));
    }
}
