package com.wind.web.util;

import com.wind.common.exception.BaseException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 上传层允许普通 ZIP 的任意条目名称，同时拒绝 ZIP 伪造 Office 后缀。
 *
 * @author wuxp
 * @since 2026-12-15
 */
class MultipartFileUploadZipTests {

    @TempDir
    Path directory;

    @Test
    void testAllowedZipWithNonOpcManifestCanBeUploaded() throws Exception {
        Path file = writeZipWithTextManifest();
        byte[] archive = Files.readAllBytes(file);
        MockMultipartFile upload = new MockMultipartFile("file", "ordinary.zip", "application/zip", archive);
        byte[] uploaded = MultipartFileUploadUtils.withCheckedFile(upload, Set.of("application/zip"), (path, mimeType, extension) -> {
            assertEquals("application/zip", mimeType);
            assertEquals("zip", extension);
            return Files.readAllBytes(path);
        });
        assertArrayEquals(archive, uploaded);
    }

    @Test
    void testNonOpcZipRenamedToOfficeNeverReachesUploadHandler() throws Exception {
        Path file = writeZipWithTextManifest();
        byte[] archive = Files.readAllBytes(file);
        Set<String> types = Set.of("application/zip", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        for (String filename : new String[]{"renamed.docx", "renamed.xlsx"}) {
            MockMultipartFile upload = new MockMultipartFile("file", filename, "application/zip", archive);
            assertThrows(BaseException.class, () -> MultipartFileUploadUtils.withCheckedFile(upload, types,
                    (path, mimeType, extension) -> fail("伪造 Office 后缀不得进入上传回调")));
        }
    }

    private Path writeZipWithTextManifest() throws IOException {
        Path file = directory.resolve("ordinary.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            output.putNextEntry(new ZipEntry("[Content_Types].xml"));
            output.write("ordinary zip content".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return file;
    }
}
