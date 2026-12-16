package ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ExportParams;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DocIdentifierTest {

    @Test
    void testDocIdentifierFromExportParams() {
        ExportParams exportParams = ExportParams.builder().projectId("projectId").locationPath("space/doc").build();
        DocIdentifier docIdentifier = DocIdentifier.of(exportParams);
        assertEquals("projectId", docIdentifier.getProjectId());
        assertEquals("space", docIdentifier.getSpaceId());
        assertEquals("doc", docIdentifier.getDocumentName());
    }

    @Test
    void testDocIdentifierTakesTheRevisionOfTheDocumentBeforeTheBaseline() {
        ExportParams withBoth = ExportParams.builder().projectId("projectId").locationPath("space/doc").baselineRevision("10").revision("5").build();
        assertEquals("5", DocIdentifier.of(withBoth).getRevision());

        ExportParams baselineOnly = ExportParams.builder().projectId("projectId").locationPath("space/doc").baselineRevision("10").build();
        assertEquals("10", DocIdentifier.of(baselineOnly).getRevision());

        ExportParams none = ExportParams.builder().projectId("projectId").locationPath("space/doc").build();
        assertNull(DocIdentifier.of(none).getRevision());
    }

    @Test
    void testDocIdentifierTakesTheCollection() {
        ExportParams fromCollection = ExportParams.builder().projectId("projectId").locationPath("space/doc").collection("drivepilot/3").build();
        assertEquals("drivepilot/3", DocIdentifier.of(fromCollection).getCollection());

        ExportParams standalone = ExportParams.builder().projectId("projectId").locationPath("space/doc").build();
        assertNull(DocIdentifier.of(standalone).getCollection());
    }
}
