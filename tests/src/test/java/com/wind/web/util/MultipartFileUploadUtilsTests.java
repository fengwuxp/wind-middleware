package com.wind.web.util;

import com.wind.common.exception.BaseException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 上传回调只能观察到已校验且可完整读取的文件，临时文件由工具清理。
 *
 * @author wuxp
 * @since 2026-12-15
 */
class MultipartFileUploadUtilsTests {

    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.UTF_8);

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
