package ali.ragab.saas_multi_tennant_app.agents.rag.ingest;

import org.springframework.web.multipart.MultipartFile;

public record ValidatedUpload(
        MultipartFile file,
        String originalFilename,
        UploadFileType fileType,
        String detectedContentType
) {
}
