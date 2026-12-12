package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.stereotype.Component;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;

@Component
@RequiredArgsConstructor
@Slf4j
public class TikaTextExtractor implements TextExtractor {

    private static final int MAX_EXTRACTED_CHARACTERS = 2_000_000;

    private final TextNormalizer textNormalizer;
    private final UploadFileValidator uploadFileValidator;

    @Override
    public String extract(final ValidatedUpload upload) {
        if (upload == null || upload.file() == null) {
            throw new InvalidRequestException("Validated upload is required for text extraction");
        }

        final ValidatedUpload validatedUpload = uploadFileValidator.validate(upload.file());
        final Metadata metadata = new Metadata();
        metadata.set(TikaCoreProperties.RESOURCE_NAME_KEY, validatedUpload.originalFilename());
        final BodyContentHandler handler = new BodyContentHandler(MAX_EXTRACTED_CHARACTERS);

        try (InputStream input = validatedUpload.file().getInputStream()) {
            new AutoDetectParser().parse(input, handler, metadata, new ParseContext());
        } catch (final IOException | SAXException | TikaException ex) {
            log.warn("Text extraction failed for validated {} upload", validatedUpload.fileType(), ex);
            throw new InvalidRequestException("Unable to extract text from the uploaded file");
        }

        final String normalized = textNormalizer.normalize(handler.toString());
        if (normalized.isBlank()) {
            throw new InvalidRequestException("Uploaded document contains no extractable text");
        }
        return normalized;
    }
}
