package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import ali.ragab.saas_multi_tennant_app.exceptions.InvalidRequestException;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Component
@Slf4j
public class UploadFileValidator {

    public static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024; // 10 MB
    private static final int INSPECTION_BYTES = 8192;//read the first 8 KB of the file for signature inspection
    private static final int MAX_DOCX_ENTRIES = 2048;//maximum number of entries in a DOCX zip package
    private static final long MAX_DOCX_UNCOMPRESSED_BYTES = 50L * 1024 * 1024;//maximum total uncompressed size of a DOCX zip package
    private static final long MAX_DOCX_ENTRY_UNCOMPRESSED_BYTES = 20L * 1024 * 1024;//maximum uncompressed size of a single entry in a DOCX zip package
    private static final long MAX_DOCX_COMPRESSION_RATIO = 100L;//maximum allowed compression ratio for a DOCX zip entry (uncompressed size / compressed size)
    private static final int ZIP_BUFFER_SIZE = 8192;//buffer size for reading zip entries

    private final Tika tika = new Tika();


    public ValidatedUpload validate(final MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() <= 0) {
            throw new InvalidRequestException("Uploaded file must not be empty");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new InvalidRequestException("Uploaded file must not exceed 10 MB");
        }

        final String originalFilename = requireFilename(file.getOriginalFilename());
        final UploadFileType fileType = fileTypeFor(originalFilename);
        final byte[] prefix = readPrefix(file);
        final String detectedContentType = detectContentType(file, originalFilename);

        validateDeclaredContentType(file.getContentType(), fileType);
        validateContent(file, fileType, prefix, detectedContentType);

