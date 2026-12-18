package com.xuan.utils;

import com.xuan.constant.HttpConstants;
import com.xuan.model.ResourceVersion;
import com.xuan.result.Result;
import org.springframework.http.ResponseEntity;

import java.net.URI;

/**
 * 组装资源响应，版本只写入响应头。
 */
public final class ResponseUtils {

    private ResponseUtils() {
    }

    /**
     * 返回带 X-Revision 的 200 响应。
     *
     * @param body 响应数据
     * @param revision 资源版本号
     * @return 200 响应实体
     */
    public static <T> ResponseEntity<Result<T>> okWithRevision(T body, String revision) {
        return ResponseEntity.ok()
                .header(HttpConstants.HEADER_X_REVISION, revision)
                .body(Result.ok(body));
    }

    /**
     * 将资源和版本分别写入响应体和响应头。
     *
     * @param resource 资源及其版本
     * @return 200 响应实体
     */
    public static <T> ResponseEntity<Result<T>> okWithRevision(ResourceVersion<T> resource) {
        return okWithRevision(resource.getValue(), resource.getRevision());
    }

    /**
     * 返回带 Location 的 201 响应。
     *
     * @param location 新建资源地址
     * @param body 响应数据
     * @return 201 响应实体
     */
    public static <T> ResponseEntity<Result<T>> created(String location, T body) {
        return ResponseEntity.created(URI.create(location)).body(Result.ok(body));
    }

    /**
     * 返回带 Location 和 X-Revision 的 201 响应。
     *
     * @param location 新建资源地址
     * @param body 响应数据
     * @param revision 资源版本号
     * @return 201 响应实体
     */
    public static <T> ResponseEntity<Result<T>> createdWithRevision(String location, T body, String revision) {
        return ResponseEntity.created(URI.create(location))
                .header(HttpConstants.HEADER_X_REVISION, revision)
                .body(Result.ok(body));
    }

    /**
     * 返回新建资源及其地址和版本。
     *
     * @param location 新建资源地址
     * @param resource 资源及其版本
     * @return 201 响应实体
     */
    public static <T> ResponseEntity<Result<T>> createdWithRevision(String location, ResourceVersion<T> resource) {
        return createdWithRevision(location, resource.getValue(), resource.getRevision());
    }
}
