package com.wind.common.util;

import com.wind.common.exception.BaseException;
import com.wind.common.exception.DefaultExceptionCode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.io.input.ProxyInputStream;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.exceptions.InvalidOperationException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.openxml4j.opc.PackageRelationshipTypes;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.openxml4j.util.ZipFileZipEntrySource;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.poifs.filesystem.DirectoryNode;
import org.apache.poi.poifs.filesystem.DocumentEntry;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.tika.Tika;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.InputStreamSource;
import org.springframework.util.MimeType;
import org.springframework.util.StringUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 文件 MimeType 检测工具类
 * 参见：<a href="https://zh.wikipedia.org/zh-cn/%E4%BA%92%E8%81%94%E7%BD%91%E5%AA%92%E4%BD%93%E7%B1%BB%E5%9E%8B?utm_source=chatgpt.com">互联网媒体类型</a>
 *
 * @author wuxp
 * @date 2025-10-22 13:51
 **/
@Slf4j
public final class FileMimeTypeDetectUtils {

    private static final Tika TIKA = new Tika();

    private static final String ZIP_MIME_TYPE = "application/zip";

    private static final String OLE_MIME_TYPE = "application/x-tika-msoffice";

    private static final MimeTypes MIME_TYPES = MimeTypes.getDefaultMimeTypes();

    private static final Map<String, String> OFFICE_MIME_TYPES = Map.of(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.ms-word.document.macroEnabled.main+xml", "application/vnd.ms-word.document.macroEnabled.12",
            "application/vnd.ms-excel.sheet.macroEnabled.main+xml", "application/vnd.ms-excel.sheet.macroEnabled.12",
            "application/vnd.ms-powerpoint.presentation.macroEnabled.main+xml", "application/vnd.ms-powerpoint.presentation.macroEnabled.12"
    );

    private FileMimeTypeDetectUtils() {
        throw new AssertionError();
    }

    @NotNull
    public static MimeType detectAs(@NotBlank String filepath) {
        return MimeType.valueOf(detect(filepath));
    }

    @NotNull
    public static MimeType detectAs(@NotNull Path path) {
        return MimeType.valueOf(detect(path));
    }

    @NotNull
    public static MimeType detectAs(@NotNull File file) {
        return MimeType.valueOf(detect(file));
    }

    @NotNull
    public static MimeType detectAs(@NotNull InputStreamSource source) {
        return MimeType.valueOf(detect(source));
    }

    @NotNull
    public static MimeType detectAs(@NotNull InputStream in, @Nullable String filename) {
        return MimeType.valueOf(detect(in, filename));
    }

    @NotNull
    public static MimeType detectAs(@NotNull InputStreamSource source, @Nullable String filename) {
        return MimeType.valueOf(detect(source, filename));
    }

    @NotBlank
    public static String detect(@NotBlank String filepath) {
        return detect(new File(filepath));
    }

    @NotBlank
    public static String detect(@NotNull Path filepath) {
        return detect(filepath.toFile());
    }

    @NotBlank
    public static String detect(@NotNull File file) {
        // 文件重载拥有检测流；直接传入的流仍由调用方管理。
        try (InputStream input = Files.newInputStream(file.toPath())) {
            return detect(input, file.getName());
        } catch (IOException exception) {
            throw new BaseException(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, "detect mimeType exception", exception);
        }
    }

    @NotBlank
    public static String detect(@NotNull InputStreamSource source) {
        return detect(source, null);
    }

    @NotBlank
    public static String detect(@NotNull InputStream in, @Nullable String filename) {
        return detect(() -> in, filename);
    }

    /**
     * 检测文件类型
     *
     * @param source   输入流
     * @param filename 文件名
     * @return MIME 文件类型
     */
    @NotBlank
    public static String detect(@NotNull InputStreamSource source, @Nullable String filename) {
        try {
            if (StringUtils.hasText(filename)) {
                return TIKA.detect(source.getInputStream(), filename);
            } else {
                return TIKA.detect(source.getInputStream());
            }
        } catch (IOException exception) {
            log.error("detect mimeType exception, filename = {}, message = {}", filename, exception.getMessage(), exception);
            throw new BaseException(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, "detect mimeType exception", exception);
        }
    }

