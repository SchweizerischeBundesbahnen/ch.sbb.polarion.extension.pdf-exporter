package ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ExportParams;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@ToString
@EqualsAndHashCode(callSuper = false)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Unique document identifier data")
public class DocIdentifier {

    private static final String DEFAULT_SPACE_ID = "_default";

    @Schema(description = "Project ID")
    private @Nullable String projectId;

    @Schema(description = "Space ID")
    private @Nullable String spaceId;

    @Schema(description = "Document name")
    private @NotNull String documentName;

    @Schema(description = "The revision the document is open at, or the baseline revision. Matching queries run against HEAD when it is omitted")
    private @Nullable String revision;

    @Schema(description = "The collection the document is open from, as ExportParams.collection names it. Without a revision, matching queries run at the revision the collection holds the document at")
    private @Nullable String collection;

    public DocIdentifier(@Nullable String projectId, @Nullable String spaceId, @NotNull String documentName) {
        this(projectId, spaceId, documentName, null, null);
    }

    public static DocIdentifier of(@NotNull ExportParams exportParams) {
        String locationPath = exportParams.getLocationPath();
        String[] locationParts = locationPath != null ? locationPath.split("/") : new String[0];

        return DocIdentifier.builder()
                .projectId(exportParams.getProjectId())
                .spaceId(locationParts.length > 0 ? locationParts[0] : DEFAULT_SPACE_ID)
                .documentName(locationParts.length > 1 ? locationParts[1] : "")
                .revision(exportParams.getRevision() != null ? exportParams.getRevision() : exportParams.getBaselineRevision())
                .collection(exportParams.getCollection())
                .build();
    }
}
