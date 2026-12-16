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
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    private static final String QUICKTIME_MIME_TYPE = "video/quicktime";

    private static final String MP4_MIME_TYPE = "video/mp4";

    private static final String WORD_MIME_TYPE = "application/msword";

    private static final String EXCEL_MIME_TYPE = "application/vnd.ms-excel";

    private static final String POWERPOINT_MIME_TYPE = "application/vnd.ms-powerpoint";

    private static final String CONTENT_TYPES_ENTRY = "[Content_Types].xml";

    private static final String ENCRYPTED_PACKAGE_ENTRY = "EncryptedPackage";

    private static final String WORD_DOCUMENT_ENTRY = "WordDocument";

    private static final String EXCEL_WORKBOOK_ENTRY = "Workbook";

    private static final String EXCEL_LEGACY_WORKBOOK_ENTRY = "Book";

    private static final String POWERPOINT_DOCUMENT_ENTRY = "PowerPoint Document";

    private static final String DETECT_MIME_TYPE_ERROR_MESSAGE = "detect mimeType exception";

    private static final String FTYP_BOX_TYPE = "ftyp";

    private static final int FTYP_SCAN_LENGTH = 256;

    // 当前识别要求 ftyp 盒包含主品牌和至少一个兼容品牌。
    private static final int FTYP_MIN_SIZE = 20;

    private static final int FTYP_TYPE_OFFSET = 4;

    private static final int FTYP_MAJOR_BRAND_OFFSET = 8;

    private static final int FTYP_COMPATIBLE_BRANDS_OFFSET = 16;

    private static final int FTYP_BRAND_LENGTH = 4;

    private static final MimeTypes MIME_TYPES = MimeTypes.getDefaultMimeTypes();

    private static final Set<String> MP4_BRANDS = Set.of("isom", "iso2", "iso3", "iso4", "iso5", "iso6",
            "iso7", "iso8", "iso9", "avc1", "mp41", "mp42");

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
            throw new BaseException(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, DETECT_MIME_TYPE_ERROR_MESSAGE, exception);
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
            throw new BaseException(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, DETECT_MIME_TYPE_ERROR_MESSAGE, exception);
        }
    }

    /**
     * 根据文件名映射 MIME，支持同一格式的不同后缀，不读取文件内容。
     * 此结果仅用于名称兼容性判断，不能替代内容检测或上传白名单。
     *
     * @param filename 带有扩展名的文件名
     * @return 文件名对应的 MIME，无法识别时返回 application/octet-stream
     */
    @NotBlank
    public static String detectByFilename(@NotBlank String filename) {
        return TIKA.detect(filename);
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
            if (QUICKTIME_MIME_TYPE.equals(mimeType) && hasMp4Brands(input)) {
                return MP4_MIME_TYPE;
            }
        }
        if (magic == FileMagic.OLE2) {
            return detectOle(path);
        }
        if (magic == FileMagic.OOXML || ZIP_MIME_TYPE.equals(mimeType)) {
            return detectZip(path);
        }
        return mimeType;
    }

    // Tika 将部分 ISO BMFF 文件归为 QuickTime。仅检查首个 ftyp 盒的品牌，不借用上传后缀，也不解析媒体轨道。
    private static boolean hasMp4Brands(InputStream input) throws IOException {
        byte[] header = input.readNBytes(FTYP_SCAN_LENGTH);
        if (header.length < FTYP_MIN_SIZE || !FTYP_BOX_TYPE.equals(new String(header, FTYP_TYPE_OFFSET, FTYP_BRAND_LENGTH, StandardCharsets.US_ASCII))) {
            return false;
        }
        int size = ByteBuffer.wrap(header).getInt();
        if (size < FTYP_MIN_SIZE || size > header.length || size % FTYP_BRAND_LENGTH != 0) {
            return false;
        }
        String majorBrand = new String(header, FTYP_MAJOR_BRAND_OFFSET, FTYP_BRAND_LENGTH, StandardCharsets.US_ASCII);
        if (!MP4_BRANDS.contains(majorBrand)) {
            return false;
        }
        for (int offset = FTYP_COMPATIBLE_BRANDS_OFFSET; offset < size; offset += FTYP_BRAND_LENGTH) {
            String compatibleBrand = new String(header, offset, FTYP_BRAND_LENGTH, StandardCharsets.US_ASCII);
            if (MP4_BRANDS.contains(compatibleBrand)) {
                return true;
            }
        }
        return false;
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
            if (source.getEntry(CONTENT_TYPES_ENTRY) == null) {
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
            if (root.hasEntry(ENCRYPTED_PACKAGE_ENTRY)) {
                return OLE_MIME_TYPE;
            }
            boolean word = hasDocument(root, WORD_DOCUMENT_ENTRY);
            boolean excel = hasDocument(root, EXCEL_WORKBOOK_ENTRY) || hasDocument(root, EXCEL_LEGACY_WORKBOOK_ENTRY);
            boolean powerpoint = hasDocument(root, POWERPOINT_DOCUMENT_ENTRY);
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
                return WORD_MIME_TYPE;
            }
            if (excel) {
                return EXCEL_MIME_TYPE;
            }
            return POWERPOINT_MIME_TYPE;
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
