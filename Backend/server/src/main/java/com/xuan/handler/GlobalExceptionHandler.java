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
 * 统一处理接口异常，不返回用户输入、SQL、第三方响应或堆栈。
 */
@RestControllerAdvice
@Slf4j
@RequiredArgsConstructor
public class GlobalExceptionHandler {

    private final RateLimitConfiguration rateLimits;

    private static final Pattern UNIQUE_KEY = Pattern.compile("for key ['`](?:[^'`]+\\.)?([^'`]+)['`]\\s*$");

    /**
     * 处理上传文件过大，返回 413，不返回临时目录。
     *
     * @return 413 上传大小超限响应
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> uploadTooLarge() {
        return error(413, ErrorCodeConstant.PAYLOAD_TOO_LARGE, MessageConstant.UPLOAD_TOO_LARGE);
    }

    /**
     * 处理上传格式错误，缺少文件等问题按请求错误返回。
     *
     * @return 400 上传格式错误响应
     */
    @ExceptionHandler({MultipartException.class, MissingServletRequestPartException.class})
    public ResponseEntity<Result<Void>> multipart() {
        return error(400, ErrorCodeConstant.VALIDATION_ERROR, MessageConstant.UNREADABLE_UPLOAD);
    }

    /**
     * 保留业务错误状态、错误码和字段说明，限流时补充 Retry-After。
     *
     * @param exception 含 HTTP 状态和业务错误码的异常
     * @param request 发生 404 时用于确认客户端地址
     * @return 原业务状态及可公开的错误详情
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> business(BusinessException exception, HttpServletRequest request) {
        if (exception.getStatus() == HttpStatus.NOT_FOUND.value()) {
            try {
                rateLimits.recordNotFoundResponse(request);
            } catch (BusinessException limited) {
                exception = limited;
            }
        }

        // 1. 保留业务错误的 HTTP 状态，不能把失败包成 200。
        ResponseEntity.BodyBuilder response = ResponseEntity.status(exception.getStatus())
                .contentType(MediaType.APPLICATION_JSON);

        // 2. 限流错误补上要等多少秒，其他错误按统一格式返回。
        if (exception.getRetryAfter() != null) {
            response.header(HttpConstant.HEADER_RETRY_AFTER, exception.getRetryAfter().toString());
        }
        return response.body(new Result<>(exception.getCode(), exception.getMessage(), null, exception.getErrors()));
    }

    /**
     * 返回字段校验说明，不回显密码等被拒绝的输入。
     *
     * @param exception 请求体字段校验异常
     * @return 含字段错误列表的 400 响应
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> validation(MethodArgumentNotValidException exception) {
        // 只提取字段名和校验说明，不把密码等被拒绝的输入放进错误列表。
        List<Result.FieldError> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new Result.FieldError(error.getField(),
                        MessageConstant.fieldError(error.getField(), error.getDefaultMessage()))).toList();
        return validationErrors(errors);
    }

    /**
     * 处理参数格式、类型或必填项错误。
     *
     * @param exception 请求参数绑定、校验或反序列化异常
     * @return 参数错误响应
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestValueException.class,
            MethodArgumentTypeMismatchException.class, ConstraintViolationException.class,
            HandlerMethodValidationException.class})
    public ResponseEntity<Result<Void>> invalid(Exception exception) {
        // 1. 识别参数类型错误和缺失字段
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
        // 2. 提取约束校验失败的字段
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
        // 3. 区分请求体解析错误和其他输入错误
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
     * 登录失效时返回 401，提示客户端重新登录。
     *
     * @return 401 重新登录提示
     */
    @ExceptionHandler(NotLoginException.class)
    public ResponseEntity<Result<Void>> unauthenticated() {
        return error(401, ErrorCodeConstant.UNAUTHENTICATED, MessageConstant.LOGIN_REQUIRED);
    }

