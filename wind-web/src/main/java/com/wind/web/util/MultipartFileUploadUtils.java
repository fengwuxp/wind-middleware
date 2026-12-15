package com.wind.web.util;

import com.wind.common.exception.AssertUtils;
import com.wind.common.util.FileMimeTypeDetectUtils;
import com.wind.web.download.WindFileMediaType;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.function.IOTriFunction;
import org.jspecify.annotations.NonNull;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * 校验上传文件并在同步回调期间管理临时文件，不持有业务分类或存储策略。
 *
 * @author wuxp
 * @since 2026-12-15
 */
@Slf4j
public final class MultipartFileUploadUtils {

    private MultipartFileUploadUtils() {
        throw new AssertionError();
    }

    /**
     * 文件内容类型、后缀和白名单全部匹配后执行回调，结束时清理临时文件。
     * 格式识别不保证文档完整可用，也不检查脚本、宏或恶意内容。
     *
     * @param file             上传文件，必须非空并带有受支持的后缀
     * @param allowedMimeTypes 此次上传允许的完整 MIME 集合，不自动附加默认类型
     * @param handler          依次接收临时路径、检测 MIME 和小写后缀；必须同步完成，不能异步持有路径
     * @param <T>              回调返回类型
     * @return 回调结果
     * @throws IOException 文件复制、检测或回调发生 I/O 错误；清理失败只记录日志
     */
    public static <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                       @NonNull IOTriFunction<Path, String, String, T> handler) throws IOException {
        String originalFilename = file.getOriginalFilename();
        AssertUtils.hasText(originalFilename, "上传文件名不能为空");
        AssertUtils.isTrue(!file.isEmpty(), "上传文件不能为空");
        String extension = StringUtils.getFilenameExtension(originalFilename);
        AssertUtils.hasText(extension, "文件缺少格式后缀");
        extension = extension.toLowerCase(Locale.ROOT);
        WindFileMediaType expectedType = WindFileMediaType.fromExtension(extension);
        AssertUtils.notNull(expectedType, "不支持的文件后缀");

        Path temporaryFile = Files.createTempFile("upload-", "." + extension);
        try {
            file.transferTo(temporaryFile.toFile());
            String mimeType = FileMimeTypeDetectUtils.detectContent(temporaryFile);
            AssertUtils.isTrue(allowedMimeTypes.contains(mimeType), "不支持的文件类型");
            AssertUtils.isTrue(expectedType.getMediaType().equals(mimeType), "文件内容与后缀不匹配");
            return handler.apply(temporaryFile, mimeType, extension);
        } finally {
            try {
                Files.deleteIfExists(temporaryFile);
            } catch (IOException exception) {
                log.warn("清理上传临时文件失败，path = {}", temporaryFile, exception);
            }
        }
    }
}
