package com.xuan.service;

import cn.hutool.core.collection.ListUtil;
import com.xuan.entity.BlogFile;
import com.xuan.mapper.FileMapper;
import com.xuan.store.FileStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 在业务写事务内同步站内文件引用。 */
@Component
@RequiredArgsConstructor
public class FileReferences {

    private static final Pattern DISPLAY_IMAGE = Pattern.compile(
            "/blog/display-images/([1-9][0-9]{0,18})(?![\\p{L}\\p{N}_/%-])");

    private static final int BATCH_SIZE = 500;

    private final FileMapper fileMapper;
    private final FileStore fileStore;

    /** 提取完整的展示图片id，正文中重复出现时只保存一次。 */
    public static Set<Long> imageIds(String... fields) {
        Set<Long> ids = new TreeSet<>();
        for (String field : fields) {
            if (field == null) {
                continue;
            }
            Matcher matcher = DISPLAY_IMAGE.matcher(field);
            while (matcher.find()) {
                String digits = matcher.group(1);
                if (digits.length() < 19 || digits.compareTo("9223372036854775807") <= 0) {
                    ids.add(Long.parseLong(digits));
                }
            }
        }
        return ids;
    }

    /** 与文件删除共用文件行锁，只登记能作为展示图片读取的文件。 */
    public void images(String type, Object key, String... fields) {
        replace(type, key, lockImages(fields));
    }

    /** 先锁展示图片，再锁与其他业务共用的文章等记录。 */
    public Set<Long> lockImages(String... fields) {
        Set<Long> ids = imageIds(fields);
        return displayFiles(ids, lockFiles(ids));
    }

    /** 按id升序锁定附件和展示图片，避免不同业务反向加锁。 */
    public Map<Long, BlogFile> lockFiles(Set<Long> ids) {
        Map<Long, BlogFile> files = new HashMap<>();
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(new TreeSet<>(ids)), BATCH_SIZE)) {
            for (BlogFile file : fileMapper.lockFiles(batch)) {
                files.put(file.getFileId(), file);
            }
        }
        return files;
    }

    /** 从已锁文件中选出展示图片，包含等待重试存储清理的图片。 */
    public Set<Long> displayFiles(Set<Long> ids, Map<Long, BlogFile> locked) {
        Set<Long> images = new TreeSet<>();
        List<Long> missing = new ArrayList<>();
        for (long id : new TreeSet<>(ids)) {
            BlogFile file = locked.get(id);
            if (file == null) {
                missing.add(id);
            } else if (fileStore.isPublicImage(file)) {
                images.add(id);
            }
        }
        for (List<Long> batch : ListUtil.partition(missing, BATCH_SIZE)) {
            for (BlogFile file : fileMapper.lockPendingFiles(batch)) {
                if (fileStore.isPublicImage(file)) {
                    images.add(file.getFileId());
                }
            }
        }
        return images;
    }

    /** 调用方已锁定业务记录和新引用的文件。 */
    public void replace(String type, Object key, Set<Long> ids) {
        clear(type, key);
        for (List<Long> batch : ListUtil.partition(new ArrayList<>(ids), BATCH_SIZE)) {
            fileMapper.addReferences(type, key.toString(), batch);
        }
    }

    /** 清理一条业务记录的引用。 */
    public void clear(String type, Object key) {
        fileMapper.clearReferences(type, key.toString());
    }
}
