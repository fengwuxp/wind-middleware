package com.wind.web.util;

import com.wind.common.exception.BaseException;
import com.wind.common.exception.DefaultExceptionCode;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static com.wind.web.util.MultipartFileUploadUtils.Mode.INFER_MISSING_EXTENSION;
import static com.wind.web.util.MultipartFileUploadUtils.Mode.KEEP_ORIGINAL;

/**
 * 上传回调只能观察到已校验且可完整读取的文件，临时文件由工具清理。
 *
 * @author wuxp
 * @since 2026-12-15
 */
class MultipartFileUploadUtilsTests {

    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.UTF_8);

    @Test
    void testContentCheckFinishesBeforeHandlerReadsSameFile() throws IOException {
        AtomicReference<InputStream> checked = new AtomicReference<>();
        AtomicReference<Path> stored = new AtomicReference<>();
        String result = MultipartFileUploadUtils.withCheckedFile(file("report.PDF", PDF), Set.of("application/pdf"),
                (input, type) -> {
                    Assertions.assertNull(checked.getAndSet(input));
                    Assertions.assertEquals("application/pdf", type);
                    Assertions.assertArrayEquals(PDF, input.readAllBytes());
                    return true;
                }, (path, type, extension) -> {
                    Assertions.assertNull(stored.getAndSet(path));
                    Assertions.assertNotNull(checked.get());
                    Assertions.assertThrows(IOException.class, () -> checked.get().read());
                    Assertions.assertArrayEquals(PDF, Files.readAllBytes(path));
                    Assertions.assertEquals("application/pdf", type);
                    return extension;
                });

        Assertions.assertEquals("pdf", result);
        Assertions.assertFalse(Files.exists(stored.get()));
    }

    @Test
    void testInvalidFormatSkipsContentCheckAndHandler() {
        Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("report.png", PDF), Set.of("application/pdf", "image/png"),
                (input, type) -> Assertions.fail("后缀不匹配不得送检"),
                (path, type, extension) -> Assertions.fail("后缀不匹配不得上传")));
        Assertions.assertThrows(BaseException.class, () -> KEEP_ORIGINAL.withCheckedFile(
                file("report", PDF), Set.of("image/png"),
                (input, type) -> Assertions.fail("白名单外不得送检"),
                (path, type, extension) -> Assertions.fail("白名单外不得上传")));
    }

    @Test
    void testRejectedContentStopsUploadAndDeletesTemporaryFile() {
        AtomicReference<Path> temporary = new AtomicReference<>();
        MockMultipartFile source = new MockMultipartFile("file", "report.pdf", "application/pdf", PDF) {
            @Override
            public void transferTo(File destination) throws IOException {
                temporary.set(destination.toPath());
                super.transferTo(destination);
            }
        };

        BaseException failure = Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                source, Set.of("application/pdf"), (input, type) -> false,
                (path, type, extension) -> Assertions.fail("内容检查拒绝后不得上传")));
        Assertions.assertEquals("文件内容检查未通过", failure.getMessage());
        Assertions.assertFalse(Files.exists(temporary.get()));
    }

    @Test
    void testMissingOrFailedContentCheckStopsUpload() {
        Assertions.assertThrows(IOException.class, () -> INFER_MISSING_EXTENSION.withCheckedFile(
                file("report", PDF), Set.of("application/pdf"), (input, type) -> null,
                (path, type, extension) -> Assertions.fail("检查无结论不得上传")));

        IOException failure = new IOException("检查超时");
        IOException actual = Assertions.assertThrows(IOException.class, () -> KEEP_ORIGINAL.withCheckedFile(
                file("report", PDF), Set.of("application/pdf"), (input, type) -> {
                    throw failure;
                }, (path, type, extension) -> Assertions.fail("检查异常不得上传")));
        Assertions.assertSame(failure, actual);
    }

    @Test
    void testContentCheckPreservesMissingExtensionMode() throws IOException {
        Set<String> allowedTypes = Set.of("application/pdf");
        String original = KEEP_ORIGINAL.withCheckedFile(file("report", PDF), allowedTypes,
                (input, type) -> true, (path, type, extension) -> extension);
        String inferred = INFER_MISSING_EXTENSION.withCheckedFile(file("report", PDF), allowedTypes,
                (input, type) -> true, (path, type, extension) -> extension);

        Assertions.assertNull(original);
        Assertions.assertEquals("pdf", inferred);
    }

    @Test
    void testKeepOriginalPreservesExtensionAndAllowsMissingExtension() throws IOException {
        Set<String> allowedTypes = Set.of("application/pdf");
        String original = KEEP_ORIGINAL.withCheckedFile(file("report.PDF", PDF), allowedTypes, (path, type, suffix) -> suffix);
        Assertions.assertEquals("PDF", original);
        String missing = KEEP_ORIGINAL.withCheckedFile(file("report", PDF), allowedTypes, (path, type, suffix) -> suffix);
        Assertions.assertNull(missing);
    }

    @Test
    void testKeepOriginalStillChecksContentAndAllowlist() {
        Assertions.assertThrows(BaseException.class, () -> KEEP_ORIGINAL.withCheckedFile(file("report.png", PDF),
                Set.of("application/pdf", "image/png"), (path, type, suffix) -> Assertions.fail("后缀不匹配不得上传")));
        Assertions.assertThrows(BaseException.class, () -> KEEP_ORIGINAL.withCheckedFile(file("report", PDF),
                Set.of("image/png"), (path, type, suffix) -> Assertions.fail("白名单外的文件不得上传")));
    }

    @Test
    void testMissingExtensionIsInferredOnlyWhenRequested() throws IOException {
        String extension = INFER_MISSING_EXTENSION.withCheckedFile(file("report", PDF), Set.of("application/pdf"),
                (path, mimeType, suffix) -> {
                    Assertions.assertEquals("application/pdf", mimeType);
                    Assertions.assertArrayEquals(PDF, Files.readAllBytes(path));
                    return suffix;
                });
        Assertions.assertEquals("pdf", extension);
        Assertions.assertThrows(BaseException.class, () -> INFER_MISSING_EXTENSION.withCheckedFile(file("report.png", PDF),
                Set.of("application/pdf", "image/png"), (path, type, suffix) -> Assertions.fail("不得覆盖已有的不匹配后缀")));
        Assertions.assertThrows(BaseException.class, () -> INFER_MISSING_EXTENSION.withCheckedFile(file("report", PDF),
                Set.of("image/png"), (path, type, suffix) -> Assertions.fail("无后缀文件仍需校验白名单")));
        Assertions.assertThrows(BaseException.class, () -> INFER_MISSING_EXTENSION.withCheckedFile(file("report.", PDF),
                Set.of("application/pdf"), (path, type, suffix) -> Assertions.fail("不得覆盖已有的空后缀")));
    }

    @Test
    void testMissingExtensionWithoutMappingStillReachesHandler() throws IOException {
        byte[] content = "{\\rtf1 Example}".getBytes(StandardCharsets.US_ASCII);
        String result = INFER_MISSING_EXTENSION.withCheckedFile(file("report", content), Set.of("application/rtf"),
                (path, mimeType, extension) -> {
                    Assertions.assertEquals("application/rtf", mimeType);
                    Assertions.assertNull(extension);
                    Assertions.assertArrayEquals(content, Files.readAllBytes(path));
                    return "uploaded";
                });
        Assertions.assertEquals("uploaded", result);
    }

    @Test
    void testDetectionFailureRetainsOriginalErrorContract() {
        byte[] invalidZip = {0x50, 0x4b, 0x03, 0x04, 0, 0, 0, 0};
        BaseException error = Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("report.zip", invalidZip), Set.of("application/zip"), (path, type, suffix) -> Assertions.fail("损坏文件不得进入上传回调")));
        Assertions.assertEquals(DefaultExceptionCode.COMMON_FRIENDLY_ERROR, error.getCode());
        Assertions.assertInstanceOf(IOException.class, error.getCause());
    }

    @Test
    void testExtensionIsAFileSuffixAndNotAUrl() {
        for (String name : new String[]{"report.pdf?x", "report.pdf#page1"}) {
            Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(file(name, PDF),
                    Set.of("application/pdf"), (path, type, suffix) -> Assertions.fail("不能把查询参数或片段带入后缀")));
        }
    }

    @Test
    void testJpegFilenameAliasesRemainAllowed() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Assertions.assertTrue(ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "jpeg", output));
        byte[] jpeg = output.toByteArray();
        for (String suffix : new String[]{"jpg", "jpeg", "jpe", "jfif"}) {
            byte[] uploaded = MultipartFileUploadUtils.withCheckedFile(file("picture." + suffix, jpeg), Set.of("image/jpeg"), (path, mimeType, extension) -> {
                Assertions.assertEquals("image/jpeg", mimeType);
                Assertions.assertEquals(suffix, extension);
                return Files.readAllBytes(path);
            });
            Assertions.assertArrayEquals(jpeg, uploaded);
        }
    }

    @Test
    void testCheckedFileCanBeReadTwiceAndIsDeletedAfterReturn() throws IOException {
        AtomicReference<Path> temporary = new AtomicReference<>();
        String result = MultipartFileUploadUtils.withCheckedFile(file("report.PDF", PDF), Set.of("application/pdf"), (path, mimeType, extension) -> {
            temporary.set(path);
            Assertions.assertEquals("application/pdf", mimeType);
            Assertions.assertEquals("pdf", extension);
            try (InputStream first = Files.newInputStream(path); InputStream second = Files.newInputStream(path)) {
                Assertions.assertArrayEquals(PDF, first.readAllBytes());
                Assertions.assertArrayEquals(PDF, second.readAllBytes());
            }
            return "uploaded";
        });
        Assertions.assertEquals("uploaded", result);
        Assertions.assertFalse(Files.exists(temporary.get()));
    }

    @Test
    void testEmptyFileNeverReachesHandler() {
        Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("empty.pdf", new byte[0]), Set.of("application/pdf"), (path, type, extension) -> Assertions.fail("空文件不得进入上传回调")));
    }

    @Test
    void testMissingFilenameAndExtensionNeverReachHandler() {
        for (String filename : new String[]{null, "", "report", "report."}) {
            Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                    file(filename, PDF), Set.of("application/pdf"), (path, type, extension) -> Assertions.fail("非法文件名不得进入上传回调")));
        }
    }

    @Test
    void testMismatchedExtensionNeverReachesHandler() {
        Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("report.png", PDF), Set.of("application/pdf", "image/png"), (path, type, extension) -> Assertions.fail("类型与后缀不符不得上传")));
    }

    @Test
    void testDisallowedMimeNeverReachesHandler() {
        Assertions.assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("report.pdf", PDF), Set.of("image/png"), (path, type, extension) -> Assertions.fail("白名单外的文件不得上传")));
    }

    @Test
    void testCopyFailureDeletesTemporaryFileAndPreservesException() {
        AtomicReference<Path> temporary = new AtomicReference<>();
        IOException failure = new IOException("复制中断");
        MockMultipartFile source = new MockMultipartFile("file", "report.pdf", "application/pdf", PDF) {
            @Override
            public void transferTo(File destination) throws IOException {
                temporary.set(destination.toPath());
                Files.write(destination.toPath(), new byte[]{1});
                throw failure;
            }
        };
        IOException actual = Assertions.assertThrows(IOException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                source, Set.of("application/pdf"), (path, type, extension) -> Assertions.fail("复制失败不得上传")));
        Assertions.assertSame(failure, actual);
        Assertions.assertNotNull(temporary.get());
        Assertions.assertFalse(Files.exists(temporary.get()));
    }

    @Test
    void testHandlerFailureIsPreservedAndTemporaryFileIsDeleted() {
        AtomicReference<Path> temporary = new AtomicReference<>();
        IOException failure = new IOException("上传中断");
        IOException actual = Assertions.assertThrows(IOException.class, () -> MultipartFileUploadUtils.withCheckedFile(
                file("report.pdf", PDF), Set.of("application/pdf"), (path, type, extension) -> {
                    temporary.set(path);
                    throw failure;
                }));
        Assertions.assertSame(failure, actual);
        Assertions.assertFalse(Files.exists(temporary.get()));
    }

    @Test
    void testCleanupFailureDoesNotChangeSuccessfulResult() throws IOException {
        AtomicReference<Path> temporary = new AtomicReference<>();
        try {
            String result = MultipartFileUploadUtils.withCheckedFile(file("report.pdf", PDF), Set.of("application/pdf"), (path, type, extension) -> {
                temporary.set(path);
                Files.delete(path);
                Files.createDirectory(path);
                Files.writeString(path.resolve("occupied"), "模拟清理时路径仍被占用");
                return "uploaded";
            });
            Assertions.assertEquals("uploaded", result);
        } finally {
            if (temporary.get() != null) {
                Files.deleteIfExists(temporary.get().resolve("occupied"));
                Files.deleteIfExists(temporary.get());
            }
        }
    }

    private MockMultipartFile file(String filename, byte[] content) {
        return new MockMultipartFile("file", filename, "application/octet-stream", content);
    }
}
