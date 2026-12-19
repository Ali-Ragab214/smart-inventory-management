package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TikaTextExtractorTest {

    private final UploadFileValidator validator = new UploadFileValidator();
    private final TikaTextExtractor extractor = new TikaTextExtractor(new TextNormalizer(), validator);

    @Test
    @DisplayName("Extracts and normalizes text from a valid TXT upload")
    void extractsTxtUpload() {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "contract.txt", "text/plain",
                "1. Terms\r\n\r\n\r\nUnit price   is 12.50 USD.".getBytes(StandardCharsets.UTF_8));

        final ValidatedUpload validated = validator.validate(file);
        assertEquals(UploadFileType.TXT, validated.fileType());
        assertEquals("1. Terms\n\nUnit price is 12.50 USD.", extractor.extract(validated));
    }

    @Test
    @DisplayName("Extracts text from a valid PDF upload")
    void extractsPdfUpload() throws IOException {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "supplier-contract.pdf", "application/pdf",
                createPdf("Master Supply Agreement for SKU-118"));

        final ValidatedUpload validated = validator.validate(file);
        assertEquals(UploadFileType.PDF, validated.fileType());
        final String text = extractor.extract(validated);
        assertTrue(text.contains("Master Supply Agreement for SKU-118"));
    }

    @Test
    @DisplayName("Extracts text from a valid DOCX upload")
    void extractsDocxUpload() throws IOException {
        final MockMultipartFile file = new MockMultipartFile(
                "file", "terms.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                createMinimalDocx("Net 30 payment terms apply to all finalized orders."));

        final ValidatedUpload validated = validator.validate(file);
        assertEquals(UploadFileType.DOCX, validated.fileType());
        final String text = extractor.extract(validated);
        assertTrue(text.contains("Net 30 payment terms apply to all finalized orders."));
    }

    @Test
    @DisplayName("Rejects empty, unsupported extension, and mismatched MIME/content uploads")
    void rejectsInvalidUploads() {
        final MockMultipartFile empty = new MockMultipartFile(
                "file", "empty.txt", "text/plain", new byte[0]);
        final MockMultipartFile exe = new MockMultipartFile(
                "file", "malware.exe", "application/octet-stream", "abc".getBytes(StandardCharsets.UTF_8));
        final MockMultipartFile fakePdf = new MockMultipartFile(
                "file", "fake.pdf", "application/pdf", "not a pdf".getBytes(StandardCharsets.UTF_8));
        final MockMultipartFile mismatchedMime = new MockMultipartFile(
                "file", "contract.txt", "application/pdf", "plain text".getBytes(StandardCharsets.UTF_8));

        assertThrows(InvalidRequestException.class, () -> validator.validate(empty));
        assertThrows(InvalidRequestException.class, () -> validator.validate(exe));
        assertThrows(InvalidRequestException.class, () -> validator.validate(fakePdf));
        assertThrows(InvalidRequestException.class, () -> validator.validate(mismatchedMime));
    }

    private static byte[] createPdf(final String line) throws IOException {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            final PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(72, 720);
                stream.showText(line);
                stream.endText();
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] createMinimalDocx(final String text) throws IOException {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output)) {
            writeZipEntry(zip, "[Content_Types].xml",
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Default Extension="xml" ContentType="application/xml"/>
                      <Override PartName="/word/document.xml"
                        ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                    """);
            writeZipEntry(zip, "_rels/.rels",
                    """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1"
                        Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument"
                        Target="word/document.xml"/>
                    </Relationships>
                    """);
            writeZipEntry(zip, "word/document.xml",
                    """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>%s</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                    """.formatted(text));
            zip.finish();
            return output.toByteArray();
        }
    }

    private static void writeZipEntry(final ZipOutputStream zip, final String name, final String content)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
