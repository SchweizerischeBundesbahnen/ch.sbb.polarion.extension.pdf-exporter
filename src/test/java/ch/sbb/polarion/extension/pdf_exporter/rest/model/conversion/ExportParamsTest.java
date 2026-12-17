package ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.stylepackage.StylePackageModel;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ExportParamsTest {

    @Test
    void documentTypeDefaultsToLiveDocAndKeepsIt() {
        ExportParams params = new ExportParams();

        assertEquals(DocumentType.LIVE_DOC, params.getDocumentType());
        assertEquals(DocumentType.LIVE_DOC, params.getDocumentType());
    }

    @Test
    void documentTypeKeepsTheValueSet() {
        ExportParams params = ExportParams.builder().documentType(DocumentType.TEST_RUN).build();

        assertEquals(DocumentType.TEST_RUN, params.getDocumentType());
    }

    @Test
    @SuppressWarnings("java:S5961") // Suppress "Refactor this method to reduce the number of assertions" warning
    void testOverwriteByStylePackage() {
        ExportParams params = ExportParams.builder()
                .coverPage("coverPage1")
                .headerFooter("headerFooter1")
                .firstPageHeaderFooter("firstPageHeaderFooter1")
                .css("css1")
                .localization("localization1")
                .webhooks("webhooks1")
                .headersColor("headersColor1")
                .paperSize(PaperSize.A4)
                .orientation(Orientation.LANDSCAPE)
                .pdfVariant(PdfVariant.PDF_A_2B)
                .fitToPage(true)
                .renderComments(CommentsRenderType.ALL)
                .includeUnreferencedComments(true)
                .watermark(true)
                .markReferencedWorkitems(true)
                .cutEmptyChapters(true)
                .cutEmptyWIAttributes(true)
                .cutLocalUrls(true)
                .followHTMLPresentationalHints(true)
                .metadataFields(List.of("meta1", "meta2"))
                .numberedListStyles("numberedListStyle1")
                .chapters(List.of("1", "2"))
                .language("language1")
                .linkedWorkitemRoles(List.of("role1", "role2"))
                .attachmentsFilter("attachmentFilter1")
                .testcaseFieldId("testcaseFieldId1")
                .embedAttachments(true)
                .build();

        StylePackageModel stylePackageModel = StylePackageModel.builder()
                .coverPage("coverPage2")
                .headerFooter("headerFooter2")
                .firstPageHeaderFooter("firstPageHeaderFooter2")
                .css("css2")
                .localization("localization2")
                .webhooks("webhooks2")
                .headersColor("headersColor2")
                .paperSize("A5")
                .orientation("PORTRAIT")
                .pdfVariant("PDF_A_3B")
                .metadataFields("meta3,meta4")
                .customNumberedListStyles("numberedListStyle2")
                .specificChapters("3,4")
                .language("language2")
                .languageCustomField("myLanguageField")
                .linkedWorkitemRoles(List.of("role3", "role4"))
                .linkRoleDirection("DIRECT")
                .attachmentsFilter("attachmentFilter2")
                .testcaseFieldId("testcaseFieldId2")
                .build();

        params.overwriteByStylePackage(stylePackageModel);

        assertEquals("coverPage2", params.getCoverPage());
        assertEquals("headerFooter2", params.getHeaderFooter());
        assertEquals("firstPageHeaderFooter2", params.getFirstPageHeaderFooter());
        assertEquals("css2", params.getCss());
        assertEquals("localization2", params.getLocalization());
        assertEquals("webhooks2", params.getWebhooks());
        assertEquals("headersColor2", params.getHeadersColor());
        assertEquals("myLanguageField", params.getLanguageCustomField());
        assertEquals(PaperSize.A5, params.getPaperSize());
        assertEquals(Orientation.PORTRAIT, params.getOrientation());
        assertEquals(PdfVariant.PDF_A_3B, params.getPdfVariant());
        assertNull(params.getRenderComments());
        assertFalse(params.isIncludeUnreferencedComments());
        assertFalse(params.isFitToPage());
        assertFalse(params.isWatermark());
        assertFalse(params.isMarkReferencedWorkitems());
        assertFalse(params.isCutEmptyChapters());
        assertFalse(params.isCutEmptyWIAttributes());
        assertFalse(params.isCutLocalUrls());
        assertFalse(params.isFollowHTMLPresentationalHints());
        assertEquals(List.of("meta3", "meta4"), params.getMetadataFields());
        assertEquals("numberedListStyle2", params.getNumberedListStyles());
        assertEquals(List.of("3", "4"), params.getChapters());
        assertEquals("language2", params.getLanguage());
        assertEquals(List.of("role3", "role4"), params.getLinkedWorkitemRoles());
        assertEquals(LinkRoleDirection.DIRECT, params.getLinkRoleDirection());
        assertEquals("attachmentFilter2", params.getAttachmentsFilter());
        assertEquals("testcaseFieldId2", params.getTestcaseFieldId());
        assertFalse(params.isEmbedAttachments());
    }

    @Test
    void overwriteByStylePackageAppliesWorkItemsQueryWhenAbsent() {
        ExportParams params = ExportParams.builder().build();
        StylePackageModel stylePackageModel = StylePackageModel.builder()
                .workItemsQuery("type:requirement")
                .build();

        params.overwriteByStylePackage(stylePackageModel);

        assertNotNull(params.getUrlQueryParameters());
        assertEquals("type:requirement", params.getUrlQueryParameters().get(ExportParams.URL_QUERY_PARAM_QUERY));
    }

    @Test
    void overwriteByStylePackageKeepsExplicitQueryOverStylePackageDefault() {
        Map<String, String> existing = new HashMap<>();
        existing.put(ExportParams.URL_QUERY_PARAM_QUERY, "type:testcase");
        ExportParams params = ExportParams.builder()
                .urlQueryParameters(existing)
                .build();
        StylePackageModel stylePackageModel = StylePackageModel.builder()
                .workItemsQuery("type:requirement")
                .build();

        params.overwriteByStylePackage(stylePackageModel);

        assertEquals("type:testcase", params.getUrlQueryParameters().get(ExportParams.URL_QUERY_PARAM_QUERY));
    }

    @Test
    void overwriteByStylePackageDoesNotChangeCallersMap() {
        Map<String, String> existing = Map.of("id", "testRunId");
        ExportParams params = ExportParams.builder()
                .urlQueryParameters(existing)
                .build();
        StylePackageModel stylePackageModel = StylePackageModel.builder()
                .workItemsQuery("type:requirement")
                .build();

        params.overwriteByStylePackage(stylePackageModel);

        assertEquals(Map.of("id", "testRunId"), existing);
        assertEquals(Map.of("id", "testRunId", ExportParams.URL_QUERY_PARAM_QUERY, "type:requirement"), params.getUrlQueryParameters());
    }

    @Test
    void overwriteByStylePackageWithoutWorkItemsQueryLeavesUrlQueryParametersUntouched() {
        ExportParams params = ExportParams.builder().build();
        StylePackageModel stylePackageModel = StylePackageModel.builder().build();

        params.overwriteByStylePackage(stylePackageModel);

        assertNull(params.getUrlQueryParameters());
    }

    @Test
    void overwriteByStylePackageWithEmptyWorkItemsQueryLeavesUrlQueryParametersUntouched() {
        ExportParams params = ExportParams.builder().build();
        StylePackageModel stylePackageModel = StylePackageModel.builder().workItemsQuery("").build();

        params.overwriteByStylePackage(stylePackageModel);

        assertNull(params.getUrlQueryParameters());
    }

    @Test
    void cutsEmptyWorkItemAttributesUnlessToldOtherwise() {
        // The default the @Schema declares, which @Builder ignored until it was marked @Builder.Default
        assertTrue(ExportParams.builder().build().isCutEmptyWIAttributes());
        assertTrue(new ExportParams().isCutEmptyWIAttributes());
        assertFalse(ExportParams.builder().cutEmptyWIAttributes(false).build().isCutEmptyWIAttributes());
    }
}
