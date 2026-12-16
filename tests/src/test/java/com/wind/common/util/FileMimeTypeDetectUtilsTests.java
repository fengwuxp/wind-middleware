package com.wind.common.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.util.MimeType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * @author wuxp
 * @date 2025-10-22 14:06
 **/
class FileMimeTypeDetectUtilsTests {

    @TempDir
    Path directory;


    @Test
    void testDetectPom() {
        Path path = Paths.get(System.getProperty("user.dir"), "pom.xml");
        String mimeType = FileMimeTypeDetectUtils.detect(path);
        Assertions.assertEquals("application/xml", mimeType);
    }

    @Test
    void testFilenameMappingPreservesLegacyMimeAliases() {
        for (String filename : new String[]{"picture.jpg", "picture.jpeg", "picture.jpe", "picture.jfif"}) {
            Assertions.assertEquals("image/jpeg", FileMimeTypeDetectUtils.detectByFilename(filename));
        }
        Assertions.assertEquals("application/msword", FileMimeTypeDetectUtils.detectByFilename("document.dot"));
        Assertions.assertEquals("application/vnd.ms-excel", FileMimeTypeDetectUtils.detectByFilename("workbook.xlt"));
    }

    @Test
    void testFileDetectionClosesItsOwnStream() throws IOException {
        Path file = directory.resolve("document.pdf");
        TrackingInputStream input = new TrackingInputStream();
        try (MockedStatic<Files> files = Mockito.mockStatic(Files.class, Mockito.CALLS_REAL_METHODS)) {
            files.when(() -> Files.newInputStream(file)).thenReturn(input);
            Assertions.assertEquals("application/pdf", FileMimeTypeDetectUtils.detect(file));
            Assertions.assertTrue(input.closed);
        }
    }

    @Test
    void testBorrowedStreamRemainsOpenAndReadable() throws IOException {
        try (TrackingInputStream input = new TrackingInputStream()) {
            Assertions.assertEquals("application/pdf", FileMimeTypeDetectUtils.detect(input, "document.pdf"));
            Assertions.assertFalse(input.closed);
            Assertions.assertEquals('%', input.read());
        }
    }

    @Test
    void testDetectedFileCanBeOpenedForUploadAfterDetection() throws IOException {
        byte[] content = "%PDF-1.7\n%%EOF".getBytes(StandardCharsets.UTF_8);
        Path file = directory.resolve("document.pdf");
        Files.write(file, content);
        Assertions.assertEquals("application/pdf", FileMimeTypeDetectUtils.detect(file));
        try (InputStream upload = Files.newInputStream(file)) {
            Assertions.assertArrayEquals(content, upload.readAllBytes());
        }
    }

    private static final class TrackingInputStream extends ByteArrayInputStream {

        private boolean closed;

        private TrackingInputStream() {
            super("%PDF-1.7\n%%EOF".getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
