package com.wind.web.util;

import com.wind.common.exception.AssertUtils;
import com.wind.common.exception.BaseException;
import com.wind.common.exception.DefaultExceptionCode;
import com.wind.common.util.FileMimeTypeDetectUtils;
import com.wind.web.download.WindFileMediaType;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.function.IOBiFunction;
import org.apache.commons.io.function.IOTriFunction;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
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
     * @throws IOException 文件复制或回调发生 I/O 错误
     * @throws BaseException 文件校验不通过或内容检测失败
     */
    public static <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                       @NonNull IOTriFunction<Path, String, String, T> handler) throws IOException {
        return Mode.REQUIRE_EXTENSION.withCheckedFile(file, allowedMimeTypes, handler);
    }

    /**
     * 要求文件带有后缀，在格式校验通过后同步检查内容。只有检查明确通过才执行回调。
     *
     * @param file             上传文件
     * @param allowedMimeTypes 允许的完整 MIME 集合
     * @param contentCheck     接收只读流和检测到的 MIME，返回 true 表示通过，false 表示拒绝，null 表示无结论
     * @param handler          依次接收临时路径、检测 MIME 和小写后缀，必须同步完成
     * @param <T>              回调返回类型
     * @return 回调结果
     * @throws IOException 文件复制、检查或回调发生 I/O 错误，或检查未返回结论
     * @throws BaseException 文件校验不通过或内容类型检测失败
     */
    public static <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                       @NonNull IOBiFunction<InputStream, String, @Nullable Boolean> contentCheck,
                                       @NonNull IOTriFunction<Path, String, String, T> handler) throws IOException {
        return Mode.REQUIRE_EXTENSION.withCheckedFile(file, allowedMimeTypes, contentCheck, handler);
    }

    /**
     * @deprecated 需要尝试补全后缀时使用 {@link Mode#INFER_MISSING_EXTENSION}，否则使用三参方法。
     */
    @Deprecated
    public static <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                       boolean inferMissingExtension, @NonNull IOTriFunction<Path, String, @Nullable String, T> handler) throws IOException {
        Mode mode = inferMissingExtension ? Mode.INFER_MISSING_EXTENSION : Mode.REQUIRE_EXTENSION;
        return mode.withCheckedFile(file, allowedMimeTypes, handler);
    }

    /**
     * 上传文件的后缀处理模式。已有后缀必须与文件内容匹配。
     */
    public enum Mode {

        /** 保留原始后缀及其大小写，无后缀时保留 null。 */
        KEEP_ORIGINAL,

        /** 文件名必须带有后缀。 */
        REQUIRE_EXTENSION,

        /** 文件名没有后缀时尝试从已通过白名单的 MIME 推断，无法推断时保留 null。 */
        INFER_MISSING_EXTENSION;

        /**
         * 校验上传文件，同步执行回调并清理临时文件。
         *
         * @param file             上传文件
         * @param allowedMimeTypes 允许的完整 MIME 集合
         * @param handler          依次接收临时路径、检测 MIME 和当前模式处理后的后缀，无后缀时为 null
         * @param <T>              回调返回类型
         * @return 回调结果
         * @throws IOException 文件复制或回调发生 I/O 错误
         * @throws BaseException 文件校验不通过或内容检测失败
         */
        public <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                     @NonNull IOTriFunction<Path, String, @Nullable String, T> handler) throws IOException {
            String originalFilename = file.getOriginalFilename();
            AssertUtils.hasText(originalFilename, "上传文件名不能为空");
            AssertUtils.isTrue(!file.isEmpty(), "上传文件不能为空");
            String extension = StringUtils.getFilenameExtension(originalFilename);
            if (this == REQUIRE_EXTENSION || extension != null) {
                AssertUtils.hasText(extension, "文件缺少格式后缀");
                // 文件名映射会忽略 URL 片段，不能把片段或查询参数带入对象名。
                AssertUtils.isTrue(extension.chars().allMatch(Character::isLetterOrDigit), "不支持的文件后缀");
            }

            Path temporaryFile = Files.createTempFile("upload-", ".tmp");
            try {
                file.transferTo(temporaryFile.toFile());
                String mimeType = detectContentType(temporaryFile);
                AssertUtils.isTrue(allowedMimeTypes.contains(mimeType), "不支持的文件类型");
                return handler.apply(temporaryFile, mimeType, resolveExtension(extension, mimeType));
            } finally {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (IOException exception) {
                    log.warn("清理上传临时文件失败，path = {}", temporaryFile, exception);
                }
            }
        }

        @Nullable
        /**
         * 根据当前后缀模式校验格式，再用同一份临时文件检查内容。检查流在执行回调前关闭。
         *
         * @param file             上传文件
         * @param allowedMimeTypes 允许的完整 MIME 集合
         * @param contentCheck     接收只读流和检测到的 MIME，仅返回 true 才调用 handler
         * @param handler          同步处理临时路径、检测 MIME 和当前模式处理后的后缀，无后缀时为 null
         * @param <T>              回调返回类型
         * @return 回调结果
         * @throws IOException 检查返回 null，或文件复制、检查、回调发生 I/O 错误
         * @throws BaseException 检查返回 false、文件格式不符合要求或内容类型检测失败
         */
        public <T> T withCheckedFile(@NonNull MultipartFile file, @NonNull Set<String> allowedMimeTypes,
                                     @NonNull IOBiFunction<InputStream, String, @Nullable Boolean> contentCheck,
                                     @NonNull IOTriFunction<Path, String, @Nullable String, T> handler) throws IOException {
            return withCheckedFile(file, allowedMimeTypes, (path, mimeType, extension) -> {
                try (InputStream input = Files.newInputStream(path)) {
                    Boolean accepted = contentCheck.apply(input, mimeType);
                    if (accepted == null) {
                        throw new IOException("文件内容检查未返回结论");
                    }
                    AssertUtils.isTrue(accepted, "文件内容检查未通过");
                }
                return handler.apply(path, mimeType, extension);
            });
        }

        private String resolveExtension(@Nullable String extension, String mimeType) {
            if (extension != null) {
                String normalized = extension.toLowerCase(Locale.ROOT);
                String expectedMimeType = FileMimeTypeDetectUtils.detectByFilename("upload." + normalized);
                AssertUtils.isTrue(expectedMimeType.equals(mimeType), "文件内容与后缀不匹配");
                return this == KEEP_ORIGINAL ? extension : normalized;
            }
            if (this == INFER_MISSING_EXTENSION) {
                WindFileMediaType type = WindFileMediaType.formContentType(mimeType);
                return type == null ? null : type.getExtension();
            }
            return null;
        }
    }

    private static String detectContentType(Path file) {
        try {
            return FileMimeTypeDetectUtils.detectContent(file);
        } catch (IOException exception) {
            throw new BaseException(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, "detect mimeType exception", exception);
        }
    }
}
