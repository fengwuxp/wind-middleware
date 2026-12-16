package com.wind.common.util;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageRelationshipTypes;
import org.apache.poi.openxml4j.opc.PackagingURIHelper;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 使用真实 Office 容器验证内容分类；不以文件扩展名决定结果。
 *
 * @author wuxp
 * @since 2026-12-15
 */
class FileMimeTypeDetectUtilsContentTests {

    @TempDir
    Path directory;

    @Test
    void testMp4ContainerBrandsAreDetectedWithoutFilename() throws IOException {
        Path file = directory.resolve("video.bin");
        for (String brands : new String[]{"isomiso2avc1mp41", "isomiso6", "iso5iso6mp41", "avc1iso2mp41", "mp41isom", "mp42isom"}) {
            Files.write(file, fileTypeBox(brands));
            assertEquals("video/mp4", FileMimeTypeDetectUtils.detectContent(file), brands);
        }
    }

    @Test
    void testOtherContainersAndTruncatedFileTypeBoxAreNotMp4() throws IOException {
        Path file = directory.resolve("video.mp4");
        for (String brands : new String[]{"qt  qt  ", "M4A isomiso2", "avifmif1isom", "heicmif1isom"}) {
            Files.write(file, fileTypeBox(brands));
            assertNotEquals("video/mp4", FileMimeTypeDetectUtils.detectContent(file), brands);
        }
        byte[] truncated = fileTypeBox("isomiso6");
        truncated[3] = 32;
        Files.write(file, truncated);
        assertNotEquals("video/mp4", FileMimeTypeDetectUtils.detectContent(file));
    }

    private byte[] fileTypeBox(String brands) {
        byte[] codes = brands.getBytes(StandardCharsets.US_ASCII);
        int size = 12 + codes.length;
        return ByteBuffer.allocate(size).putInt(size).put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put(codes, 0, 4).putInt(0).put(codes, 4, codes.length - 4).array();
    }

