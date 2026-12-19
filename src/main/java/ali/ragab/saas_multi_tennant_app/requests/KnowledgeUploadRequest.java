package ali.ragab.saas_multi_tennant_app.requests;

import ali.ragab.saas_multi_tennant_app.agents.rag.KnowledgeSourceType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class KnowledgeUploadRequest {

    @NotNull(message = "File is required")
    private MultipartFile file;

    @NotNull(message = "Source type is required")
    private KnowledgeSourceType sourceType;

    @Size(max = 36, message = "Vendor id must not exceed 36 characters")
    private String vendorId;

    @Size(max = 255, message = "SKU must not exceed 255 characters")
    private String sku;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate docDate;

    @Size(max = 500, message = "Title must not exceed 500 characters")
    private String title;

    @Size(max = 255, message = "Source reference id must not exceed 255 characters")
    private String sourceRefId;
}