    /**
     * 当前用户没有操作权限时返回 403。
     *
     * @return 403 权限不足提示
     */
    @ExceptionHandler({NotPermissionException.class, NotRoleException.class})
    public ResponseEntity<Result<Void>> forbidden() {
        return error(403, ErrorCodeConstant.FORBIDDEN, MessageConstant.OPERATION_FORBIDDEN);
    }

    /**
     * 唯一字段冲突时返回 409，不暴露数据库约束信息。
     *
     * @param exception 数据库唯一约束冲突
     * @return 409 冲突提示，能定位字段时附带字段错误
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Result<Void>> unique(DuplicateKeyException exception) {
        // 沿异常链查找数据库错误，避免漏掉中间层。
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (!(cause instanceof SQLException sql) || sql.getErrorCode() != 1062 || sql.getMessage() == null) {
                continue;
            }
            // 1. 从数据库错误中提取唯一键名称
            Matcher match = UNIQUE_KEY.matcher(sql.getMessage());
            if (!match.find()) {
                continue;
            }
            // 2. 将已知唯一键映射为字段提示
            Result.FieldError field = duplicateField(match.group(1));
            if (field != null) {
                return ResponseEntity.status(HttpStatus.CONFLICT.value()).contentType(MediaType.APPLICATION_JSON)
                        .body(new Result<>(ErrorCodeConstant.UNIQUE_CONFLICT, field.message(), null, List.of(field)));
            }
        }
        // 3. 无法定位字段时只提示唯一性冲突
        return error(409, ErrorCodeConstant.UNIQUE_CONFLICT, MessageConstant.DUPLICATE_RECORD);
    }

    /**
     * 将数据库已声明的唯一键转换成具体字段提示，不返回 SQL 和冲突值。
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
     * 将字段说明直接组成可展示的提示，各前端不需要再拼接英文字段名。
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
     * 数据库或事务不可用时返回 503，不伪装成成功结果。
     *
     * @param exception 数据库访问或事务异常
     * @return 503 服务暂不可用提示
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<Result<Void>> unavailable(Exception exception) {
        // 只记录诊断码和类型，异常消息可能包含 SQL、参数或连接凭据。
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
     * 请求路由不存在时返回统一的 404 响应。
     *
     * @return 404 接口不存在提示
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<Result<Void>> missing(HttpServletRequest request) {
        return business(new BusinessException(404, ErrorCodeConstant.NOT_FOUND, MessageConstant.ENDPOINT_NOT_FOUND), request);
    }

    /**
     * 请求方法不受支持时返回 405。
     *
     * @return 405 请求方法错误提示
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> method() {
        return error(405, ErrorCodeConstant.METHOD_NOT_ALLOWED, MessageConstant.METHOD_NOT_ALLOWED);
    }

    /**
     * 请求类型不受支持时返回 415。
     *
     * @return 415 媒体类型错误提示
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> mediaType() {
        return error(415, ErrorCodeConstant.UNSUPPORTED_MEDIA_TYPE, MessageConstant.UNSUPPORTED_MEDIA_TYPE);
    }

    /**
     * 客户端中途断开连接时不再尝试写回响应，避免已设图片类型等场景触发二次序列化异常。
     *
     * @param exception 客户端断开连接引发的异常
     */
    @ExceptionHandler({AsyncRequestNotUsableException.class, ClientAbortException.class})
    public void clientAborted(Exception exception) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(exception);
        log.debug("客户端已断开连接：类型={}，根因类型={}", exception.getClass().getName(), cause.getClass().getName());
    }

    /**
     * 记录未预期异常的类型和位置，响应不包含堆栈或秘密输入。
     *
     * @param exception 未被其他处理器匹配的异常
     * @return 500 通用错误响应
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
     * 按指定 HTTP 状态组装统一的 JSON 错误响应。
     */
    private ResponseEntity<Result<Void>> error(int status, String code, String message) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Result.error(code, message));
    }
}