    /**
     * 仅根据内容及 ZIP/OLE 容器结构识别类型，不使用文件名或扩展名提示。
     * 本方法关闭自己打开的资源，不修改文件；分类不保证文档完整可用，也不净化宏、脚本或嵌入内容。
     *
     * @param path 待检测的本地文件
     * @return 内容 MIME；无法细分的容器保留 ZIP/OLE 类型
     * @throws IOException 文件读取、容器读取或压缩包资源保护失败
     */
    @NotBlank
    public static String detectContent(@NotNull Path path) throws IOException {
        FileMagic magic;
        String mimeType;
        try (BufferedInputStream input = new BufferedInputStream(Files.newInputStream(path))) {
            magic = FileMagic.valueOf(input);
            mimeType = MIME_TYPES.detect(input, new Metadata()).toString();
        }
        if (magic == FileMagic.OLE2) {
            return detectOle(path);
        }
        if (magic == FileMagic.OOXML || ZIP_MIME_TYPE.equals(mimeType)) {
            return detectZip(path);
        }
        return mimeType;
    }

    private static String detectZip(Path path) throws IOException {
        // 直接使用受保护的 ZIP 文件源，避免坏中央目录触发 OPC 的整包流式回退。
        try (ZipSecureFile zip = new ZipSecureFile(path.toFile());
             IOExceptionTrackingZipEntrySource source = new IOExceptionTrackingZipEntrySource(zip)) {
            var entries = zip.getEntries();
            long count = 0;
            while (entries.hasMoreElements()) {
                entries.nextElement();
                if (++count > ZipSecureFile.getMaxFileCount()) {
                    throw new IOException("文件的压缩包条目过多");
                }
            }
            if (source.getEntry("[Content_Types].xml") == null) {
                return ZIP_MIME_TYPE;
            }
            try (OPCPackage container = OPCPackage.open(source)) {
                List<PackageRelationship> documents = new ArrayList<>();
                container.getRelationshipsByType(PackageRelationshipTypes.CORE_DOCUMENT).forEach(documents::add);
                container.getRelationshipsByType(PackageRelationshipTypes.STRICT_CORE_DOCUMENT).forEach(documents::add);
                if (documents.isEmpty()) {
                    return ZIP_MIME_TYPE;
                }
                if (documents.size() != 1 || documents.getFirst().getTargetMode() != TargetMode.INTERNAL) {
                    return ZIP_MIME_TYPE;
                }
                PackagePart document = container.getPart(documents.getFirst());
                if (document == null || document.getSize() == 0) {
                    return ZIP_MIME_TYPE;
                }
                return OFFICE_MIME_TYPES.getOrDefault(document.getContentType(), ZIP_MIME_TYPE);
            } catch (InvalidFormatException | InvalidOperationException exception) {
                for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                    if (cause instanceof IOException ioException) {
                        throw ioException;
                    }
                }
                return ZIP_MIME_TYPE;
            } finally {
                source.throwIfReadFailed();
            }
        }
    }

    private static String detectOle(Path path) throws IOException {
        try (POIFSFileSystem container = new POIFSFileSystem(path.toFile(), true)) {
            DirectoryNode root = container.getRoot();
            if (root.hasEntry("EncryptedPackage")) {
                return OLE_MIME_TYPE;
            }
            boolean word = hasDocument(root, "WordDocument");
            boolean excel = hasDocument(root, "Workbook") || hasDocument(root, "Book");
            boolean powerpoint = hasDocument(root, "PowerPoint Document");
            int matches = 0;
            if (word) {
                matches++;
            }
            if (excel) {
                matches++;
            }
            if (powerpoint) {
                matches++;
            }
            if (matches != 1) {
                return OLE_MIME_TYPE;
            }
            if (word) {
                return "application/msword";
            }
            if (excel) {
                return "application/vnd.ms-excel";
            }
            return "application/vnd.ms-powerpoint";
        }
    }

    private static boolean hasDocument(DirectoryNode directory, String name) throws IOException {
        if (!directory.hasEntry(name)) {
            return false;
        }
        return directory.getEntry(name) instanceof DocumentEntry document && document.getSize() > 0;
    }

    /**
     * POI 可能丢弃或吞掉 XML 解析中的 I/O 异常，保留读取失败，避免将解压保护失败降为普通 ZIP。
     */
    private static final class IOExceptionTrackingZipEntrySource extends ZipFileZipEntrySource {

        @Nullable
        private IOException failure;

        private IOExceptionTrackingZipEntrySource(ZipSecureFile zip) {
            super(zip);
        }

        @Override
        public InputStream getInputStream(ZipArchiveEntry entry) throws IOException {
            try {
                return new ProxyInputStream(super.getInputStream(entry)) {
                    @Override
                    protected void handleIOException(IOException exception) throws IOException {
                        throw recordFailure(exception);
                    }
                };
            } catch (IOException exception) {
                throw recordFailure(exception);
            }
        }

        private IOException recordFailure(IOException exception) {
            if (failure == null) {
                failure = exception;
            }
            return exception;
        }

        private void throwIfReadFailed() throws IOException {
            if (failure != null) {
                throw failure;
            }
        }
    }
}