        return new ValidatedUpload(file, originalFilename, fileType, detectedContentType);
    }

    private String requireFilename(final String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new InvalidRequestException("Uploaded file name is required");
        }
        final String filename = originalFilename.replace('\\', '/');
        final String normalized = filename.substring(filename.lastIndexOf('/') + 1).trim();
        if (normalized.isBlank()) {
            throw new InvalidRequestException("Uploaded file name is required");
        }
        return normalized;
    }

    private UploadFileType fileTypeFor(final String filename) {
        final int extensionIndex = filename.lastIndexOf('.');
        if (extensionIndex < 1 || extensionIndex == filename.length() - 1) {
            throw new InvalidRequestException("Only PDF, DOCX, and TXT files are supported");
        }
        return switch (filename.substring(extensionIndex + 1).toLowerCase(Locale.ROOT)) {
            case "pdf" -> UploadFileType.PDF;
            case "docx" -> UploadFileType.DOCX;
            case "txt" -> UploadFileType.TXT;
            default -> throw new InvalidRequestException("Only PDF, DOCX, and TXT files are supported");
        };
    }

    private byte[] readPrefix(final MultipartFile file) {
        try (InputStream input = file.getInputStream()) {
            return input.readNBytes(INSPECTION_BYTES);
        } catch (final IOException ex) {
            log.warn("Unable to inspect uploaded file signature", ex);
            throw new InvalidRequestException("Unable to inspect uploaded file");
        }
    }

    private String detectContentType(final MultipartFile file, final String filename) {
        try (InputStream input = file.getInputStream()) {
            return tika.detect(input, filename).toLowerCase(Locale.ROOT);
        } catch (final IOException ex) {
            log.warn("Unable to detect uploaded file content type", ex);
            throw new InvalidRequestException("Unable to inspect uploaded file type");
        }
    }

    private void validateDeclaredContentType(final String declaredContentType, final UploadFileType fileType) {
        if (declaredContentType == null || declaredContentType.isBlank()) {
            return;
        }
        final String declared = declaredContentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        if ("application/octet-stream".equals(declared) || isDeclaredTypeCompatible(declared, fileType)) {
            return;
        }
        throw new InvalidRequestException("Declared file type is incompatible with the file extension");
    }

    private boolean isDeclaredTypeCompatible(final String declared, final UploadFileType fileType) {
        return switch (fileType) {
            case PDF -> "application/pdf".equals(declared);
            case DOCX -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(declared);
            case TXT -> declared.startsWith("text/");
        };
    }

    private void validateContent(
            final MultipartFile file,
            final UploadFileType fileType,
            final byte[] prefix,
            final String detectedContentType) {
        switch (fileType) {
            case PDF -> validatePdf(prefix, detectedContentType);
            case DOCX -> validateDocx(file, prefix, detectedContentType);
            case TXT -> validateText(prefix, detectedContentType);
        }
    }

    private void validatePdf(final byte[] prefix, final String detectedContentType) {
        if (!startsWith(prefix, "%PDF-".getBytes(StandardCharsets.US_ASCII)) || !"application/pdf".equals(detectedContentType)) {
            throw new InvalidRequestException("Uploaded PDF content is invalid or malformed");
        }
    }

    private void validateDocx(
            final MultipartFile file,
            final byte[] prefix,
            final String detectedContentType) {
        if (!startsWith(prefix, new byte[]{'P', 'K', 3, 4}) || !isDocxPackage(file)) {
            throw new InvalidRequestException("Uploaded DOCX content is invalid or malformed");
        }
        if (!"application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(detectedContentType)
                && !"application/zip".equals(detectedContentType)) {
            throw new InvalidRequestException("Uploaded DOCX content does not match its file type");
        }
    }

    private boolean isDocxPackage(final MultipartFile file) {
        boolean contentTypesFound = false;
        boolean documentFound = false;
        int entries = 0;
        long totalUncompressedBytes = 0;
        try (ZipInputStream zip = new ZipInputStream(file.getInputStream())) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_DOCX_ENTRIES) {
                    throw new InvalidRequestException("DOCX file contains too many entries");
                }
                final String name = entry.getName();
                if (isUnsafeZipEntryName(name)) {
                    throw new InvalidRequestException("DOCX package contains an invalid entry");
                }
                validateDeclaredZipEntrySize(entry);

                final long entryUncompressedBytes = readEntryWithinLimits(zip, totalUncompressedBytes);
                totalUncompressedBytes += entryUncompressedBytes;
                validateCompressionRatio(entry, entryUncompressedBytes);

                contentTypesFound |= "[Content_Types].xml".equals(name);
                documentFound |= "word/document.xml".equals(name);
                zip.closeEntry();
            }
        } catch (final IOException ex) {
            log.warn("Unable to inspect DOCX package", ex);
            throw new InvalidRequestException("Uploaded DOCX content is invalid or malformed");
        }
        return contentTypesFound && documentFound;
    }

    private boolean isUnsafeZipEntryName(final String name) {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains("\\")) {
            return true;
        }
        if (name.length() >= 2 && Character.isLetter(name.charAt(0)) && name.charAt(1) == ':') {
            return true;
        }
        for (final String segment : name.split("/", -1)) {
            if ("..".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    private void validateDeclaredZipEntrySize(final ZipEntry entry) {
        final long declaredSize = entry.getSize();
        if (declaredSize > MAX_DOCX_ENTRY_UNCOMPRESSED_BYTES) {
            throw new InvalidRequestException("DOCX file contains an entry that is too large");
        }
    }

    private long readEntryWithinLimits(final ZipInputStream zip, final long currentTotal) throws IOException {
        final byte[] buffer = new byte[ZIP_BUFFER_SIZE];
        long entryTotal = 0;
        int read;
        while ((read = zip.read(buffer)) != -1) {
            entryTotal += read;
            if (entryTotal > MAX_DOCX_ENTRY_UNCOMPRESSED_BYTES) {
                throw new InvalidRequestException("DOCX file contains an entry that is too large");
            }
            if (currentTotal + entryTotal > MAX_DOCX_UNCOMPRESSED_BYTES) {
                throw new InvalidRequestException("DOCX file expands beyond the permitted size");
            }
        }
        return entryTotal;
    }

    private void validateCompressionRatio(final ZipEntry entry, final long actualUncompressedBytes) {
        final long compressedSize = entry.getCompressedSize();
        if (compressedSize < 0) {
            return;
        }
        if (compressedSize == 0 && actualUncompressedBytes > 0) {
            throw new InvalidRequestException("DOCX file contains a suspiciously compressed entry");
        }
        if (compressedSize > 0 && actualUncompressedBytes > compressedSize * MAX_DOCX_COMPRESSION_RATIO) {
            throw new InvalidRequestException("DOCX file contains a suspiciously compressed entry");
        }
    }

    private void validateText(final byte[] prefix, final String detectedContentType) {
        if (!looksLikeText(prefix)
                || !(detectedContentType.startsWith("text/") || "application/octet-stream".equals(detectedContentType))) {
            throw new InvalidRequestException("Uploaded TXT content is invalid or malformed");
        }
    }

    private boolean startsWith(final byte[] content, final byte[] signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (content[index] != signature[index]) {
                return false;
            }
        }
        return true;
    }

    private boolean looksLikeText(final byte[] content) {
        if (content.length == 0) {
            return false;
        }
        if (startsWith(content, new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF})
                || startsWith(content, new byte[]{(byte) 0xFF, (byte) 0xFE})
                || startsWith(content, new byte[]{(byte) 0xFE, (byte) 0xFF})) {
            return true;
        }
        int invalidControls = 0;
        for (final byte value : content) {
            final int unsigned = Byte.toUnsignedInt(value);
            if (unsigned == 0) {
                return false;
            }
            if (unsigned < 32 && unsigned != '\n' && unsigned != '\r' && unsigned != '\t' && unsigned != '\f') {
                invalidControls++;
            }
        }
        return invalidControls * 100 <= content.length;
    }
}