    @Test
    void testPlainZipIsNotPromotedByOfficeFilename() throws Exception {
        Path file = directory.resolve("renamed.docx");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            output.putNextEntry(new ZipEntry("note.txt"));
            output.write("ordinary zip".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(file));
        Path renamed = Files.move(file, directory.resolve("renamed.xlsx"));
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(renamed));
    }

    @Test
    void testDocxIsDetectedWithoutFilenameAndNotModified() throws Exception {
        Path file = directory.resolve("content.bin");
        try (XWPFDocument document = new XWPFDocument(); OutputStream output = Files.newOutputStream(file)) {
            document.createParagraph().createRun().setText("content detection");
            document.write(output);
        }
        byte[] before = Files.readAllBytes(file);
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", FileMimeTypeDetectUtils.detectContent(file));
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void testXlsxIsDetectedWithoutFilename() throws Exception {
        Path file = directory.resolve("content.bin");
        try (XSSFWorkbook workbook = new XSSFWorkbook(); OutputStream output = Files.newOutputStream(file)) {
            workbook.createSheet("sheet").createRow(0).createCell(0).setCellValue("content detection");
            workbook.write(output);
        }
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testXlsIsDetectedWithoutFilename() throws Exception {
        Path file = directory.resolve("content.bin");
        try (HSSFWorkbook workbook = new HSSFWorkbook(); OutputStream output = Files.newOutputStream(file)) {
            workbook.createSheet("sheet").createRow(0).createCell(0).setCellValue("content detection");
            workbook.write(output);
        }
        assertEquals("application/vnd.ms-excel", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testLegacyWordContainerIsClassifiedByDirectory() throws Exception {
        Path file = writeOle("content.bin", "WordDocument");
        assertEquals("application/msword", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testUnrelatedOleIsNotPromotedByWordFilename() throws Exception {
        Path file = writeOle("renamed.doc", "unrelated-data");
        assertEquals("application/x-tika-msoffice", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testOleDirectoryNameDoesNotPretendToBeWordDocument() throws Exception {
        Path file = directory.resolve("renamed.doc");
        try (POIFSFileSystem container = new POIFSFileSystem(); OutputStream output = Files.newOutputStream(file)) {
            container.createDirectory("WordDocument");
            container.writeFilesystem(output);
        }
        assertEquals("application/x-tika-msoffice", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testAmbiguousOleContainerIsNotClassifiedAsWordOrExcel() throws Exception {
        Path file = directory.resolve("ambiguous.doc");
        try (POIFSFileSystem container = new POIFSFileSystem(); OutputStream output = Files.newOutputStream(file)) {
            container.createDocument(new ByteArrayInputStream(new byte[64]), "WordDocument");
            container.createDocument(new ByteArrayInputStream(new byte[64]), "Workbook");
            container.writeFilesystem(output);
        }
        assertEquals("application/x-tika-msoffice", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testMissingMainDocumentDoesNotPromoteZipToOffice() throws Exception {
        Path file = directory.resolve("missing.docx");
        try (OPCPackage container = OPCPackage.create(file.toFile())) {
            container.addRelationship(PackagingURIHelper.createPartName("/missing.xml"), TargetMode.INTERNAL,
                    PackageRelationshipTypes.CORE_DOCUMENT);
        }
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testMalformedZipIsRejected() throws Exception {
        Path file = directory.resolve("broken.xlsx");
        Files.write(file, new byte[]{0x50, 0x4b, 0x03, 0x04, 0, 0, 0, 0});
        assertThrows(IOException.class, () -> FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testOrdinaryZipCanContainFileNamedLikeOpcManifest() throws Exception {
        Path file = directory.resolve("ordinary.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            output.putNextEntry(new ZipEntry("[Content_Types].xml"));
            output.write("not xml".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testExternalMainDocumentDoesNotPromoteZipToOffice() throws Exception {
        Path file = directory.resolve("external.docx");
        try (OPCPackage container = OPCPackage.create(file.toFile())) {
            container.addExternalRelationship("https://invalid.example/document.xml", PackageRelationshipTypes.CORE_DOCUMENT);
        }
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testMultipleMainDocumentRelationshipsDoNotPromoteZipToOffice() throws Exception {
        Path file = directory.resolve("multiple.docx");
        try (OPCPackage container = OPCPackage.create(file.toFile())) {
            container.addRelationship(PackagingURIHelper.createPartName("/one.xml"), TargetMode.INTERNAL,
                    PackageRelationshipTypes.CORE_DOCUMENT);
            container.addRelationship(PackagingURIHelper.createPartName("/two.xml"), TargetMode.INTERNAL,
                    PackageRelationshipTypes.CORE_DOCUMENT);
        }
        assertEquals("application/zip", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testMainPartContentTypeIsUsedInsteadOfPartName() throws Exception {
        Path file = directory.resolve("renamed.docx");
        try (OPCPackage container = OPCPackage.create(file.toFile())) {
            var name = PackagingURIHelper.createPartName("/arbitrary/main.xml");
            var part = container.createPart(name, "application/vnd.ms-word.document.macroEnabled.main+xml");
            try (OutputStream output = part.getOutputStream()) {
                output.write("<document/>".getBytes(StandardCharsets.UTF_8));
            }
            container.addRelationship(name, TargetMode.INTERNAL, PackageRelationshipTypes.CORE_DOCUMENT);
        }
        assertEquals("application/vnd.ms-word.document.macroEnabled.12", FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testExistingZipEntryCountLimitIsAppliedWithoutChangingIt() throws Exception {
        long limit = ZipSecureFile.getMaxFileCount();
        Path file = directory.resolve("many.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            for (long index = 0; index <= limit; index++) {
                output.putNextEntry(new ZipEntry("entry-" + index));
                output.closeEntry();
            }
        }
        assertThrows(IOException.class, () -> FileMimeTypeDetectUtils.detectContent(file));
        assertEquals(limit, ZipSecureFile.getMaxFileCount());
    }

    @Test
    void testOpcReadsRetainZipCompressionRatioProtection() throws Exception {
        Path file = directory.resolve("compressed.docx");
        String manifest = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + " ".repeat(300_000) + "</Types>";
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            output.putNextEntry(new ZipEntry("[Content_Types].xml"));
            output.write(manifest.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        IOException failure = assertThrows(IOException.class, () -> FileMimeTypeDetectUtils.detectContent(file));
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        assertTrue(cause.getMessage().contains("Zip bomb"));
    }

    @Test
    void testRootRelationshipReadFailureIsNotSwallowedByOpc() throws Exception {
        Path file = directory.resolve("compressed-relationships.zip");
        Map<String, String> entries = Map.of(
                "[Content_Types].xml", """
                        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                        </Types>
                        """,
                "_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + " ".repeat(300_000) + "</Relationships>"
        );
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var entry : entries.entrySet()) {
                output.putNextEntry(new ZipEntry(entry.getKey()));
                output.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                output.closeEntry();
            }
        }
        IOException failure = assertThrows(IOException.class, () -> FileMimeTypeDetectUtils.detectContent(file));
        assertTrue(failure.getMessage().contains("Zip bomb"));
    }

    @Test
    void testCorruptCompressedEntryIsAnIoFailureInsteadOfOrdinaryZip() throws Exception {
        Path file = writeZipWithTextManifest();
        byte[] archive = Files.readAllBytes(file);
        int nameLength = Byte.toUnsignedInt(archive[26]) | (Byte.toUnsignedInt(archive[27]) << 8);
        int extraLength = Byte.toUnsignedInt(archive[28]) | (Byte.toUnsignedInt(archive[29]) << 8);
        archive[30 + nameLength + extraLength] = 0x07;
        Files.write(file, archive);
        assertThrows(IOException.class, () -> FileMimeTypeDetectUtils.detectContent(file));
    }

    @Test
    void testPlainTextIsNotPromotedByImageFilename() throws Exception {
        Path file = directory.resolve("renamed.png");
        Files.writeString(file, "ordinary text");
        assertEquals("text/plain", FileMimeTypeDetectUtils.detectContent(file));
    }

    private Path writeOle(String filename, String entry) throws IOException {
        Path file = directory.resolve(filename);
        try (POIFSFileSystem container = new POIFSFileSystem(); OutputStream output = Files.newOutputStream(file)) {
            container.createDocument(new ByteArrayInputStream(new byte[64]), entry);
            container.writeFilesystem(output);
        }
        return file;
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
