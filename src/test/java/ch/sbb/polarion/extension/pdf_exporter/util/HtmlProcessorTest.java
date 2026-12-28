package ch.sbb.polarion.extension.pdf_exporter.util;

import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.Hyphenation;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.TableAnalyzer;
import ch.sbb.polarion.extension.generic.settings.SettingId;
import ch.sbb.polarion.extension.generic.test_extensions.BundleJarsPrioritizingRunnableMockExtension;
import ch.sbb.polarion.extension.pdf_exporter.configuration.PdfExporterExtensionConfigurationExtension;
import ch.sbb.polarion.extension.pdf_exporter.properties.PdfExporterExtensionConfiguration;
import ch.sbb.polarion.extension.pdf_exporter.TestStringUtils;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ConversionParams;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.DocumentType;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ExportParams;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.Orientation;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.PaperSize;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.localization.Language;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.settings.localization.LocalizationModel;
import ch.sbb.polarion.extension.pdf_exporter.settings.LocalizationSettings;
import ch.sbb.polarion.extension.pdf_exporter.util.html.HtmlLinksHelper;
import lombok.SneakyThrows;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith({MockitoExtension.class, BundleJarsPrioritizingRunnableMockExtension.class, PdfExporterExtensionConfigurationExtension.class})
@SuppressWarnings("ConstantConditions")
class HtmlProcessorTest {

    /** The width and the height of a portrait A4 page, which a work item is laid out on. */
    private static final int A4_WIDTH = PaperSizeUtils.getMaxWidth(ConversionParams.builder().build());
    private static final int A4_HEIGHT = PaperSizeUtils.getMaxHeight(ConversionParams.builder().build());

    @Mock
    private PdfExporterFileResourceProvider fileResourceProvider;
    @Mock
    private LocalizationSettings localizationSettings;
    @Mock
    private HtmlLinksHelper htmlLinksHelper;

    @InjectMocks
    private HtmlProcessor processor;

    @BeforeEach
    void init() {
        Map<String, String> deTranslations = Map.of(
                "draft", "Entwurf",
                "not reviewed", "Nicht überprüft"
        );
        Map<String, String> frTranslations = Map.of(
                "draft", "Projet",
                "not reviewed", "Non revu"
        );
        Map<String, String> itTranslations = Map.of(
                "draft", "Bozza",
                "not reviewed", "Non rivisto"
        );
        LocalizationModel localizationModel = new LocalizationModel(deTranslations, frTranslations, itTranslations);

        lenient().when(localizationSettings.load(anyString(), any(SettingId.class))).thenReturn(localizationModel);
        // by default every resource inlines to itself, so that a test which is not about resources
        // keeps its urls. A url which does not inline is replaced by a placeholder, see inlineBase64Resources.
        lenient().when(fileResourceProvider.getResourceAsBase64String(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void cutLocalUrlsTest() {
        String img = "<img title=\"diagram_123.png\" src=\"data:image/png;BASE64Content\" />";
        String imgInsideA = String.format("<a href=\"http://localhost/polarion/module-attachment/elibrary/some-path\">%s</a>", img);
        Document document = JSoupUtils.parseHtml(imgInsideA);
        processor.cutLocalUrls(document);
        assertEquals(img, document.body().html());

        String span = "<span id=\"PLANID_Version_1_0\" title=\"Version 1.0 (Version_1_0) (2017-03-31)\" class=\"polarion-Plan\">Version 1.0<span> (2017-03-31)</span></span>";
        String spanInsideA = String.format("<a href=\"http://localhost/polarion/#/project/elibrary/another-path\">%s</a>", span);
        document = JSoupUtils.parseHtml(spanInsideA);
        processor.cutLocalUrls(document);
        assertEquals(span, document.body().html());
    }

    @Test
    void richTextCommentStaysInsideCommentTest() {
        String commentText = CommentTextRenderer.toInlineHtml("<p>First</p><ol><li>111</li><li>222</li></ol><ul><li>aaaa</li></ul>");
        String initialHtml = "<p>[span class=comment level-0][span class=meta][span class=date]2026-10-13 09:27[/span][span class=details][span class=author]System Administrator[/span][/span][/span]"
                + "[span class=text]" + commentText + "[/span][/span] Advanced:</p><p>Next</p>";

        Document document = JSoupUtils.parseHtml(processor.processComments(initialHtml));

        Elements paragraphs = document.body().children();
        assertEquals(2, paragraphs.size());
        assertEquals("p", paragraphs.get(0).normalName());
        Element text = paragraphs.get(0).selectFirst("span.comment span.text");
        assertNotNull(text);
        assertEquals(List.of("First", "1. 111", "2. 222", "• aaaa"), text.textNodes().stream().map(textNode -> textNode.text().strip()).toList());
        assertEquals(3, text.select("br").size());
        assertEquals("Advanced:", paragraphs.get(0).ownText());
        assertEquals("Next", paragraphs.get(1).text());
    }

    @Test
    @SneakyThrows
    void cutLocalUrlsWithRolesFilteringTest() {
        when(localizationSettings.load(any(), any(SettingId.class))).thenReturn(new LocalizationModel(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap()));

        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/cutLocalUrlsWithRolesFilteringBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/cutLocalUrlsWithRolesFilteringAfterProcessing.html")) {

            ExportParams exportParams = getExportParams();
            exportParams.setCutLocalUrls(true);

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            List<String> selectedRoles = Arrays.asList("has parent", "is parent of", "depends on", "blocks", "verifies", "is verified by");
            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.processHtmlForPDF(invalidHtml, exportParams, selectedRoles);
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void rewritePolarionUrlsTest() {
        String anchor = "<a id=\"work-item-anchor-testProject/12345\"></a>";
        String link = "<a href=\"http://localhost/polarion/#/project/testProject/workitem?id=12345\">Work Item 12345</a>";
        String htmlWithAnchor = anchor + link;
        String expected = anchor + "<a href=\"#work-item-anchor-testProject/12345\">Work Item 12345</a>";

        Document document = JSoupUtils.parseHtml(htmlWithAnchor);
        processor.rewritePolarionUrls(document);
        assertEquals(expected, document.body().html());

        String wikiLink = "<a href=\"http://localhost/polarion/#/project/testProject/wiki/Specification/LinkedWorkItems?selection=12345\">Work Item 12345</a>";
        String htmlWithWikiAnchor = anchor + wikiLink;
        document = JSoupUtils.parseHtml(htmlWithWikiAnchor);
        processor.rewritePolarionUrls(document);
        assertEquals(expected, document.body().html());

        document = JSoupUtils.parseHtml(link);
        processor.rewritePolarionUrls(document);
        assertEquals(link, document.body().html());

        link = "<a href=\"http://localhost/polarion/#/project/testProject\">Work Item 12345</a>";
        document = JSoupUtils.parseHtml(link);
        assertEquals(link, document.body().html());

        link = "<a href=\"http://localhost/polarion/testProject\">Work Item 12345</a>";
        document = JSoupUtils.parseHtml(link);
        assertEquals(link, document.body().html());
    }

    private static Stream<Arguments> providePageBreakTestCases() {

        ExportParams landscapeExportParams = new ExportParams();
        landscapeExportParams.setFitToPage(true);
        landscapeExportParams.setChapters(List.of());
        landscapeExportParams.setOrientation(Orientation.LANDSCAPE);

        ExportParams specificChaptersExportParams = new ExportParams();
        specificChaptersExportParams.setChapters(List.of("1", "2", "3"));

        ExportParams cutEmptyExportParams = new ExportParams();
        cutEmptyExportParams.setCutEmptyChapters(true);

        return Stream.of(
                Arguments.of("/pageBreaksAfterProcessing.html", new ExportParams(), false),
                Arguments.of("/pageBreaksLandscapeAfterProcessing.html", landscapeExportParams, false),
                Arguments.of("/pageBreaksSpecificChaptersAfterProcessing.html", specificChaptersExportParams, true),
                Arguments.of("/pageBreaksCutEmptyAfterProcessing.html", cutEmptyExportParams, true),
                Arguments.of("/pageBreaksAfterProcessing.html", cutEmptyExportParams, false)
        );
    }

    @ParameterizedTest
    @MethodSource("providePageBreakTestCases")
    @SneakyThrows
    void processPageBreaksTest(String expectedHtmlFilePath, ExportParams exportParams, boolean chaptersCut) {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/pageBreaksBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream(expectedHtmlFilePath)) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.processPageBrakes(invalidHtml, exportParams, PageLayout.NONE, chaptersCut);
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void dropsThePageAPageBreakAtTheEndWouldLeaveEmpty() {
        String html = "<h2>Chapter 1</h2><p>Some content.</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->";

        String processed = processor.processPageBrakes(html, new ExportParams());

        assertFalse(processed.contains("sbb_page_break"), "A break the document ends with leaves nothing to put on a page of its own");
    }

    @ParameterizedTest
    @ValueSource(strings = {"<p><br/></p>", "<p>&nbsp;</p>", "<div><a id=\"anchor\"></a></div>", "<p style=\"border: red\"><br/></p>", "<p style=\"border: 1px\"><br/></p>"})
    void dropsThePageOfWhatShowsNothingAfterTheLastPageBreak(String content) {
        String html = "<h2>Chapter 1</h2><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + content;

        String processed = processor.processPageBrakes(html, new ExportParams());

        assertFalse(processed.contains("sbb_page_break"), "Nothing of the area shows");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<table><tr><td></td></tr></table>",
            "<ul><li><br/></li></ul>",
            "<hr/>",
            "<p><span style=\"background-color: #ffff00\">&nbsp;&nbsp;</span></p>",
            "<div style=\"height: 40px; background-color: yellow\"></div>",
            "<p style=\"border: 1px solid black !important; border-width: 0\"><br/></p>",
            "<p style=\"background-color: transparent; background-color: yellow\"><br/></p>"
    })
    void keepsThePageOfWhatShowsAfterTheLastPageBreak(String content) {
        String html = "<h2>Chapter 1</h2><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + content;

        String processed = processor.processPageBrakes(html, new ExportParams());

        assertTrue(processed.contains("sbb_page_break"), "What shows is the user's, not an empty page");
    }

    @Test
    void keepsAnAreaOfAnEmptyTableWhenAChapterIsCut() {
        String html = "<h2>Chapter 1</h2><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><table><tr><td></td></tr></table><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><p><br/></p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><h2>Chapter 2</h2>";

        String processed = processor.processPageBrakes(html, new ExportParams(), PageLayout.NONE, true);

        assertEquals(2, processed.split("sbb_page_break", -1).length - 1, "The area of the table stays, the one of the empty paragraph goes");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<p><br/></p>"})
    void keepsABlankPageInTheMiddleWhenNoChapterIsEmpty(String middleArea) {
        String html = "<h2>Chapter 1</h2><p>Text</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + middleArea + "<!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><hr/>";
        Document document = JSoupUtils.parseHtml(html);

        boolean chaptersCut = processor.cutEmptyChapters(document);
        String processed = processor.processPageBrakes(document.body().html(), new ExportParams(), PageLayout.NONE, chaptersCut);

        assertFalse(chaptersCut, "The only chapter holds text");
        assertEquals(2, processed.split("sbb_page_break", -1).length - 1, "Nothing was cut, so only the last page can go: " + processed);
    }

    @Test
    void givesNoPageToWhatACutEmptyChapterLeaves() {
        String html = "<h2>Chapter 1</h2><p>Text</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><h2>Empty</h2><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><h2>Chapter 2</h2><p>Text</p>";
        Document document = JSoupUtils.parseHtml(html);

        boolean chaptersCut = processor.cutEmptyChapters(document);
        String processed = processor.processPageBrakes(document.body().html(), new ExportParams(), PageLayout.NONE, chaptersCut);

        assertTrue(chaptersCut);
        assertEquals(1, processed.split("sbb_page_break", -1).length - 1, "Only the page of the second chapter follows the first: " + processed);
    }

    @Test
    void givesNoPageToWhatAChapterLeftOutLeaves() {
        String html = "<h1><span><span>1</span></span>Chapter 1</h1><p>Text</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><h1><span><span>2</span></span>Chapter 2</h1><p>Text</p><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><h1><span><span>3</span></span>Chapter 3</h1><p>Text</p>";
        Document document = JSoupUtils.parseHtml(html);

        boolean chaptersCut = processor.cutNotNeededChapters(document, List.of("1", "3"));
        String processed = processor.processPageBrakes(document.body().html(), new ExportParams(), PageLayout.NONE, chaptersCut);

        assertTrue(chaptersCut);
        assertEquals(1, processed.split("sbb_page_break", -1).length - 1, "Only the page of the third chapter follows the first: " + processed);
    }

    @Test
    void tellsThatNoChapterWasLeftOutWhenAllAreSelected() {
        Document document = JSoupUtils.parseHtml("<h1><span><span>1</span></span>Chapter 1</h1><p>Text</p>");

        assertFalse(processor.cutNotNeededChapters(document, List.of("1")));
    }

    @Test
    void keepsAPageWhichAPageBreakLeavesEmptyInTheMiddle() {
        String html = "<h2>Chapter 1</h2><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><h2>Chapter 2</h2>";

        String processed = processor.processPageBrakes(html, new ExportParams());

        assertEquals(2, processed.split("sbb_page_break", -1).length - 1, "A page left empty between two others is one the document asks for");
    }

    @Test
    @SneakyThrows
    void cutEmptyChaptersTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/emptyChaptersBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/emptyChaptersAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.cutEmptyChapters(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void cutEmptyChaptersKeepsAChapterHoldingATable() {
        // The tables of contents, figures and tables are built after the empty chapters are cut, so at this
        // point each is an empty placeholder. Taken for an empty chapter, the heading went and took the
        // table with it: reported in #1072, where a heading above a table made both disappear.
        Document document = JSoupUtils.parseHtml("""
                <h1>Table of contents</h1><pd4ml:toc></pd4ml:toc>
                <h1>Table of figures</h1><div id="polarion_wiki macro name=tof" data-sequence="Figure"></div>
                <h1>Table of tables</h1><div id="polarion_wiki macro name=tof" data-sequence="Table"></div>
                <h1>Truly empty</h1>
                <h1>Chapter</h1>
                <p class="polarion-rte-caption-paragraph"><span class="polarion-rte-caption" data-sequence="Figure">1</span> a figure</p>
                <p class="polarion-rte-caption-paragraph"><span class="polarion-rte-caption" data-sequence="Table">1</span> a table</p>""");

        processor.cutEmptyChapters(document);

        String html = document.body().html();
        assertTrue(html.contains("Table of contents"), html);
        assertTrue(html.contains("Table of figures"), html);
        assertTrue(html.contains("Table of tables"), html);
        assertTrue(html.contains("<pd4ml:toc>"), html);
        assertEquals(2, document.select(JSoupUtils.TOF_PLACEHOLDER_SELECTOR).size(), html);
        // and a chapter which really holds nothing still goes
        assertFalse(html.contains("Truly empty"), html);
    }

    @Test
    void cutEmptyChaptersCutsAChapterWhoseTableStaysEmpty() {
        // A table nothing feeds is an empty list once it is built, and a chapter holding nothing but that
        // was cut before these placeholders were kept at all. It still is.
        Document document = JSoupUtils.parseHtml("""
                <h1>Table of figures</h1><div id="polarion_wiki macro name=tof" data-sequence="Figure"></div>
                <h1>Chapter</h1>
                <p class="polarion-rte-caption-paragraph"><span class="polarion-rte-caption" data-sequence="Table">1</span> a table</p>""");

        processor.cutEmptyChapters(document);

        String html = document.body().html();
        assertFalse(html.contains("Table of figures"), html);
        assertEquals(0, document.select(JSoupUtils.TOF_PLACEHOLDER_SELECTOR).size(), html);
        assertTrue(html.contains("Chapter"), html);
    }

    @Test
    void cutEmptyChaptersCutsAChapterWhoseCaptionsGiveNoEntry() {
        // A caption gives an entry only where it carries a number and a title after it. Without one of those
        // generateTableOfFigures leaves it out, so the table it feeds stays empty.
        Document document = JSoupUtils.parseHtml("""
                <h1>Table of figures</h1><div id="polarion_wiki macro name=tof" data-sequence="Figure"></div>
                <h1>Chapter</h1>
                <p class="polarion-rte-caption-paragraph"><span class="polarion-rte-caption" data-sequence="Figure">1</span></p>""");

        processor.cutEmptyChapters(document);

        String html = document.body().html();
        assertFalse(html.contains("Table of figures"), html);
        assertEquals(0, document.select(JSoupUtils.TOF_PLACEHOLDER_SELECTOR).size(), html);
    }

    @Test
    void cutEmptyChaptersReadsTheDefaultLevelsWhereTheTableOfContentsNamesNoneItCanRead() {
        // The levels come from the document and may carry anything. Such a value leaves the table on h1-h6,
        // the levels it lists where its placeholder names none - the export is not worth failing over it.
        Document document = JSoupUtils.parseHtml("""
                <h1>Table of contents</h1><pd4ml:toc tocInit="none"></pd4ml:toc>
                <h1>Chapter</h1><p>text</p>""");

        processor.cutEmptyChapters(document);

        String html = document.body().html();
        assertTrue(html.contains("Table of contents"), html);
    }

    @Test
    void cutEmptyChaptersCutsAChapterWhoseTableOfContentsListsNoLevel() {
        // A table of contents lists the heading levels of its own placeholder. This one lists h3 and deeper,
        // and the document has none, so its table stays empty and its chapter goes.
        Document document = JSoupUtils.parseHtml("""
                <h1>Table of contents</h1><pd4ml:toc tocInit="3" tocMax="6"></pd4ml:toc>
                <h1>Chapter</h1><p>text</p>""");

        processor.cutEmptyChapters(document);

        String html = document.body().html();
        assertFalse(html.contains("Table of contents"), html);
        assertTrue(html.contains("Chapter"), html);
    }

    @Test
    @SneakyThrows
    void cutEmptyWIAttributesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/emptyWIAttributesBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/emptyWIAttributesAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.cutEmptyWIAttributes(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void cutEmptyWIAttributesKeepsAnAttributeHoldingOnlyAPicture() {
        // As Polarion renders a rich text field which is empty, and one which holds only a picture (#1158)
        Document document = JSoupUtils.parseHtml("""
                <table class="polarion-dle-workitem-fields-end-table">
                <tr><td class="polarion-dle-workitem-fields-end-table-label">Empty</td><td class="polarion-dle-workitem-fields-end-table-value"></td></tr>
                <tr><td class="polarion-dle-workitem-fields-end-table-label">Picture</td><td class="polarion-dle-workitem-fields-end-table-value"><a href="picture.png"><img src="picture.png"/></a><br/>\u200b\u200b</td></tr>
                </table>""");

        processor.cutEmptyWIAttributes(document);

        String html = document.body().html();
        assertFalse(html.contains("Empty"), html);
        assertTrue(html.contains("Picture"), html);
        assertEquals(1, document.select("img").size(), html);
    }

    @Test
    void pageBreakCommentsTest() {
        assertTrue(processor.isPageBreakComment(new Comment("PAGE_BREAK")));
        assertTrue(processor.isPageBreakComment(new Comment("LANDSCAPE_ABOVE")));
        assertTrue(processor.isPageBreakComment(new Comment("PORTRAIT_ABOVE")));
        assertTrue(processor.isPageBreakComment(new Comment("ROTATE_BELOW")));
        assertTrue(processor.isPageBreakComment(new Comment("RESET_BELOW")));
        assertTrue(processor.isPageBreakComment(new Comment("BREAK_BELOW")));
        assertFalse(processor.isPageBreakComment(new Comment("pre PAGE_BREAK")));
    }

    @Test
    @SneakyThrows
    void properTableHeadsTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/invalidTableHeads.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/validTableHeads.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.fixTableHeads(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void adjustCellWidthTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/cellWidthBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/cellWidthAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.adjustCellWidth(document, ExportParams.builder().fitToPage(false).build());
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void adjustCellWidthFitToPageTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/cellWidthBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/cellWidthFitToPageAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.adjustCellWidth(document, new ExportParams());
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void cutNotNeededChaptersTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/notNeededChaptersBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/notNeededChaptersAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.cutNotNeededChapters(document, List.of("3", "4", "7"));
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void adjustImageAlignmentTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/imageAlignmentBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/imageAlignmentAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.adjustImageAlignment(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void localizeEnumsTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/localizeEnumsBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/localizeEnumsAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.localizeEnums(document, getExportParams());
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void localizeEnumsPreservesIconForUncommonTextNodeShapesTest() {
        Map<String, String> deTranslations = new HashMap<>();
        deTranslations.put("draft", "Entwurf");
        deTranslations.put("", "Empty"); // matches an enum option that has no visible label
        when(localizationSettings.load(anyString(), any(SettingId.class)))
                .thenReturn(new LocalizationModel(deTranslations, Map.of(), Map.of()));

        // Label split into several text nodes around the icon: the localized value replaces the
        // first non-blank node and the trailing label node is removed, while the icon is kept.
        Document splitLabel = JSoupUtils.parseHtml("<span class=\"polarion-JSEnumOption\">dr<img src=\"/icon.gif\"/>aft</span>");
        processor.localizeEnums(splitLabel, getExportParams());
        Element splitSpan = splitLabel.selectFirst("span.polarion-JSEnumOption");
        assertEquals(1, splitSpan.select("img").size());
        assertEquals("Entwurf", splitSpan.text());
        assertEquals(1, splitSpan.textNodes().size());

        // Enum option that only carries an icon (no visible label): the localized value is
        // appended after the icon instead of being dropped.
        Document iconOnly = JSoupUtils.parseHtml("<span class=\"polarion-JSEnumOption\"><img src=\"/icon.gif\"/></span>");
        processor.localizeEnums(iconOnly, getExportParams());
        Element iconSpan = iconOnly.selectFirst("span.polarion-JSEnumOption");
        assertEquals(1, iconSpan.select("img").size());
        assertEquals("Empty", iconSpan.text());
        assertEquals("img", iconSpan.child(0).nodeName());
    }

    @Test
    @SneakyThrows
    void selectLinkedWorkItemTypesTableTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsTableBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsTableAfterProcessing.html")) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            ExportParams exportParams = getExportParams();
            exportParams.setLinkedWorkitemRoles(List.of("has parent"));

            List<String> selectedRoleEnumValues = Arrays.asList("has parent", "is parent of");

            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.processHtmlForPDF(invalidHtml, exportParams, selectedRoleEnumValues);
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void selectLinkedWorkItemTypesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsAfterProcessing.html")) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            ExportParams exportParams = getExportParams();
            exportParams.setLinkedWorkitemRoles(List.of("has parent"));

            List<String> selectedRoleEnumValues = Arrays.asList("has parent", "is parent of");

            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.processHtmlForPDF(invalidHtml, exportParams, selectedRoleEnumValues);
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void keepsAStyleElementWhichComesBeforeTheContent() {
        String html = processor.processHtmlForPDF("<style>.red { color: red; }</style><p class=\"red\">Text</p>", getExportParams(), List.of());

        Element body = Jsoup.parseBodyFragment(html).body();
        assertEquals("style", body.child(0).tagName(), html);
        assertTrue(body.child(0).data().contains(".red { color: red; }"), html);
        assertEquals("p", body.child(1).tagName(), html);
    }

    @Test
    void keepsAStylesheetLinkWhichComesBeforeTheContent() {
        String html = processor.processHtmlForPDF("<link rel=\"stylesheet\" href=\"red.css\"><p class=\"red\">Text</p>", getExportParams(), List.of());

        Element body = Jsoup.parseBodyFragment(html).body();
        assertEquals("link", body.child(0).tagName(), html);
        assertEquals("red.css", body.child(0).attr("href"), html);
        assertEquals("p", body.child(1).tagName(), html);
    }

    @Test
    void keepsAStyleElementWhichComesBeforeTheContentOfAnAreaFittedToItsPage() {
        String html = processor.adjustContentToFitPage("<style>.red { color: red; }</style><p class=\"red\">Text</p>", ConversionParams.builder().build());

        Element body = Jsoup.parseBodyFragment(html).body();
        assertEquals("style", body.child(0).tagName(), html);
        assertEquals("p", body.child(1).tagName(), html);
    }

    @Test
    void extractSuspectElementTest() {
        Element suspectIcon = Jsoup.parseBodyFragment("<span><img src=\"/polarion/ria/images/suspect.gif\"/></span>").body().firstElementChild();
        Element linkedWorkItem = Jsoup.parseBodyFragment("<span><a class=\"polarion-Hyperlink\"><img src=\"type.gif\"/>EL-1</a></span>").body().firstElementChild();
        Element withoutIcon = Jsoup.parseBodyFragment("<span>no icon here</span>").body().firstElementChild();

        assertEquals(suspectIcon, processor.extractSuspectElement(suspectIcon));
        // The linked WorkItem element also holds an image, only the absence of a hyperlink tells them apart
        assertNull(processor.extractSuspectElement(linkedWorkItem));
        assertNull(processor.extractSuspectElement(withoutIcon));
        assertNull(processor.extractSuspectElement(new TextNode(" : ")));
        assertNull(processor.extractSuspectElement(null));
    }

    @Test
    @SneakyThrows
    void suspectLinkedWorkItemTypesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsWithSuspectBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/linkedWorkItemsWithSuspectAfterProcessing.html")) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            ExportParams exportParams = getExportParams();
            exportParams.setLinkedWorkitemRoles(List.of("has parent"));

            List<String> selectedRoleEnumValues = Arrays.asList("has parent", "is parent of");

            // A suspect link renders an extra icon between the colon and the linked WorkItem. It must neither stop
            // the filtering of the remaining links nor stay behind when its own link is filtered out.
            String fixedHtml = processor.processHtmlForPDF(invalidHtml, exportParams, selectedRoleEnumValues);
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void malformedLinkedWorkItemTypesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/malformedLinkedWorkItemsBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/malformedLinkedWorkItemsAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            List<String> selectedRoleEnumValues = Arrays.asList("has parent", "is parent of");

            processor.filterNonTabularLinkedWorkItems(document, selectedRoleEnumValues);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void keepsAWorkItemWithoutTablesOnOnePageAsNoPageBreakAsks() {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><div class=\"polarion-dle-workitem-basic-0\">Some content</div></td></tr></table>");

        processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT);

        assertTrue(document.select("table").isEmpty(), "The wrapper is gone");
        Element block = document.body().child(0);
        assertEquals("div", block.tagName());
        assertEquals("break-inside: avoid;", block.attr("style"));
        assertEquals("Some content", block.text());
    }

    @Test
    void keepsAWorkItemWithATableWhichFitsAPageOnOnePage() {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><div class=\"polarion-dle-workitem-basic-0\">Some content</div>"
                + "<table><tr><td>Cell</td></tr></table></td></tr></table>");

        processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT);

        Element block = document.body().child(0);
        assertEquals("div", block.tagName(), "The work item fits a page, so a block keeps it there, its table and all");
        assertEquals("break-inside: avoid;", block.attr("style"));
        assertEquals(1, block.select("table").size(), "The table of the work item stays in it");
    }

    @Test
    void unwrapsAWorkItemWithATableAndAnImageTheMeasureCannotSize() {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><div class=\"polarion-dle-workitem-basic-0\">Some content</div>"
                + "<img src=\"/polarion/wiki/diagram.png\"/><table><tr><td>Cell</td></tr></table></td></tr></table>");

        processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT);

        assertTrue(document.select("div[style*=break-inside]").isEmpty(), "Its image is not loaded yet, so nothing says the work item fits a page");
        assertEquals(1, document.select("table").size(), "Only the table of the work item is left");
    }

    /** A page break turns the area of the work item, and the work item is measured on that landscape page, its width and its height. */
    @ParameterizedTest
    @CsvSource({"200, true", "300, false"})
    void measuresAWorkItemOnThePageOfItsArea(int words, boolean keptWhole) {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><p>" + "A word of text. ".repeat(words) + "</p>"
                + "<table><tr><td>Cell</td></tr></table></td></tr></table><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><p>A portrait page</p>");

        processor.removePageBreakAvoids(document, ConversionParams.builder().paperSize(PaperSize.A4).orientation(Orientation.PORTRAIT).build());

        assertEquals(keptWhole, !document.select("div[style*=break-inside]").isEmpty(),
                "The work item is kept whole where it fits the landscape page of its area, laid out at the width of that page");
    }

    /** A page break which names a paper size puts the area above it on a page of that size, where more of a work item fits. */
    @Test
    void measuresAWorkItemOnThePaperSizeOfItsArea() {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><p>" + "A word of text. ".repeat(300) + "</p>"
                + "<table><tr><td>Cell</td></tr></table></td></tr></table><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A3--><p>A portrait page</p>");

        processor.removePageBreakAvoids(document, ConversionParams.builder().paperSize(PaperSize.A4).orientation(Orientation.PORTRAIT).build());

        assertFalse(document.select("div[style*=break-inside]").isEmpty(), "What does not fit a landscape A4 page fits a landscape A3 one");
    }

    @Test
    void unwrapsAWorkItemWithATableTallerThanAPageSoThatItsTableCanRunAcrossPages() {
        Document document = JSoupUtils.parseHtml("<table style=\"page-break-inside:avoid;\"><tr><td><div class=\"polarion-dle-workitem-basic-0\">Some content</div>"
                + "<table>" + "<tr><td>Cell</td></tr>".repeat(100) + "</table></td></tr></table>");

        processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT);

        assertEquals(1, document.select("table").size(), "Only the table of the work item is left");
        assertTrue(document.select("div[style*=break-inside]").isEmpty(), "Nothing keeps the work item whole");
        assertTrue(document.selectFirst("tr").attr("style").contains("break-inside:avoid"), "Its rows are kept whole instead");
    }

    @Test
    @SneakyThrows
    void removePageBreakAvoidsTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/withPageBreakAvoids.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/withoutPageBreakAvoids.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            // A page no work item fits, so that each one with a table of its own is unwrapped
            processor.removePageBreakAvoids(document, A4_WIDTH, 0);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void removePageBreakAvoidsDoesNotFailOnSpecialCssCharacters() {
        // CSSReaderDeclarationList with default ThrowingCSSParseErrorHandler throws IllegalStateException
        // on certain CSS values containing '%' character
        String html = "<table style=\"page-break-inside:avoid; width:50%\"><tr><td>Content</td></tr></table>"
                + "<table style=\"page-break-inside:avoid; background: url('data:image/svg+xml,%3Csvg%3E')\"><tr><td>Content</td></tr></table>"
                + "<table style=\"width: 100%\"><tr><td>Normal table</td></tr></table>";
        Document document = JSoupUtils.parseHtml(html);

        assertDoesNotThrow(() -> processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT));
    }

    @Test
    void removePageBreakAvoidsKeepsBreaksDeclaredOnRows() {
        String html = "<table style=\"page-break-inside:avoid\"><tbody>"
                + "<tr><td>Plain</td></tr>"
                + "<tr style=\"break-after:page\"><td>Forced after</td></tr>"
                + "<tr style=\"page-break-before:always\"><td>Legacy forced before</td></tr>"
                + "</tbody></table>";
        Document document = JSoupUtils.parseHtml(html);

        processor.removePageBreakAvoids(document, A4_WIDTH, A4_HEIGHT);

        // The serializer puts line breaks between declarations
        List<String> rowStyles = document.select("tr").eachAttr("style").stream().map(style -> style.replaceAll("\\s", "")).toList();
        assertEquals(List.of(
                "break-inside:avoid;break-before:auto;break-after:auto;",
                "break-after:page;break-inside:avoid;break-before:auto;",
                "page-break-before:always;break-inside:avoid;break-after:auto;"
        ), rowStyles);
    }

    @Test
    @SneakyThrows
    void fixNumberedListsTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/invalidNumberedLists.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/validNumberedLists.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.fixNestedLists(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void nothingToReplaceTest() {
        String html = "<div></div>";
        String result = processor.replaceResourcesAsBase64Encoded(html);
        assertEquals("<div></div>", result);
    }

    @Test
    @SneakyThrows
    void replaceImagesAsBase64EncodedTest() {
        String html = "<div><img id=\"image\" src=\"http://localhost/some-path/img.png\"/></div>";
        when(fileResourceProvider.getResourceAsBase64String(any())).thenReturn("base64Data");
        String result = processor.replaceResourcesAsBase64Encoded(html);
        assertEquals("<div><img id=\"image\" src=\"base64Data\"/></div>", result);
    }

    @Test
    @SneakyThrows
    void replaceForbiddenImageWithPlaceholderTest() {
        String url = "http://169.254.169.254/latest/meta-data/";
        String html = "<div><img id=\"image\" src=\"" + url + "\"/></div>";
        when(fileResourceProvider.isForbidden(url)).thenReturn(true);
        String result = processor.replaceResourcesAsBase64Encoded(html);
        assertEquals("<div><img id=\"image\" src=\"" + MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER + "\"/></div>", result);
    }

    @Test
    @SneakyThrows
    void replaceNotInlinedAbsoluteUrlWithPlaceholderTest() {
        // the resolver refused the resource, for instance by its content type: the url must not survive
        String html = "<div><img id=\"image\" src=\"http://example.com/img.png\"/></div>";
        when(fileResourceProvider.getResourceAsBase64String(any())).thenReturn(null);
        String result = processor.replaceResourcesAsBase64Encoded(html);
        assertEquals("<div><img id=\"image\" src=\"" + MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER + "\"/></div>", result);
    }

    @Test
    @SneakyThrows
    void keepNotInlinedRelativeUrlsTest() {
        // a relative url and an SVG fragment cannot be loaded by WeasyPrint, leave them alone
        String html = "<div style=\"fill: url(#gradient)\"><img id=\"image\" src=\"images/local.png\"/></div>";
        when(fileResourceProvider.getResourceAsBase64String(any())).thenReturn(null);
        assertEquals(html, processor.replaceResourcesAsBase64Encoded(html));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "@import \"URL\";",
            "@import \"URL\" screen and (min-width:1px);",   // a media condition must not save the at-rule
            "@import url(\"URL\") print;",                    // the url() form goes as a whole too
            "@import/*sneaky*/\"URL\";",                      // CSS allows a comment between the at-keyword and its target
            "@import\"URL\";",                                // and it allows no separator at all
            "@import url(/*sneaky*/\"URL\");",                 // a comment inside url() too
            "@import url( \"URL\" /*sneaky*/ );",
            "@import \"http\\3a //169.254.169.254/latest/meta-data/\";",  // a css escape hides the scheme
            "@import url(/* ) */\"URL\");",                    // a ')' inside a comment used to cut the match
            "@import/* ; */\"URL\";",                          // and a ';' inside one
            "@\\69mport \"URL\";",                              // an escaped at-keyword
            "@\\69mport \\75rl(\"URL\");"                        // an escaped at-keyword and function
    })
    @SneakyThrows
    void dropAbsoluteCssImportTest(String atRule) {
        String html = "<style>" + atRule.replace("URL", "http://169.254.169.254/latest/meta-data/") + " body { color: red; }</style>";

        // either the at-rule goes, or the whole stylesheet does when nothing could read it
        assertFalse(processor.replaceResourcesAsBase64Encoded(html).contains("169.254.169.254"));
    }


    @Test
    @SneakyThrows
    void replaceForbiddenNetworkPathReferenceTest() {
        String html = "<style>body { background: url(//169.254.169.254/latest/meta-data/); }</style>";
        when(fileResourceProvider.isForbidden("//169.254.169.254/latest/meta-data/")).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains(MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER));
    }



    @ParameterizedTest
    @ValueSource(strings = {
            "url(/*sneaky*/\"ADDRESS\")",
            "url(/* ) */\"ADDRESS\")",
            "url(\"ADDRESS\" /*sneaky*/)",
            "\\75rl(\"ADDRESS\")"
    })
    @SneakyThrows
    void keepAForbiddenCssUrlOutOfTheDocumentTest(String value) {
        String address = "http://169.254.169.254/latest/meta-data/";
        String html = "<style>body { background: " + value.replace("ADDRESS", address) + "; }</style>";
        lenient().when(fileResourceProvider.isForbidden(address)).thenReturn(true);

        assertFalse(processor.replaceResourcesAsBase64Encoded(html).contains("169.254.169.254"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "style=\"background: url(ADDRESS)\"",
            "style = \"background: url(ADDRESS)\"",
            "style='background: url(ADDRESS)'",
            "style=background:url(ADDRESS)"
    })
    @SneakyThrows
    void keepAForbiddenUrlOutOfEveryFormOfAStyleAttributeTest(String attribute) {
        String address = "http://169.254.169.254/latest/meta-data/";
        String html = "<div " + attribute.replace("ADDRESS", address) + "></div>";
        lenient().when(fileResourceProvider.isForbidden(address)).thenReturn(true);

        assertFalse(processor.replaceResourcesAsBase64Encoded(html).contains("169.254.169.254"));
    }

    @Test
    @SneakyThrows
    void inlineAnImageWrittenWithWhitespaceAroundItsUrlTest() {
        String url = "//cdn.example/image.png";
        String html = "<div><img src=\" " + url + " \"/></div>";
        when(fileResourceProvider.getResourceAsBase64String(url)).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains("data:image/png;base64,AAAA"));
        assertFalse(result.contains(MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER));
    }

    @Test
    @SneakyThrows
    void inlineARelativeCssUrlTest() {
        // a stylesheet whose urls are all relative is inlined as well, it names no address to check
        String html = "<style>body { background: url(images/logo.png); }</style>";
        when(fileResourceProvider.getResourceAsBase64String("images/logo.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains("url(data:image/png;base64,AAAA)"));
    }

    @Test
    @SneakyThrows
    void keepAStyleAttributeUsableAfterInliningTest() {
        // a quote around the value would end the attribute early, so the data url goes in bare
        String html = "<div style=\"background: url(images/logo.png)\"></div>";
        when(fileResourceProvider.getResourceAsBase64String("images/logo.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertEquals("<div style=\"background: url(data:image/png;base64,AAAA)\"></div>", result);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // pandoc-service loads the src of an image and of a frame, weasyprint-service the src of an
            // image, the data of an object and the src of an embed. The image of an inline svg is
            // rewritten as well, a data url being a valid href there
            "<img src=\"http://169.254.169.254/latest/meta-data/\">",
            "<object data=\"http://169.254.169.254/latest/meta-data/\"></object>",
            "<embed src=\"http://169.254.169.254/latest/meta-data/\">",
            "<iframe src=\"http://169.254.169.254/latest/meta-data/\"></iframe>",
            "<svg><image href=\"http://169.254.169.254/latest/meta-data/\"/></svg>",
            "<svg><image xlink:href=\"http://169.254.169.254/latest/meta-data/\"/></svg>"
    })
    @SneakyThrows
    void blockAnAddressInEveryAttributeAConverterReadsTest(String html) {
        when(fileResourceProvider.isForbidden("http://169.254.169.254/latest/meta-data/")).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains("data:image/png;base64,"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    @SneakyThrows
    void readAUrlAtItsPositionWhateverEndsTheLineBeforeItTest(String lineBreak) {
        // the parser ends a line on a carriage return as well, so the positions it reports are counted
        // that way here too, and a rewrite lands where the url stands and nowhere else
        String html = "<style>a { color: red }" + lineBreak + "b { background: url(images/logo.png) }</style>";
        when(fileResourceProvider.getResourceAsBase64String("images/logo.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertEquals("<style>a { color: red }" + lineBreak + "b { background: url(data:image/png;base64,AAAA) }</style>", result);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // weasyprint-service reads a file url through an import, and a path from the root of the
            // file system goes to the base url of the document, so only the scheme names somewhere else
            "<img src=\"file:///etc/hostname\">",
            "<div style=\"background: url(file:///etc/hostname)\"></div>",
            "<style>a { background: url(file:///etc/hostname) }</style>"
    })
    @SneakyThrows
    void replaceAUrlAConverterWouldReadElsewhereTest(String html) {
        // nothing here can be loaded by the extension, which is exactly why it must not stay
        when(fileResourceProvider.getResourceAsBase64String(anyString())).thenReturn(null);

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("/etc/hostname"));
    }

    @Test
    @SneakyThrows
    void dropAnImportOfAFileUrlTest() {
        // an at-rule is never inlined, so its target is removed whatever the provider would answer
        String result = processor.replaceResourcesAsBase64Encoded(
                "<style>@import \"file:///etc/hostname\"; a { color: red }</style>");

        assertFalse(result.contains("/etc/hostname"));
    }

    @Test
    @SneakyThrows
    void readAUrlOfATabIndentedDeclarationTest() {
        // the parser counts a tab as one column here, so its columns are the offsets of the text
        String html = "<style>a {\n\tbackground: url(images/logo.png);\n}</style>";
        when(fileResourceProvider.getResourceAsBase64String("images/logo.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertEquals("<style>a {\n\tbackground: url(data:image/png;base64,AAAA);\n}</style>", result);
    }

    @Test
    @SneakyThrows
    void askForARenderableImageWithoutItsThumbnailTest() {
        // a thumbnail is what Polarion answers for a document, and an image is wanted at its full size
        when(PdfExporterExtensionConfiguration.getInstance().getRenderableImageExtensions()).thenReturn(Set.of("png"));
        when(fileResourceProvider.getResourceAsBase64String("/polarion/attachment/img.png?revision=2"))
                .thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(
                "<img src=\"/polarion/attachment/img.png?revision=2&thumbnail=true\">");

        assertTrue(result.contains("data:image/png;base64,AAAA"));
    }

    @Test
    @SneakyThrows
    void keepAnApostropheOfAStyleAttributeEscapedTest() {
        // the value is written back as markup, so a quote in it may not end the attribute it sits in
        when(fileResourceProvider.getResourceAsBase64String("/a.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(
                "<img style='background:url(/a.png);font-family:&#39; src=http://169.254.169.254/x &#39;' src='/b.png'>");

        assertFalse(result.contains("' src=http://169.254.169.254/x '"));
        assertTrue(result.contains("data:image/png;base64,AAAA"));
    }

    @Test
    @SneakyThrows
    void blockAnEscapedSchemeOfAForbiddenAddressInAStyleAttributeTest() {
        // the gate resolves the escapes, so the decision which follows it reads the same address
        when(fileResourceProvider.isForbidden(anyString())).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(
                "<div style=\"background: url(http\\3a //169.254.169.254/latest/meta-data/)\"></div>");

        assertFalse(result.contains("169.254.169.254"));
    }

    @Test
    @SneakyThrows
    void blockAnAddressWrittenWithHtmlEntitiesInAnAttributeTest() {
        // the renderer reads an attribute after the html parser resolved its entities, and so does this
        when(fileResourceProvider.isForbidden("http://169.254.169.254/latest/meta-data/")).thenReturn(true);

        String style = processor.replaceResourcesAsBase64Encoded(
                "<div style=\"background: url(&quot;http://169.254.169.254/latest/meta-data/&quot;)\"></div>");
        String image = processor.replaceResourcesAsBase64Encoded(
                "<img src=\"&#104;ttp://169.254.169.254/latest/meta-data/\">");

        assertFalse(style.contains("169.254.169.254"));
        assertFalse(image.contains("169.254.169.254"));
        assertTrue(style.contains("data:image/png;base64,"));
        assertTrue(image.contains("data:image/png;base64,"));
    }

    @Test
    @SneakyThrows
    void blockAnEscapedSchemeOfAForbiddenAddressTest() {
        // the parser resolves the escape, so the policy is asked about the address the renderer would read
        String html = "<style>a { background: url(\"http\\3a //169.254.169.254/latest/meta-data/\") }</style>";
        when(fileResourceProvider.isForbidden("http://169.254.169.254/latest/meta-data/")).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains("data:image/png;base64,"));
    }

    @Test
    @SneakyThrows
    void keepAStylesheetHoldingAnUnencodedSvgDataUrlTest() {
        // the payload of such a data url carries quotes and the namespace of SVG, neither is an address
        String html = "<style>body { background: url(\"data:image/svg+xml,<svg xmlns='http://www.w3.org/2000/svg'/>\"); color: red; }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains("color"));
    }

    /**
     * @return a stylesheet naming an address nothing accounts for, what of it may not survive the export, and
     * whether the address can be replaced where it stands. One written in escapes cannot: the text it is
     * written with is not the address it means, so all of the stylesheet goes, as it did before this pass
     */
    static Stream<Arguments> stylesheetsNamingAnAddressNothingAccountsFor() {
        return Stream.of(
                // a data url token which no url() holds must not hide what stands after it
                Arguments.of("a { --x: data: } @\\69mport \"http://169.254.169.254/latest/meta-data/\";",
                        "169.254.169.254", false),
                // an import inside a media rule is dropped by the parser, and the renderer would read it
                Arguments.of("@media print { @import url(http://169.254.169.254/latest/meta-data/); }",
                        "169.254.169.254", true),
                // the same characters read as a string in one rule, and read by nothing in the next: the
                // string fetches nothing and stays, the at-rule which was read by nothing does not
                Arguments.of("a { content: \"http://169.254.169.254/\" } @\\69mport \"http://169.254.169.254/\";",
                        "mport \"http://169.254.169.254/\"", false)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // an unbalanced quote makes the parser refuse the whole text, and the renderer still reads it
            "@page { background: url('http://169.254.169.254/x.png) } .marker { color: red }",
            // a url the parser reads as no url of its own used to take every style of the export with it
            ".first { background: url(http://169.254.169.254/x.png?a=(b)) } .marker { color: red }"
    })
    @SneakyThrows
    void keepTheDeclarationsOfAStylesheetWhoseUrlCannotBeReadTest(String css) {
        String result = processor.replaceResourcesAsBase64Encoded("<style>" + css + "</style>");

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains("about:invalid"));
        assertTrue(result.contains(".marker { color: red }"));
    }

    @Test
    @SneakyThrows
    void readAUrlOfAStylesheetStartingWithAByteOrderMarkTest() {
        // the parser reads no byte order mark, so its columns count from the character after it
        String html = "<style>\uFEFFa { background: url(images/logo.png); }</style>";
        when(fileResourceProvider.getResourceAsBase64String("images/logo.png")).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains("url(data:image/png;base64,AAAA)"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // the '//' of a base64 payload reads as a network path reference to a scan which knows no better
            "url('data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAA//8AAAABCAYAAAAfFcSJ')",
            // and the namespace of an inline svg is an address by every measure but the one that counts
            "url(\"data:image/svg+xml,<svg xmlns='http://www.w3.org/2000/svg'/>\")",
            // and a value may carry one with neither quotes nor a url term around it, where the payload
            // stands behind a ',' and carries whatever it carries, an '@' and an address of its own included
            "data:text/plain,written-by:user@host,see-http://www.w3.org/2000/svg"
    })
    @SneakyThrows
    void keepADataUrlNothingAccountedForTest(String dataUrl) {
        // a data url carries its own content and fetches nothing, and the separators of a css value are the
        // very characters it is built of: reading an address out of what it carries would cut the resource in
        // half. The nested braces are what leaves the declaration unaccounted for, which is where that happens
        String html = "<style>a { { { background: " + dataUrl + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains(dataUrl));
        assertFalse(result.contains("about:invalid"));
        // and the stylesheet is not dropped over what its own resource carries either
        assertTrue(result.contains(".marker { color: red }"));
    }

    /**
     * @return a stylesheet where a data url stands next to something the walk over it could take for the
     * structure around it, and what of the stylesheet may not survive the export. Every row is text which
     * nothing accounts for, where the walk is what decides how far a data url reaches: read one character
     * differently from the way css reads it and the walk steps over an address instead of replacing it
     */
    static Stream<Arguments> stylesheetsWhereADataUrlStandsNextToSomethingElse() {
        return Stream.of(
                // css reads a backslash escape as a character of an ident, so an escaped quote opens no string
                Arguments.of("a { content: \\\" data:text/plain,z ; background: url(http://169.254.169.254/x.png) \" }",
                        "169.254.169.254"),
                // the quote in front of this one closed a value, it opened none
                Arguments.of("a { { { content: \"x\" data:text/plain,y; background: url(http://169.254.169.254/x.png) } } }",
                        "169.254.169.254"),
                // a bare data url ends where css ends the declaration it stands in, so the import behind the
                // ';' is read by this pass rather than stepped over with the value in front of it
                Arguments.of("@page { background: url('http://h/x.png) } a{--x:data:text/plain;@import\"theme.css\"}",
                        "@import")
        );
    }

    @ParameterizedTest
    @MethodSource("stylesheetsWhereADataUrlStandsNextToSomethingElse")
    @SneakyThrows
    void readADataUrlAsFarAsCssReadsItTest(String css, String mustNotSurvive) {
        String result = processor.replaceResourcesAsBase64Encoded("<style>" + css + "</style>");

        assertFalse(result.contains(mustNotSurvive));
    }

    @Test
    @SneakyThrows
    void dropAStylesheetWhoseEscapedImportCannotBePlacedTest() {
        // an at-rule is never embedded, so a relative import is read by the conversion service from its own
        // base. Written in escapes it names no place in the text to replace, which leaves dropping it
        String html = "<style>@\\69mport \"theme.css\"; .marker { color: red } @media (min-width: 0) {</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("theme.css"));
        assertFalse(result.contains(".marker"));
    }

    @Test
    @SneakyThrows
    void nameTheStylesheetRatherThanQuoteItWhenAllOfItIsDroppedTest() {
        // the url of a blocked resource is read as an address by the header which reports it
        ExportContext.clear();
        String html = "<style>@\\69mport \"theme.css\"; a { color: red } @media (min-width: 0) {</style>";

        processor.replaceResourcesAsBase64Encoded(html);

        assertEquals(List.of("<inline stylesheet>"),
                ExportContext.getBlockedResources().stream().map(ExportContext.BlockedResource::url).toList());
        assertTrue(ExportContext.getBlockedResources().get(0).reason().contains("it begins with"));
        ExportContext.clear();
    }

    @Test
    @SneakyThrows
    void readAHexEscapeClosedByACarriageReturnAndLineFeedTest() {
        // css closes the digits of an escape with one whitespace, and the two characters of a line break are
        // one: reading the return alone leaves the feed to end the term in the middle of the resource
        String dataUrl = "url(data:text/plain,a\\20\r\nb//c)";
        String html = "<style>a { { { background: " + dataUrl + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains(dataUrl), result);
        assertFalse(result.contains("about:invalid"));
    }

    @Test
    @SneakyThrows
    void readOnlyAnAsciiDigitAsADigitOfAnEscapeTest() {
        // css writes an escape with ascii hex digits and no other, so a digit of another script escapes
        // itself: read as a digit it would eat the space which ends the term and the address behind it
        String html = "<style>a { { { background: url(data:text/plain,x\\\u0663 http://169.254.169.254/x.png)"
                + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"), result);
    }

    @Test
    @SneakyThrows
    void readAHexEscapeOfAUrlTermToItsEndTest() {
        // a hex escape is a backslash, up to six hex digits and the one space which closes them: reading two
        // characters of it leaves the digits as text and ends the term at that space
        String dataUrl = "url(data:text/plain,a\\20 b//c)";
        String html = "<style>a { { { background: " + dataUrl + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains(dataUrl), result);
        assertFalse(result.contains("about:invalid"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // css keeps an escaped space inside a url token, so the payload behind it belongs to the resource
            "url(data:image/svg+xml,<svg\\ xmlns='http://www.w3.org/2000/svg'/>)",
            // a hex escape is a backslash, up to six hex digits and the one space which closes them
            "url(data:text/plain,a\\20 b//c)",
            // and the two characters of a line break are that one whitespace, not two
            "url(data:text/plain,a\\20\r\nb//c)"
    })
    @SneakyThrows
    void readAUrlTermToTheEndCssGivesItTest(String dataUrl) {
        // every one of these ends the term where css ends it, which is behind the payload: ending it earlier
        // would leave what the resource carries to be read as a stylesheet of its own
        String html = "<style>a { { { background: " + dataUrl + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains(dataUrl), result);
        assertFalse(result.contains("about:invalid"));
    }

    @Test
    @SneakyThrows
    void readADataUrlOfATermWhichIsNeverClosedAsBareTest() {
        // the term around it is never closed, so reading the data url to the end of the text would step over
        // the address behind it and hand it to the conversion service as it stands
        String html = "<style>a { { { background: url(data:text/plain,x ; background: url(http://169.254.169.254/x.png)"
                + " } } } .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains(".marker { color: red }"));
    }

    @Test
    @SneakyThrows
    void readAnAddressBehindACharacterWhichLowercasesIntoTwoTest() {
        // 'I' with a dot above lowercases into two characters, so a text lowercased as a whole is no longer
        // as long as the stylesheet it was read from, and every position past it names the wrong character
        String html = "<style>a { { { content: \"\u0130stanbul\"; background: url(http://169.254.169.254/x.png) } } }"
                + " .marker { color: red }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        // the address is replaced where it stands, not one character beside it
        assertTrue(result.contains("url(about:invalid)"), result);
        assertTrue(result.contains(".marker { color: red }"));
    }

    @Test
    @SneakyThrows
    void nameTheResourcesWhichWereNotEmbeddedTest() {
        ExportContext.clear();
        when(fileResourceProvider.isForbidden("http://169.254.169.254/x.png")).thenReturn(true);

        processor.replaceResourcesAsBase64Encoded("<style>a { background: url(http://169.254.169.254/x.png) }</style>");

        assertEquals(List.of("http://169.254.169.254/x.png"),
                ExportContext.getBlockedResources().stream().map(ExportContext.BlockedResource::url).toList());
        ExportContext.clear();
    }

    @ParameterizedTest
    @MethodSource("stylesheetsNamingAnAddressNothingAccountsFor")
    @SneakyThrows
    void neutralizeAnAddressNothingAccountedForTest(String css, String mustNotSurvive, boolean replaceable) {
        String result = processor.replaceResourcesAsBase64Encoded("<style>" + css + "</style>");

        assertFalse(result.contains(mustNotSurvive));
        // where the address can be replaced the stylesheet stays: dropping it takes away every style with it
        assertEquals(replaceable, result.contains("about:invalid"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a[href^=\"https://example.com\"] { color: red; }",          // an address in a selector fetches nothing
            "@namespace url(http://www.w3.org/1999/xhtml); a { color: red; }", // nor one in an at-rule prelude
            "a { content: \"https://example.com\"; color: red; }",         // nor one in a string value
            // nor one in a selector nested in a grouping at-rule, the print-stylesheet idiom
            "@media print { a[href^=\"https://example.com\"]::after { color: red; } }",
            // nor one in the prelude of an at-rule nested in another one
            "@media print { @supports (background: url(\"https://example.com/x.png\")) { a { color: red; } } }"
    })
    @SneakyThrows
    void keepAStylesheetWhoseAddressIsNotAResourceTest(String css) {
        String html = "<style>" + css + "</style>";

        assertTrue(processor.replaceResourcesAsBase64Encoded(html).contains("color"));
    }

    @Test
    @SneakyThrows
    void keepTextWhichOnlyLooksLikeAStyleAttributeTest() {
        // neither the text of the document nor the value of another attribute is a style attribute
        String html = "<p>the style = big</p><div title=\"style=background:url(http://169.254.169.254/x)\">t</div>";

        assertEquals(html, processor.replaceResourcesAsBase64Encoded(html));
    }

    @Test
    @SneakyThrows
    void keepACssStringHoldingAnAddressTest() {
        // a string value is text, css fetches nothing from it, so the stylesheet stays usable
        String html = "<style>/* see http://example.com */ body { content: \"https://example.com\"; color: red; }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertTrue(result.contains("https://example.com"));
        assertTrue(result.contains("color"));
    }

    @Test
    @SneakyThrows
    void keepAForbiddenUrlOutOfAStyleAttributeTest() {
        String address = "http://169.254.169.254/latest/meta-data/";
        String html = "<div style=\"background: url(/*sneaky*/'" + address + "')\"></div>";
        lenient().when(fileResourceProvider.isForbidden(address)).thenReturn(true);

        assertFalse(processor.replaceResourcesAsBase64Encoded(html).contains("169.254.169.254"));
    }

    @Test
    @SneakyThrows
    void keepsCommentLikeCharactersInsideAUrlTest() {
        // '/*' and '*/' are legal inside a path, only a leading or a trailing comment is stripped
        String url = "http://example.com/a/*b*/c.png";
        String html = "<style>body { background: url(\"" + url + "\"); }</style>";
        when(fileResourceProvider.getResourceAsBase64String(url)).thenReturn("data:image/png;base64,AAAA");

        String result = processor.replaceResourcesAsBase64Encoded(html);

        // the parser hands over the url as it stands, '/*' and '*/' in a path are part of it
        verify(fileResourceProvider).getResourceAsBase64String(url);
        assertTrue(result.contains("data:image/png;base64,AAAA"));
    }

    @Test
    @SneakyThrows
    void replaceForbiddenImageWrittenInUppercaseTest() {
        // the base64 pass always runs on JSoup output, which lowercases the tag and quotes the attribute
        String url = "http://169.254.169.254/latest/meta-data/";
        String normalized = JSoupUtils.parseHtml("<div><IMG SRC=" + url + "></div>").body().html();
        when(fileResourceProvider.isForbidden(url)).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(normalized);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains(MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER));
    }

    @Test
    @SneakyThrows
    void dropExternalCssImportEvenWhenAllowedTest() {
        // the at-rule is never inlined, so WeasyPrint would load it itself, unchecked
        String html = "<style>@import \"http://example.com/theme.css\" screen; body { color: red; }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("theme.css"));
        assertTrue(result.contains("color"));
    }

    @Test
    @SneakyThrows
    void dropRelativeCssImportTest() {
        // an at-rule is never embedded, so its target is read by weasyprint-service itself, from wherever that
        // service resolves it: that is not where the stylesheet names it, and nothing here vetted it
        String html = "<style>@import \"theme.css\"; body { color: red; }</style>";

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("theme.css"));
        assertTrue(result.contains("color: red"));
    }

    @Test
    @SneakyThrows
    void replaceUppercaseCssUrlTest() {
        String html = "<style>body { background: URL(http://169.254.169.254/latest/meta-data/); }</style>";
        lenient().when(fileResourceProvider.isForbidden("http://169.254.169.254/latest/meta-data/")).thenReturn(true);

        String result = processor.replaceResourcesAsBase64Encoded(html);

        assertFalse(result.contains("169.254.169.254"));
        assertTrue(result.contains(MediaUtils.BLOCKED_RESOURCE_PLACEHOLDER));
    }

    @Test
    @SneakyThrows
    void replaceSvgImagesAsBase64EncodedTest() {
        String html = "<div><img id=\"image1\" src=\"http://localhost/some-path/img1.svg\"/> <img id='image2' src='http://localhost/some-path/img2.svg'/> <img id='image1' src='http://localhost/some-path/img1.svg'/></div>";
        byte[] imgBytes;
        try (InputStream is = new ByteArrayInputStream("<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg xmlns=\"http://www.w3.org/2000/svg\"><switch><g requiredFeatures=\"http://www.w3.org/TR/SVG11/feature#Extensibility\"/></switch></svg>".getBytes(StandardCharsets.UTF_8))) {
            imgBytes = is.readAllBytes();
        }
        when(fileResourceProvider.getResourceAsBytes(any())).thenReturn(imgBytes);
        when(fileResourceProvider.getResourceAsBase64String(any())).thenCallRealMethod();
        String result = processor.replaceResourcesAsBase64Encoded(html);
        String base64SvgImage = Base64.getEncoder().encodeToString("<?xml version=\"1.0\" encoding=\"UTF-8\"?><svg xmlns=\"http://www.w3.org/2000/svg\"><switch><g requiredFeatures=\"http://www.w3.org/TR/SVG11/feature#Extensibility\"/></switch></svg>".getBytes(StandardCharsets.UTF_8));
        String expected = "<div><img id=\"image1\" src=\"data:image/svg+xml;base64," + base64SvgImage + "\"/> " +
                "<img id='image2' src='data:image/svg+xml;base64," + base64SvgImage + "'/> " +
                "<img id='image1' src='data:image/svg+xml;base64," + base64SvgImage + "'/></div>";
        assertEquals(expected, result);
    }

    @Test
    void measuresTableRowsAgainstTheLowerPageWhereASectionTurnsIt() {
        // Nine lines: within a quarter of a portrait page, but more than a quarter of a landscape one
        String table = "<table><tbody><tr><td>" + "A line of a cell.<br/>".repeat(9) + "</td></tr></tbody></table>";
        Document portrait = JSoupUtils.parseHtml(table);
        Document withSection = JSoupUtils.parseHtml(table + "<div class=\"sbb_page_break landA4\"><p>Landscape</p></div>");
        ConversionParams a4 = ConversionParams.builder().paperSize(PaperSize.A4).orientation(Orientation.PORTRAIT).build();

        processor.keepTableRowsWhole(portrait, a4, false, PageLayout.NONE);
        processor.keepTableRowsWhole(withSection, a4, false, PageLayout.NONE);

        assertEquals("break-inside:avoid;", portrait.selectFirst("tr").attr("style"));
        assertFalse(withSection.selectFirst("tr").hasAttr("style"));
    }

    /** A table is measured against the width the CSS gives the page of its paper size and orientation. */
    @ParameterizedTest
    @CsvSource({"A4, PORTRAIT", "A4, LANDSCAPE", "A5, PORTRAIT", "A3, LANDSCAPE", "LETTER, LANDSCAPE", "LEDGER, PORTRAIT"})
    void measuresATableAgainstTheWidthTheCssGivesItsPage(PaperSize size, Orientation orientation) {
        String table = "<table><tbody><tr><td>Electromagneticcompatibilitytesting</td></tr></tbody></table>";
        ConversionParams page = ConversionParams.builder().paperSize(size).orientation(orientation).build();
        int narrowest = TableAnalyzer.analyze(JSoupUtils.parseHtml(table).selectFirst("table"), 1).tableWidth();
        int paper = PageLayout.of("@page { margin: 0; }").contentWidth(page);
        String body = "body { margin: 0; } ";
        Document fits = JSoupUtils.parseHtml(table);
        Document tooWide = JSoupUtils.parseHtml(table);

        // The right margin leaves the content one pixel more than the table needs, or five pixels less
        processor.keepTableRowsWhole(fits, page, false, PageLayout.of(body + "@page { margin: 0 " + (paper - narrowest - 1) + "px 0 0; }"));
        processor.keepTableRowsWhole(tooWide, page, false, PageLayout.of(body + "@page { margin: 0 " + (paper - narrowest + 5) + "px 0 0; }"));

        assertTrue(fits.select("wbr").isEmpty(), "A table which fits keeps its words whole");
        assertFalse(tooWide.select("wbr").isEmpty(), "The words of a table too wide get places to break");
    }

    @Test
    void keepsTableRowsWholeWhereTheCssLeavesATableNoRoom() {
        Document document = JSoupUtils.parseHtml("<table><tbody><tr><td>Patron</td><td>Can access the library.</td></tr></tbody></table>");
        ConversionParams a4 = ConversionParams.builder().paperSize(PaperSize.A4).orientation(Orientation.PORTRAIT).build();

        assertDoesNotThrow(() -> processor.keepTableRowsWhole(document, a4, false, PageLayout.of("@page { margin: 0 450px; }")));
        assertEquals("break-inside:avoid;", document.selectFirst("tr").attr("style"));
    }

    @Test
    void keepsTheTableRowsOfABlockBetweenPageBreaks() {
        String block = processor.keepTableRowsWhole("<table><tbody><tr><td>Patron</td><td>Can access the library.</td></tr></tbody></table>",
                ConversionParams.builder().paperSize(PaperSize.A4).orientation(Orientation.PORTRAIT).build(), PageLayout.NONE);

        assertTrue(block.replace(" ", "").contains("<trstyle=\"break-inside:avoid;\">"), block);
    }

    /** The page break widgets of a Live Report print sections on named pages, so images are fitted to the lower of both pages. */
    @ParameterizedTest
    @CsvSource({"<div class=\"sbb_page_break portA3\"><p>Section</p></div>, EITHER_PAGE", "<p>No section</p>, EVERY_PAGE"})
    void fitsTheContentOfPageBreakSectionsToEitherPage(String html, PageLayout.Pages pages) {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);
        PageLayout layout = PageLayout.of("@page { margin: 120px 60px 90px 80px; } @page portA3 { margin: 140px 80px 110px 100px; }");

        spyHtmlProcessor.processHtmlForPDF(html, exportParams, List.of(), Hyphenation.NONE, layout, null);

        verify(spyHtmlProcessor).adjustContentToFitPage(any(Document.class), eq(exportParams), argThat((PageLayout fitted) -> fitted.pages() == pages));
    }

    /** The empty paragraphs Polarion ends a document with, a line break alone, are dropped, however deep they stand. */
    @Test
    void cutsTheEmptyParagraphsADocumentEndsWith() {
        Document document = JSoupUtils.parseHtml("""
                <div><div><table><tr><td>Cell</td></tr></table><div style="clear: both;"></div><p id="polarion_13">&nbsp;</p><p id="polarion_14">
                  <br />
                </p></div></div>""");

        processor.cutTrailingEmptyParagraphs(document);

        assertTrue(document.select("p").isEmpty(), "Nothing follows the table which prints");
        assertEquals(1, document.select("table").size(), "The table stays");
    }

    /** An icon of Polarion without alt takes its title, the suspect marker's "Suspect", or an empty one, as the icon of a linked document. */
    @Test
    void describesTheIconsOfPolarion() {
        Document document = JSoupUtils.parseHtml("""
                <a style="font-size:1em;" target="_top" class="polarion-Hyperlink" href="/polarion/#/project/elibrary/wiki/Specification/Product%20Specification"><span class="polarion-no-style-cleanup" title="Product Specification"><span style="white-space:nowrap;"><img src="data:image/png;base64,iVBORw0KGgo=" class="polarion-Icons polarion-no-style-cleanup" onmousedown="return false;" contenteditable="false" /></span></span>Product Specification</a>
                <img src="/polarion/ria/images/suspect.gif" class="polarion-Icons" title="Suspect" onmousedown="return false;" contenteditable="false"/>
                <img src="/polarion/icons/default/enums/status_ok.gif" class="polarion-Icons" alt="Verified" />
                <img src="diagram.png" title="Diagram" />""");

        processor.describePolarionIcons(document);

        assertEquals(List.of("", "Suspect", "Verified"), document.select("img.polarion-Icons").eachAttr("alt"),
                "An icon without alt takes its title or an empty one, an icon with one keeps it");
        assertFalse(document.select("img[title=Diagram]").hasAttr("alt"), "An image which is not an icon of Polarion is left as it is");
        assertTrue(document.body().html().contains("alt=\"\""), "The empty alt is written out, not dropped as a boolean attribute");
    }

    @ParameterizedTest
    @ValueSource(strings = {"border: red", "border: 1px", "border-style: solid; border-width: 0"})
    void cutsATrailingParagraphWhoseBorderDrawsNoLine(String style) {
        Document document = JSoupUtils.parseHtml("<p>Text</p><p style=\"" + style + "\"><br/></p>");

        processor.cutTrailingEmptyParagraphs(document);

        assertEquals(1, document.body().select("p").size(), "A border needs a style and a width to draw a line");
    }

    @Test
    void keepsATrailingParagraphWithAnImportantBorder() {
        Document document = JSoupUtils.parseHtml("<p>Text</p><p id=\"bordered\" style=\"border: 1px solid black !important; border-width: 0\"><br /></p>");

        processor.cutTrailingEmptyParagraphs(document);

        assertEquals(1, document.select("p#bordered").size(), "The later width does not override an important border");
    }

    @Test
    void keepsATrailingParagraphWithABackground() {
        Document document = JSoupUtils.parseHtml("<p>Text</p><p id=\"painted\" style=\"background-color: #ffff00\"><br /></p>");

        processor.cutTrailingEmptyParagraphs(document);

        assertEquals(1, document.select("p#painted").size(), "The background of the paragraph shows");
    }

    @Test
    void keepsAnEmptyParagraphWhichContentFollows() {
        Document document = JSoupUtils.parseHtml("<p id=\"polarion_1\"><br /></p><p id=\"polarion_2\">Text</p><p id=\"polarion_3\"><img src=\"diagram.svg\"/></p><p id=\"polarion_4\"><br /></p>");

        processor.cutTrailingEmptyParagraphs(document);

        assertEquals(List.of("polarion_1", "polarion_2", "polarion_3"), document.select("p").eachAttr("id"),
                "Only the empty paragraph at the end goes: one before the text stays, as does one which holds an image");
    }

    @Test
    @SneakyThrows
    void measuresTableRowsOnceTheTablesAreFittedToThePage() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);

        spyHtmlProcessor.processHtmlForPDF("<table><tbody><tr><td>Patron</td></tr></tbody></table>", exportParams, List.of());

        InOrder inOrder = inOrder(spyHtmlProcessor);
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(any(Document.class), eq(exportParams), any(PageLayout.class));
        inOrder.verify(spyHtmlProcessor).keepTableRowsWhole(any(Document.class), eq(exportParams), eq(false), any(PageLayout.class));
    }

    @Test
    void keepsTheIdOfALinkWithItsDash() {
        Document document = Jsoup.parse("<a class=\"polarion-Hyperlink\"><span><img src=\"icon.gif\"/></span><span style=\"color:#000000;\">EL-761</span>"
                + "<span style=\"white-space: normal\"> - User name must contain at least one number</span></a>");

        processor.keepLinkIdsWithTheirDash(document);

        assertEquals("<a class=\"polarion-Hyperlink\"><span><img src=\"icon.gif\"></span><span style=\"white-space: nowrap;\"><span style=\"color:#000000;\">EL-761</span><span> -</span></span>"
                + "<span style=\"white-space: normal\"> User name must contain at least one number</span></a>", document.body().html().replace("\n", ""));
    }

    @Test
    void leavesALinkWithoutADashAlone() {
        String html = "<a class=\"polarion-Hyperlink\"><span>EL-761</span><span>User name</span></a>";
        Document document = Jsoup.parse(html);

        processor.keepLinkIdsWithTheirDash(document);

        assertEquals(html, document.body().html().replace("\n", ""));
    }

    /** Page breaks print every area on a page of its own name, which may state other margins than the page every page is. */
    @Test
    void measuresTheTablesOfADocumentWithPageBreaksOnTheNamedPage() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(false);
        String table = "<table><tbody><tr><td>Patron</td></tr></tbody></table>";

        spyHtmlProcessor.processHtmlForPDF(table + "<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + table, exportParams, List.of(), Hyphenation.NONE,
                PageLayout.of("@page { margin: 50px; } @page portA4 { margin: 50px 100px; }"), null);

        verify(spyHtmlProcessor).keepTableRowsWhole(any(Document.class), eq(exportParams), eq(true), argThat(layout -> layout.pages() == PageLayout.Pages.NAMED_PAGE));
    }

    @Test
    void measuresTheTableRowsOfABlockOnThePageOfItsOrientation() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);

        spyHtmlProcessor.processPageBrakes("<table><tbody><tr><td>Landscape</td></tr></tbody></table><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->"
                + "<table><tbody><tr><td>Portrait</td></tr></tbody></table>", exportParams);

        InOrder inOrder = inOrder(spyHtmlProcessor);
        inOrder.verify(spyHtmlProcessor).keepTableRowsWhole(anyString(), argThat(page -> page.getOrientation() == Orientation.LANDSCAPE), any(PageLayout.class));
        inOrder.verify(spyHtmlProcessor).keepTableRowsWhole(anyString(), argThat(page -> page.getOrientation() == Orientation.PORTRAIT), any(PageLayout.class));
    }

    @Test
    void laysFormulaTextOverTheFormulasOfABlockOnceItIsFitted() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);
        String formula = "<table><tbody><tr><td><img class=\"polarion-rte-formula\" src=\"data:image/svg+xml;base64,abc\" data-source=\"x^2\"/></td></tr></tbody></table>";

        String html = spyHtmlProcessor.processHtmlForPDF(formula + "<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + formula, exportParams, List.of());

        // The text of a cell decides how a block is fitted to its page, and the text of a formula is not the text of its cell
        verify(spyHtmlProcessor, times(2)).adjustContentToFitPage(argThat((String area) -> !area.contains(FormulaTextLayer.LAYER_CLASS)), any(ConversionParams.class), any(PageLayout.class));
        verify(spyHtmlProcessor, times(2)).keepTableRowsWhole(argThat((String area) -> !area.contains(FormulaTextLayer.LAYER_CLASS)), any(ConversionParams.class), any(PageLayout.class));
        assertEquals(2, Jsoup.parse(html).select("span." + FormulaTextLayer.LAYER_CLASS).size(), "Each formula gets its text once");
    }

    @Test
    void writesABlockFittedBetweenPageBreaksAsItsFittingWroteIt() {
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);
        String text = "<p>Kept <span style=\"white-space: pre\">a   b</span></p><div style=\"display: inline-block\">c</div><div style=\"display: inline-block\">d</div>";
        String formula = "<p><img class=\"polarion-rte-formula\" src=\"data:image/svg+xml;base64,abc\" data-source=\"x^2\"/></p>";

        String html = processor.processPageBrakes(text + "<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + text + formula, exportParams);

        // The text of a formula changes nothing else of a block: its spaces stay, and no line breaks come between its blocks
        assertEquals(2, html.split("<span style=\"white-space: pre\">a   b</span>", -1).length - 1, html);
        assertEquals(2, html.split("c</div><div style=\"display: inline-block\">d", -1).length - 1, html);
        assertEquals(1, Jsoup.parse(html).select("span." + FormulaTextLayer.LAYER_CLASS).size());
    }

    @Test
    void laysFormulaTextOverTheFormulasBetweenPageBreaksNotFitted() {
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(false);
        String formula = "<p><img class=\"polarion-rte-formula\" src=\"data:image/svg+xml;base64,abc\" data-source=\"x^2\"/></p>";

        String html = processor.processHtmlForPDF(formula + "<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->" + formula, exportParams, List.of());

        assertEquals(2, Jsoup.parse(html).select("span." + FormulaTextLayer.LAYER_CLASS).size(), "Each formula gets its text once");
    }

    @Test
    void fitsABlockToThePageOfItsOrientation() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);

        spyHtmlProcessor.processPageBrakes("<p>Landscape</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><p>Portrait</p>", exportParams);

        InOrder inOrder = inOrder(spyHtmlProcessor);
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(anyString(), argThat((ConversionParams page) -> page.getOrientation() == Orientation.LANDSCAPE), any(PageLayout.class));
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(anyString(), argThat((ConversionParams page) -> page.getOrientation() == Orientation.PORTRAIT), any(PageLayout.class));
    }

    @Test
    void fitsABlockToThePaperSizeOfItsPageBreak() {
        HtmlProcessor spyHtmlProcessor = spy(processor);
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);

        spyHtmlProcessor.processPageBrakes("<p>A4</p><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><p>A3</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A3--><p>A4</p>", exportParams);

        InOrder inOrder = inOrder(spyHtmlProcessor);
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(anyString(), argThat((ConversionParams page) -> page.getPaperSize() == PaperSize.A4), any(PageLayout.class));
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(anyString(),
                argThat((ConversionParams page) -> page.getPaperSize() == PaperSize.A3 && page.getOrientation() == Orientation.LANDSCAPE), any(PageLayout.class));
        inOrder.verify(spyHtmlProcessor).adjustContentToFitPage(anyString(), argThat((ConversionParams page) -> page.getPaperSize() == PaperSize.A4), any(PageLayout.class));
    }

    /** A page break which names a paper size prints the section above it on that paper, and the paper size is not carried on below. */
    @Test
    void printsTheSectionAboveAPageBreakOnThePaperSizeItNames() {
        String result = processor.processPageBrakes("<p>One</p><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><!--PAPER_SIZE_ABOVE=A3--><p>Two</p>"
                + "<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=LEDGER--><p>Three</p><!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><p>Four</p>", getExportParams());

        assertEquals("<style>body {page: portA3;}</style><p>One</p>"
                + "<div class=\"sbb_page_break landLEDGER\"><p>Two</p></div>"
                + "<div class=\"sbb_page_break portA4\"><p>Three</p></div>"
                + "<div class=\"sbb_page_break portA4\"><p>Four</p></div>", result);
    }

    @Test
    void aPaperSizeOfAPageBreakIsNoReasonToTurnThePage() {
        ExportParams exportParams = getExportParams();
        exportParams.setOrientation(Orientation.LANDSCAPE);
        exportParams.setPaperSize(PaperSize.A5);

        String result = processor.processPageBrakes("<p>One</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A3--><p>Two</p>", exportParams);

        assertEquals("<style>body {page: landA3;}</style><p>One</p><div class=\"sbb_page_break landA5\"><p>Two</p></div>", result);
    }

    @Test
    void readsThePaperSizeOfEachArea() {
        List<String> areas = List.of("<p>One</p>", "<!--PORTRAIT_ABOVE--><!--PAPER_SIZE_ABOVE=B4--><p>Two</p>", "<!--ROTATE_BELOW--><!--PAPER_SIZE_ABOVE=A3--><p>Three</p>",
                "<!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A0--><p>Four</p>");

        assertEquals(List.of(PaperSize.B4, PaperSize.A4, PaperSize.A4, PaperSize.A4), HtmlProcessor.paperSizeOfAreas(areas, PaperSize.A4),
                "Only a page break names a paper size, next to its orientation, and only one this extension knows");
    }

    /** The page break a cut chapter leaves keeps the paper size it names, as it keeps its orientation. */
    @Test
    void keepsThePaperSizeOfThePageBreakACutChapterLeaves() {
        String html = "<h1><span><span>1</span></span>Chapter 1</h1><p>Text</p><!--PAGE_BREAK--><!--PORTRAIT_ABOVE-->"
                + "<h1><span><span>2</span></span>Chapter 2</h1><p>Text</p><div><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A3--></div>"
                + "<!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><h1><span><span>3</span></span>Chapter 3</h1><p>Text</p>";
        Document document = JSoupUtils.parseHtml(html);

        boolean chaptersCut = processor.cutNotNeededChapters(document, List.of("1", "3"));

        assertTrue(chaptersCut);
        assertTrue(document.body().html().replaceAll("\\s", "").contains("<!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=A3--><h1>"),
                "The marks of the first page break of the cut chapter are put where the chapter was: " + document.body().html());
    }

    @Test
    @SneakyThrows
    void keepsARowWithAnIconWholeOnceTheIconIsEmbeddedBetweenPageBreaks() {
        when(fileResourceProvider.getResourceAsBase64String(anyString())).thenReturn("data:image/gif;base64,R0lGODlhAQABAAAAACw=");
        ExportParams exportParams = getExportParams();
        exportParams.setFitToPage(true);

        String result = processor.processHtmlForPDF("<p>Before</p><!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->"
                + "<table><tbody><tr><td><img src=\"/polarion/icons/default/enums/status_draft.gif\"/>Draft</td></tr></tbody></table>", exportParams, List.of());

        Document document = JSoupUtils.parseHtml(result);
        assertEquals("data:image/gif;base64,R0lGODlhAQABAAAAACw=", document.selectFirst("img").attr("src"));
        assertEquals("break-inside:avoid;", document.selectFirst("tr").attr("style"));
        assertFalse(document.selectFirst("img").hasAttr("data-pdf-exporter-icon"), "The mark is gone once the rows are measured");
    }

    @Test
    void keepsTableRowsWholeInAnExportWhichNamesNoPageSize() {
        Document document = JSoupUtils.parseHtml("<table><tbody><tr><td>Patron</td><td>Can access the library.</td></tr></tbody></table>");
        ConversionParams noPageSize = ConversionParams.builder().paperSize(null).orientation(null).build();

        assertDoesNotThrow(() -> processor.keepTableRowsWhole(document, noPageSize, false, PageLayout.NONE));
        assertEquals("break-inside:avoid;", document.selectFirst("tr").attr("style"));
    }

    @Test
    @SneakyThrows
    void processHtmlForPDFTestCutEmptyWorkItemAttributesDisabled() {
        try (InputStream isHtml = this.getClass().getResourceAsStream("/emptyWIAttributesBeforeProcessing.html")) {

            String html = new String(isHtml.readAllBytes(), StandardCharsets.UTF_8);

            HtmlProcessor spyHtmlProcessor = spy(processor);
            ExportParams exportParams = getExportParams();
            // to avoid changing input html and check with regular equals
            doNothing().when(spyHtmlProcessor).adjustCellWidth(any(), any());
            doNothing().when(spyHtmlProcessor).keepTableRowsWhole(any(), any(), anyBoolean(), any());
            exportParams.setCutEmptyChapters(false);
            exportParams.setCutEmptyWIAttributes(false);

            // Spaces, new lines & nbsp symbols are removed to exclude difference in space characters
            String result = spyHtmlProcessor.processHtmlForPDF(html, exportParams, List.of());
            assertEquals(TestStringUtils.removeNonsensicalSymbols(html.replaceAll("&nbsp;|\u00A0", " ").replaceAll(" ", "")), TestStringUtils.removeNonsensicalSymbols(result));
        }
    }

    private static Stream<Arguments> provideHtmlTestCases() {
        return Stream.of(
                Arguments.of("<h1>First level heading</h1>", """
                        <div class="title">First level heading</div>"""),
                Arguments.of("<h2>First level heading</h2>", "<h1>First level heading</h1>"),
                Arguments.of("<div class=\"heading-7\">Heading level 7</div>", "<h6 class=\"heading-7\">Heading level 7</h6>"),
                Arguments.of("<div class=\"heading-15\">Heading level 15</div>", "<h6 class=\"heading-15\">Heading level 15</h6>"),
                Arguments.of("<div class=\"heading-30\">Heading level 30</div>", "<h6 class=\"heading-30\">Heading level 30</h6>"),
                Arguments.of("<div>100$</div>", """
                        <div>100&dollar;</div>""")
        );
    }

    /**
     * Tests that pd4ml:toc closing tag regex works correctly.
     * The regex should add closing tag only when needed (self-closing or unclosed tags),
     * but NOT add duplicate closing tag when tag is already properly closed.
     */
    @ParameterizedTest
    @MethodSource("providePd4mlTocTestCases")
    void pd4mlTocClosingTagRegexTest(String input, String expected) {
        String result = HtmlProcessor.sanitizeHtmlForToc(input);
        assertEquals(expected, result);
    }

    private static Stream<Arguments> providePd4mlTocTestCases() {
        return Stream.of(
                // Self-closing tags should get proper closing tag
                Arguments.of("<pd4ml:toc/>", "<pd4ml:toc></pd4ml:toc>"),
                Arguments.of("<pd4ml:toc numlen=\"4\"/>", "<pd4ml:toc numlen=\"4\"></pd4ml:toc>"),
                // Unclosed tags should get closing tag
                Arguments.of("<pd4ml:toc>", "<pd4ml:toc></pd4ml:toc>"),
                Arguments.of("<pd4ml:toc numlen=\"4\">", "<pd4ml:toc numlen=\"4\"></pd4ml:toc>"),
                // Already closed tags should NOT get duplicate closing tag
                Arguments.of("<pd4ml:toc></pd4ml:toc>", "<pd4ml:toc></pd4ml:toc>"),
                Arguments.of("<pd4ml:toc numlen=\"4\"></pd4ml:toc>", "<pd4ml:toc numlen=\"4\"></pd4ml:toc>"),
                // The anchor which Polarion 2612 renders for the TOC macro becomes the TOC placeholder
                Arguments.of("<h1>Table of contents</h1><p><a name=\"polarion-toc\"></a></p><h1>Heading</h1>",
                        "<h1>Table of contents</h1><pd4ml:toc numlen=\"4\"></pd4ml:toc><br/><h1>Heading</h1>")
        );
    }

    @ParameterizedTest
    @MethodSource("providePd4mlPageTestCases")
    void removePd4mlPageTagsTest(String input, String expected) {
        assertEquals(expected, HtmlProcessor.removePd4mlPageTags(input));
    }

    private static Stream<Arguments> providePd4mlPageTestCases() {
        return Stream.of(
                // The tag Polarion puts before a heading, the heading ending the line
                Arguments.of("<div><pd4ml:page.break ifSpaceBelowLessThan=\"200\"><h1 id=\"x\">\nTitle</h1>", "<div><h1 id=\"x\">\nTitle</h1>"),
                // The content after the tag on the same line stays
                Arguments.of("<p>a<pd4ml:page.break pageformat=\"rotate\"></p><p>Important</p><p>More</p>", "<p>a</p><p>Important</p><p>More</p>"),
                // Each tag of a line is removed
                Arguments.of("<pd4ml:page.break><p>a</p><pd4ml:page.break/><p>b</p>", "<p>a</p><p>b</p>"),
                // A quoted value may contain '>'
                Arguments.of("<pd4ml:page.header title=\"a > b\"><p>a</p>", "<p>a</p>"),
                // A tag at the end of the HTML is removed too
                Arguments.of("<p>a</p><pd4ml:page.break>", "<p>a</p>"),
                // Other pd4ml tags stay
                Arguments.of("<pd4ml:toc></pd4ml:toc>", "<pd4ml:toc></pd4ml:toc>")
        );
    }

    @ParameterizedTest
    @MethodSource("provideHtmlTestCases")
    void processHtmlForPDFTest(String inputHtml, String expectedResult) {
        String result = processor.processHtmlForPDF(inputHtml, getExportParams(), List.of());

        assertEquals(expectedResult, result);
    }

    @Test
    void processHtmlForPDFExtendedTest() {
        ExportParams exportParams = getExportParams();
        exportParams.setCutEmptyChapters(true);
        exportParams.setChapters(List.of("1"));
        String result = processor.processHtmlForPDF("""
                <article>
                 <h2><span><span>1</span></span>Heading 1</h2>
                 <p>Text</p>

                 <h2><span><span>2</span></span>Heading 2</h2>
                 <p>Text</p>

                 <h2><span><span>3</span></span>Heading 3</h2>
                </article>""", exportParams, List.of());

        String expectedResult = """
                <article>
                 <h1><span><span>1</span></span>Heading 1</h1>
                 <p>Text</p>
                </article>""";

        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedResult), TestStringUtils.removeNonsensicalSymbols(result));
    }

    @Test
    @SneakyThrows
    void adjustContentToFitPageTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/fitToPageBeforeProcessing.html");
             InputStream isValidPortraitHtml = this.getClass().getResourceAsStream("/fitToPortraitPageAfterProcessing.html");
             InputStream isValidLandscapeHtml = this.getClass().getResourceAsStream("/fitToLandscapePageAfterProcessing.html")) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            ConversionParams conversionParamsPortrait = ConversionParams.builder()
                    .orientation(Orientation.PORTRAIT)
                    .build();

            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.adjustContentToFitPage(invalidHtml, conversionParamsPortrait);
            String validHtml = new String(isValidPortraitHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));

            ConversionParams conversionParamsLandscape = ConversionParams.builder()
                    .orientation(Orientation.LANDSCAPE)
                    .build();
            fixedHtml = processor.adjustContentToFitPage(invalidHtml, conversionParamsLandscape);
            validHtml = new String(isValidLandscapeHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void adjustImagesInTablesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/fitImagesWidthBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/fitImagesWidthAfterProcessing.html")) {

            String invalidHtml = new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            String fixedHtml = processor.adjustContentToFitPage(invalidHtml, ConversionParams.builder().build());
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void cutExtraNbspTest() {
        try (InputStream initialHtml = this.getClass().getResourceAsStream("/extraNbspBeforeProcessing.html");
             InputStream resultHtml = this.getClass().getResourceAsStream("/extraNbspAfterProcessing.html")) {

            String initialHtmlString = new String(initialHtml.readAllBytes(), StandardCharsets.UTF_8);

            String fixedHtml = processor.cutExtraNbsp(initialHtmlString);
            String expectedHtml = new String(resultHtml.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void tableOfTablesTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/tableOfTablesBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/tableOfTablesAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.addTableOfFigures(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    @SneakyThrows
    void tableOfFiguresTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/tableOfFiguresBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/tableOfFiguresAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.addTableOfFigures(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    /**
     * Verifies that each generated table-of-figures entry carries an empty {@code a.page-number} link pointing at the
     * same caption anchor as its text link. That empty link is what WeasyPrint fills with the target's page number
     * (target-counter), exactly as the table of contents does. The input is real Polarion document content (the same
     * fixture the WeasyPrint integration test renders), so the structure the caption anchors actually have is covered.
     */
    @Test
    @SneakyThrows
    void tableOfFiguresEntriesHavePageNumberLinks() {
        try (InputStream isHtml = this.getClass().getResourceAsStream("/weasyprint/html/tableOfFiguresAndTables.html")) {
            Document document = JSoupUtils.parseHtml(new String(isHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.addTableOfFigures(document);

            Elements lists = document.select("ul.tof");
            assertEquals(2, lists.size(), "expected one list for figures and one for tables");

            Elements entries = document.select("ul.tof > li");
            assertFalse(entries.isEmpty(), "expected generated table-of-figures entries");
            for (Element entry : entries) {
                Elements links = entry.select("> a");
                assertEquals(2, links.size(), "each entry must have a text link and a page-number link");

                Element textLink = links.get(0);
                Element pageNumberLink = links.get(1);
                assertFalse(textLink.hasClass("page-number"), "first link holds the caption text");
                assertTrue(pageNumberLink.hasClass("page-number"), "second link is the page-number placeholder");
                assertTrue(pageNumberLink.text().isEmpty(), "page-number link must stay empty, WeasyPrint fills it");

                String href = textLink.attr("href");
                assertTrue(href.startsWith("#dlecaption_"), "text link must point at a caption anchor: " + href);
                assertEquals(href, pageNumberLink.attr("href"), "both links must target the same caption anchor");
                assertFalse(document.select("a[name=" + href.substring(1) + "]").isEmpty(),
                        "the referenced caption anchor must exist: " + href);
            }
        }
    }

    @Test
    @SneakyThrows
    void replaceTableOfTablesAndTableOfFiguresTest() {
        try (InputStream isInvalidHtml = this.getClass().getResourceAsStream("/tableOfTablesAndTableOfFiguresBeforeProcessing.html");
             InputStream isValidHtml = this.getClass().getResourceAsStream("/tableOfTablesAndTableOfFiguresAfterProcessing.html")) {

            Document document = JSoupUtils.parseHtml(new String(isInvalidHtml.readAllBytes(), StandardCharsets.UTF_8));

            processor.addTableOfFigures(document);
            String fixedHtml = document.body().html();
            String validHtml = new String(isValidHtml.readAllBytes(), StandardCharsets.UTF_8);

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(validHtml), TestStringUtils.removeNonsensicalSymbols(fixedHtml));
        }
    }

    @Test
    void generatedCaptionAnchorIgnoresDefaultLocale() {
        Document document = JSoupUtils.parseHtml("""
                <div id="polarion_wiki macro name=tof" data-sequence="Illustration"></div>
                <p class="polarion-rte-caption-paragraph">Illustration <span data-sequence="Illustration" class="polarion-rte-caption">1</span> Title</p>
                """);
        Locale defaultLocale = Locale.getDefault();
        try {
            // Lower-cases "I" to a dotless "i".
            Locale.setDefault(Locale.forLanguageTag("tr"));
            processor.addTableOfFigures(document);
        } finally {
            Locale.setDefault(defaultLocale);
        }

        assertEquals("#dlecaption_illustration_generated_0", document.select("ul.tof > li > a").attr("href"));
        assertEquals("dlecaption_illustration_generated_0", document.select("span.polarion-rte-caption > a").attr("name"));
    }

    @Test
    void renumberCaptionsRestoresDomOrderTest() {
        // Reproduces the Polarion numbering bug: a work item owns a table (rendered second, so numbered "2")
        // followed by a macro that re-renders the same rich text (rendered first during the wiki phase, so
        // numbered "1"). In DOM order the work item's own caption comes first but carries the higher number.
        String html = """
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">2<a name="dlecaption_5"></a></span> Own table</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">1<a name="dlecaption_6"></a></span> Macro copy</p>
                """;
        Document document = JSoupUtils.parseHtml(html);

        processor.renumberCaptions(document);

        Elements captions = document.select("span.polarion-rte-caption[data-sequence]");
        assertEquals("1", captions.get(0).childNodes().stream().filter(org.jsoup.nodes.TextNode.class::isInstance).findFirst().map(n -> ((org.jsoup.nodes.TextNode) n).text()).orElse(null));
        assertEquals("2", captions.get(1).childNodes().stream().filter(org.jsoup.nodes.TextNode.class::isInstance).findFirst().map(n -> ((org.jsoup.nodes.TextNode) n).text()).orElse(null));
    }

    @Test
    void renumberCaptionsKeepsSequencesIndependentTest() {
        // Each sequence (Table, Figure, ...) is numbered independently, following DOM order within the sequence.
        String html = """
                <p class="polarion-rte-caption-paragraph">Figure <span data-sequence="Figure" class="polarion-rte-caption">3</span> Fig A</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">2</span> Tab A</p>
                <p class="polarion-rte-caption-paragraph">Figure <span data-sequence="Figure" class="polarion-rte-caption">9</span> Fig B</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">7</span> Tab B</p>
                """;
        Document document = JSoupUtils.parseHtml(html);

        processor.renumberCaptions(document);

        Elements captions = document.select("span.polarion-rte-caption[data-sequence]");
        assertEquals("1", captions.get(0).text()); // Figure 1
        assertEquals("1", captions.get(1).text()); // Table 1
        assertEquals("2", captions.get(2).text()); // Figure 2
        assertEquals("2", captions.get(3).text()); // Table 2
    }

    @Test
    void renumberCaptionsLeavesNonNumericSpansUntouchedTest() {
        // Captions without a resolved number (e.g. an editor placeholder) must not be rewritten.
        String html = """
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">#</span> Placeholder</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">5</span> Real</p>
                """;
        Document document = JSoupUtils.parseHtml(html);

        processor.renumberCaptions(document);

        Elements captions = document.select("span.polarion-rte-caption[data-sequence]");
        assertEquals("#", captions.get(0).text());
        assertEquals("1", captions.get(1).text());
    }

    @Test
    void renumberCaptionsHandlesEdgeCasesTest() {
        // - empty data-sequence: skipped, left untouched
        // - caption without a text node (only an anchor): skipped, no exception
        // - caption already carrying the correct number: left untouched (no needless rewrite)
        String html = """
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="" class="polarion-rte-caption">4</span> Empty sequence</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption"><a name="dlecaption_1"></a></span> No number</p>
                <p class="polarion-rte-caption-paragraph">Table <span data-sequence="Table" class="polarion-rte-caption">1</span> Already correct</p>
                """;
        Document document = JSoupUtils.parseHtml(html);

        processor.renumberCaptions(document);

        Elements captions = document.select("span.polarion-rte-caption[data-sequence]");
        assertEquals("4", captions.get(0).text());       // empty sequence untouched
        assertEquals("", captions.get(1).text().trim()); // no text node, still no number
        assertEquals("1", captions.get(2).text());       // first real "Table" caption, already 1
    }

    @Test
    @SneakyThrows
    void adjustReportedByTest() {
        String initialHtml = """
                    <div>
                      <div>
                        <div style="color: grey; text-align: right; position: absolute; top: 22px; right: 10px">Reported by
                            <span class="polarion-no-style-cleanup">System Administrator</span>
                            <br/>
                            January 12, 2024 at 4:19:27 PM UTC
                        </div>
                      </div>
                    </div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);

        processor.adjustReportedBy(document);
        String processedHtml = document.body().html();

        String expectedHtml = """
                    <div>
                      <div>
                        <div style="color: grey; text-align: right; position: absolute; top: 0; right: 10px; font-size: 8px;">Reported by
                            <span class="polarion-no-style-cleanup">System Administrator</span>
                            <br/>
                            January 12, 2024 at 4:19:27 PM UTC
                        </div>
                      </div>
                    </div>
                """;
        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml));
    }

    @Test
    @SneakyThrows
    void dontAdjustReportedFromTest() {
        // Artificial use case, just to be sure that if text is not "Reported by", HTML stays untouched
        String initialHtml = """
                    <div>
                      <div>
                        <div style="color: grey; text-align: right; position: absolute; top: 22px; right: 10px">Reported from
                            <span class="polarion-no-style-cleanup">System Administrator</span>
                            <br/>
                            January 12, 2024 at 4:19:27 PM UTC
                        </div>
                      </div>
                    </div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);

        processor.adjustReportedBy(document);
        String processedHtml = document.body().html();

        String expectedHtml = """
                    <div>
                      <div>
                        <div style="color: grey; text-align: right; position: absolute; top: 22px; right: 10px">Reported from
                            <span class="polarion-no-style-cleanup">System Administrator</span>
                            <br/>
                            January 12, 2024 at 4:19:27 PM UTC
                        </div>
                      </div>
                    </div>
                """;
        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml));
    }

    @Test
    @SneakyThrows
    void cutExportToPdfButtonTest() {
        String initialHtml = """
                    <aside>
                      <div>
                        <a onclick="PdfExporter.openPopup({context: 'report'})">
                          <div style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; border-color:#C2C2C2; background-color:#F0F0F0; " class="polarion-TestsExecutionButton-buttons-pdf">
                            <div style="height: 10px;"></div>
                            <table class="polarion-TestsExecutionButton-buttons-content">
                              <tr>
                                <td class="polarion-TestsExecutionButton-buttons-content-labelCell polarion-TestsExecutionButton-buttons-content-labelCell-noSumText">
                                  <div class="polarion-TestsExecutionButton-labelTextNew">Export to PDF</div>
                                </td>
                              </tr>
                              <tr>
                                <td style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; " class="polarion-TestsExecutionButton-sumText"></td>
                              </tr>
                            </table>
                          </div>
                        </a>
                      </div>
                    </aside>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);

        processor.cutExportToPdfButton(document);
        String processedHtml = document.body().html();

        String expectedHtml = """
                    <aside>
                      <div>
                        <a onclick="PdfExporter.openPopup({context: 'report'})"> </a>
                      </div>
                    </aside>
                """;
        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml));
    }

    @Test
    @SneakyThrows
    void dontCutOtherButtonsTest() {
        String initialHtml = """
                    <aside>
                      <div>
                        <a onclick="PdfExporter.openPopup({context: 'report'})">
                          <div style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; border-color:#C2C2C2; background-color:#F0F0F0; " class="polarion-TestsExecutionButton-buttons-pdf">
                            <div style="height: 10px;"></div>
                            <table class="polarion-TestsExecutionButton-buttons-content">
                              <tbody>
                              <tr>
                                <td class="polarion-TestsExecutionButton-buttons-content-labelCell polarion-TestsExecutionButton-buttons-content-labelCell-noSumText">
                                  <div class="polarion-TestsExecutionButton-labelTextNew">Some other button</div>
                                </td>
                              </tr>
                              <tr>
                                <td style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; " class="polarion-TestsExecutionButton-sumText"></td>
                              </tr>
                              </tbody>
                            </table>
                          </div>
                        </a>
                      </div>
                    </aside>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);

        processor.cutExportToPdfButton(document);
        String processedHtml = document.body().html();

        String expectedHtml = """
                    <aside>
                      <div>
                        <a onclick="PdfExporter.openPopup({context: 'report'})">
                          <div style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; border-color:#C2C2C2; background-color:#F0F0F0; " class="polarion-TestsExecutionButton-buttons-pdf">
                            <div style="height: 10px;"></div>
                            <table class="polarion-TestsExecutionButton-buttons-content">
                              <tbody>
                              <tr>
                                <td class="polarion-TestsExecutionButton-buttons-content-labelCell polarion-TestsExecutionButton-buttons-content-labelCell-noSumText">
                                  <div class="polarion-TestsExecutionButton-labelTextNew">Some other button</div>
                                </td>
                              </tr>
                              <tr>
                                <td style="color:#5E5E5E; text-shadow:#FCFCFC 1px 1px; " class="polarion-TestsExecutionButton-sumText"></td>
                              </tr>
                              </tbody>
                            </table>
                          </div>
                        </a>
                      </div>
                    </aside>
                """;
        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml));
    }

    @Test
    @SneakyThrows
    void adjustColumnWidthInReportsTest() {
        String initialHtml = """
                    <table class="polarion-rp-column-layout" style="width: 1000px">
                      <tbody>
                        <tr>
                          <td class="polarion-rp-column-layout-cell" style="width: 100%">
                            <h1 id="polarion_hardcoded_0">PDF Tests</h1>
                            <p id="polarion_hardcoded_1">This Page has no content yet</p>
                          </td>
                        </tr>
                      </tbody>
                    </table>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.adjustColumnWidthInReports(document);
        String processedHtml = document.body().html();

        String expectedHtml = """
                    <table class="polarion-rp-column-layout" style="width: 100%;">
                      <tbody>
                        <tr>
                          <td class="polarion-rp-column-layout-cell" style="width: 100%">
                            <h1 id="polarion_hardcoded_0">PDF Tests</h1>
                            <p id="polarion_hardcoded_1">This Page has no content yet</p>
                          </td>
                        </tr>
                      </tbody>
                    </table>
                """;
        assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml.replaceAll(" ", "")));
    }

    @Test
    @SneakyThrows
    void removeFloatLeftFromReportsTest() {
        try (InputStream isInitialHtml = this.getClass().getResourceAsStream("/removeFloatLeftFromReportsBeforeProcessing.html");
             InputStream isExpectedHtml = this.getClass().getResourceAsStream("/removeFloatLeftFromReportsAfterProcessing.html")) {

            String initialHtml = new String(isInitialHtml.readAllBytes(), StandardCharsets.UTF_8);
            String expectedHtml = new String(isExpectedHtml.readAllBytes(), StandardCharsets.UTF_8);

            Document document = JSoupUtils.parseHtml(initialHtml);

            processor.removeFloatLeftFromReports(document);
            String processedHtml = document.body().html();

            // Spaces and new lines are removed to exclude difference in space characters
            assertEquals(TestStringUtils.removeNonsensicalSymbols(expectedHtml), TestStringUtils.removeNonsensicalSymbols(processedHtml));
        }
    }

    @Test
    void fixTableHeadRowspanSimpleTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th rowspan="3">Column 1</th>
                            <th rowspan="2">Column 2</th>
                            <th>Column 3</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr>
                            <td>Data 1</td>
                            <td>Data 2</td>
                        </tr>
                        <tr>
                            <td>Data 3</td>
                            <td>Data 4</td>
                        </tr>
                        <tr>
                            <td>Data 5</td>
                            <td>Data 6</td>
                        </tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // After fixing: thead should have 3 rows (1 original + 2 moved from tbody)
        assertEquals(3, document.select("thead tr").size());
        // tbody should have 1 row left
        assertEquals(1, document.select("tbody tr").size());
    }

    @Test
    void fixTableHeadRowspanNoRowspanTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th>Column 1</th>
                            <th>Column 2</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr>
                            <td>Data 1</td>
                            <td>Data 2</td>
                        </tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // Should remain unchanged
        assertEquals(1, document.select("thead tr").size());
        assertEquals(1, document.select("tbody tr").size());
    }

    @Test
    void fixTableHeadRowspanNoTheadTest() {
        String html = """
                <table>
                    <tbody>
                        <tr>
                            <td rowspan="2">Data 1</td>
                            <td>Data 2</td>
                        </tr>
                        <tr>
                            <td>Data 3</td>
                        </tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // Should remain unchanged (no thead)
        assertEquals(0, document.select("thead").size());
        assertEquals(2, document.select("tbody tr").size());
    }

    @Test
    void fixTableHeadRowspanWithColspanTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th rowspan="2" colspan="2">Header 1</th>
                            <th>Header 2</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr>
                            <td>Data 1</td>
                            <td>Data 2</td>
                        </tr>
                        <tr>
                            <td>Data 3</td>
                            <td>Data 4</td>
                        </tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // After fixing: thead should have 2 rows (1 original + 1 moved from tbody)
        assertEquals(2, document.select("thead tr").size());
        // tbody should have 1 row left
        assertEquals(1, document.select("tbody tr").size());
    }

    @Test
    void fixTableHeadRowspanMultipleTablesTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th rowspan="2">Header 1</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr><td>Data 1</td></tr>
                        <tr><td>Data 2</td></tr>
                    </tbody>
                </table>
                <table>
                    <thead>
                        <tr>
                            <th rowspan="3">Header 2</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr><td>Data 3</td></tr>
                        <tr><td>Data 4</td></tr>
                        <tr><td>Data 5</td></tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // Both tables should be processed
        assertEquals(2, document.select("table").size());
        // First table thead should have 2 rows, tbody should have 1 row
        assertEquals(2, document.select("table").get(0).select("thead tr").size());
        assertEquals(1, document.select("table").get(0).select("tbody tr").size());
        // Second table thead should have 3 rows, tbody should have 1 row
        assertEquals(3, document.select("table").get(1).select("thead tr").size());
        assertEquals(1, document.select("table").get(1).select("tbody tr").size());
    }

    @Test
    void fixTableHeadRowspanNoTbodyTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th rowspan="2">Header 1</th>
                            <th>Header 2</th>
                        </tr>
                    </thead>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // Should remain unchanged (no tbody to move rows from)
        assertEquals(1, document.select("thead tr").size());
    }

    @Test
    void fixTableHeadRowspanInsufficientRowsTest() {
        String html = """
                <table>
                    <thead>
                        <tr>
                            <th rowspan="5">Header 1</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr><td>Data 1</td></tr>
                        <tr><td>Data 2</td></tr>
                    </tbody>
                </table>
                """;

        Document document = Jsoup.parse(html);
        processor.fixTableHeadRowspan(document);

        // Should move only available rows (2 rows) even though rowspan is 5
        assertEquals(3, document.select("thead tr").size()); // 1 original + 2 moved
        assertEquals(0, document.select("tbody tr").size()); // all rows moved
    }

    @Test
    void processHtmlForPdfWithGenerationLogShouldRecordTimings() {
        when(localizationSettings.load(any(), any(SettingId.class)))
                .thenReturn(new LocalizationModel(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap()));

        String html = "<html><body><h2>Test</h2><p>Content</p></body></html>";
        ExportParams exportParams = getExportParams();
        PdfGenerationLog generationLog = new PdfGenerationLog();

        processor.processHtmlForPDF(html, exportParams, Collections.emptyList(), generationLog);

        // Verify that timings were recorded
        List<PdfGenerationLog.TimingEntry> entries = generationLog.getTimingEntries();
        assertFalse(entries.isEmpty(), "Timing entries should be recorded when generationLog is provided");

        // Check that expected stages are recorded
        List<String> stageNames = entries.stream()
                .map(PdfGenerationLog.TimingEntry::stageName)
                .toList();
        assertTrue(stageNames.contains("Parse HTML with JSoup"), "Should record JSoup parsing");
        assertTrue(stageNames.contains("Adjust document headings"), "Should record heading adjustment");
    }

    @Test
    void processHtmlForPdfWithoutGenerationLogShouldWork() {
        when(localizationSettings.load(any(), any(SettingId.class)))
                .thenReturn(new LocalizationModel(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap()));

        String html = "<html><body><h2>Test</h2><p>Content</p></body></html>";
        ExportParams exportParams = getExportParams();

        // Should work without throwing when generationLog is null
        String result = processor.processHtmlForPDF(html, exportParams, Collections.emptyList(), null);
        assertNotNull(result);
        assertFalse(result.isEmpty());
    }

    @Test
    void processHtmlForPDFWithInvalidCssGeneratesResultAndLogsWarnings() {
        // Document with invalid CSS (e.g. '%' in unexpected context) should still be processed successfully,
        // with warnings logged for unparseable CSS declarations
        when(localizationSettings.load(any(), any(SettingId.class)))
                .thenReturn(new LocalizationModel(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap()));

        String html = """
                <html><body>
                <h2>Chapter</h2>
                <table style="page-break-inside:avoid; width:50%%invalid">
                    <tr><td><p>Work item content</p></td></tr>
                </table>
                <table style="background: url('data:image/svg+xml,%%3Csvg%%3E'); page-break-inside:avoid">
                    <tr><td><p>Another work item</p></td></tr>
                </table>
                <p>Normal paragraph</p>
                </body></html>""";

        com.polarion.core.util.logging.Logger mockLogger = mock(com.polarion.core.util.logging.Logger.class);
        CssUtils.setLogger(mockLogger);
        try {
            String result = processor.processHtmlForPDF(html, getExportParams(), Collections.emptyList());

            assertNotNull(result);
            assertFalse(result.isEmpty());
            assertTrue(result.contains("Work item content"));
            assertTrue(result.contains("Another work item"));
            assertTrue(result.contains("Normal paragraph"));

            verify(mockLogger, atLeastOnce()).warn(argThat((String msg) -> msg.contains("Failed to parse CSS")));
        } finally {
            CssUtils.setLogger(com.polarion.core.util.logging.Logger.getLogger(CssUtils.class));
        }
    }

    @Test
    void processPageBreakWidgetsInlineLandscapeTest() {
        // Inline placement: the marker and the content sit as siblings inside one rich-text cell
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td class="polarion-rp-column-layout-cell">
                    <p>intro</p>
                    <div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"><style>@media print{.pdf-exporter-page-break-label{display:none !important}}</style><span class="pdf-exporter-page-break-label">Page Break - Landscape</span></div>
                    <p>SOME CONTENT</p>
                    <p>MORE</p>
                  </td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        // The whole marker, including its visible label, must be gone after export processing
        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());
        assertTrue(document.select(".pdf-exporter-page-break-label").isEmpty());

        Element container = document.selectFirst("div.polarion-rpe-content");
        assertNotNull(container);

        // The content following the marker is lifted out of the cell into a body-level landscape section after the table
        Elements topChildren = container.children();
        assertEquals(3, topChildren.size());
        assertTrue(topChildren.get(0).text().contains("Block A"));
        assertEquals("table", topChildren.get(1).tagName());
        assertTrue(topChildren.get(1).text().contains("intro"));
        assertFalse(topChildren.get(1).text().contains("SOME CONTENT"));

        Element wrapper = topChildren.get(2);
        assertEquals("div", wrapper.tagName());
        assertTrue(wrapper.hasClass("sbb_page_break"));
        assertTrue(wrapper.hasClass("landA4"));
        assertTrue(wrapper.text().contains("SOME CONTENT"));
        assertTrue(wrapper.text().contains("MORE"));
        assertFalse(wrapper.text().contains("intro"));
        // The label belonged to the marker and must not be lifted into the section
        assertFalse(wrapper.text().contains("Page Break"), wrapper.html());
    }

    @Test
    void processPageBreakWidgetsInlineTwoSectionsTest() {
        // Two markers in one rich-text cell: landscape then portrait, segmenting the cell content
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td class="polarion-rp-column-layout-cell">
                    <p>intro</p>
                    <div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div>
                    <p>LAND CONTENT</p>
                    <div class="pdf-exporter-page-break"></div>
                    <p>PORT CONTENT</p>
                  </td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());

        Element container = document.selectFirst("div.polarion-rpe-content");
        Elements topChildren = container.children();
        // table (intro), landscape section, portrait section - in that order
        assertEquals(3, topChildren.size());
        assertTrue(topChildren.get(0).text().contains("intro"));

        Element landscape = topChildren.get(1);
        assertTrue(landscape.hasClass("sbb_page_break"));
        assertTrue(landscape.hasClass("landA4"));
        assertTrue(landscape.text().contains("LAND CONTENT"));
        assertFalse(landscape.text().contains("PORT CONTENT"));

        Element portrait = topChildren.get(2);
        assertTrue(portrait.hasClass("sbb_page_break"));
        assertTrue(portrait.hasClass("portA4"));
        assertTrue(portrait.text().contains("PORT CONTENT"));
    }

    @Test
    void processPageBreakWidgetsBlockPlacementTest() {
        // Standalone/block placement: the marker is alone in its own table; following report tables form the section
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td><div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div></td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block B</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block C</td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());

        Element container = document.selectFirst("div.polarion-rpe-content");
        // Block A table, the (now empty) marker table, then the landscape wrapper holding Block B and Block C tables
        Element wrapper = container.selectFirst("div.sbb_page_break");
        assertNotNull(wrapper);
        assertTrue(wrapper.hasClass("landA4"));
        assertTrue(wrapper.text().contains("Block B"));
        assertTrue(wrapper.text().contains("Block C"));
        assertEquals(2, wrapper.select("table.polarion-rp-column-layout").size());
    }

    @Test
    void processPageBreakWidgetsNoMarkerTest() {
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.sbb_page_break").isEmpty());
        assertEquals(1, document.selectFirst("div.polarion-rpe-content").children().size());
    }

    @Test
    void processPageBreakWidgetsTwoBlockSectionsTest() {
        // Two standalone markers in separate tables, with content tables between and after -> two oriented sections
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td><div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div></td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block B</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td><div class="pdf-exporter-page-break"></div></td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block C</td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());

        Element container = document.selectFirst("div.polarion-rpe-content");
        Elements wrappers = container.select("div.sbb_page_break");
        assertEquals(2, wrappers.size());

        Element landscape = wrappers.get(0);
        assertTrue(landscape.hasClass("landA4"));
        assertTrue(landscape.text().contains("Block B"));
        assertFalse(landscape.text().contains("Block C"));

        Element portrait = wrappers.get(1);
        assertTrue(portrait.hasClass("portA4"));
        assertTrue(portrait.text().contains("Block C"));
        assertFalse(portrait.text().contains("Block B"));
    }

    @Test
    void processPageBreakWidgetsFallsBackToBodyWhenNoReportContainerTest() {
        // No polarion-rpe-content: the body becomes the container the section is lifted to
        String initialHtml = """
                <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                <table class="polarion-rp-column-layout"><tbody><tr><td><div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div></td></tr></tbody></table>
                <table class="polarion-rp-column-layout"><tbody><tr><td>Block B</td></tr></tbody></table>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());
        Element wrapper = document.body().selectFirst("div.sbb_page_break");
        assertNotNull(wrapper);
        assertTrue(wrapper.hasClass("landA4"));
        assertTrue(wrapper.text().contains("Block B"));
    }

    @Test
    void processPageBreakWidgetsDropsStrayMarkerOutsideContainerTest() {
        // A marker that is not inside the report content container is just dropped, no section is created
        String initialHtml = """
                <div class="content">
                  <div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content"><table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table></div>
                  <div class="outside"><div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div></div>
                </div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());
        assertTrue(document.select("div.sbb_page_break").isEmpty());
    }

    @Test
    void processPageBreakWidgetsNoContentAfterMarkerProducesNoSectionTest() {
        // A marker with nothing following it (neither in the cell nor after the block) yields no section
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td>Block A</td></tr></tbody></table>
                  <table class="polarion-rp-column-layout"><tbody><tr><td><div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div></td></tr></tbody></table>
                </div></div>
                """;

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, ExportParams.builder().documentType(DocumentType.LIVE_REPORT).build());

        assertTrue(document.select("div.pdf-exporter-page-break").isEmpty());
        assertTrue(document.select("div.sbb_page_break").isEmpty());
    }

    @Test
    void processPageBreakWidgetsUsesConfiguredPaperSizeTest() {
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td class="polarion-rp-column-layout-cell">
                    <div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div>
                    <p>SOME CONTENT</p>
                  </td></tr></tbody></table>
                </div></div>
                """;

        ExportParams exportParams = mock(ExportParams.class);
        when(exportParams.getPaperSize()).thenReturn(PaperSize.LETTER);

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, exportParams);

        Element wrapper = document.selectFirst("div.sbb_page_break");
        assertNotNull(wrapper);
        assertTrue(wrapper.hasClass("landLETTER"), wrapper.className());
    }

    @Test
    void processPageBreakWidgetsDefaultsToA4WhenPaperSizeNullTest() {
        String initialHtml = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td class="polarion-rp-column-layout-cell">
                    <div class="pdf-exporter-page-break"></div>
                    <p>SOME CONTENT</p>
                  </td></tr></tbody></table>
                </div></div>
                """;

        ExportParams exportParams = mock(ExportParams.class);
        when(exportParams.getPaperSize()).thenReturn(null);

        Document document = JSoupUtils.parseHtml(initialHtml);
        processor.processPageBreakWidgets(document, exportParams);

        Element wrapper = document.selectFirst("div.sbb_page_break");
        assertNotNull(wrapper);
        assertTrue(wrapper.hasClass("portA4"), wrapper.className());
    }

    @Test
    void processHtmlForPDFAppliesPageBreakWidgetForLiveReport() {
        // Drives the full pipeline so the page-break step wired into the LIVE_REPORT branch of processHtmlForPDF runs
        String html = """
                <div class="content"><div class="polarion-rpe-view polarion-rpe-pdf polarion-rpe-content">
                  <table class="polarion-rp-column-layout"><tbody><tr><td class="polarion-rp-column-layout-cell">
                    <p>intro</p>
                    <div class="pdf-exporter-page-break pdf-exporter-page-break-landscape"></div>
                    <p>SOME CONTENT</p>
                  </td></tr></tbody></table>
                </div></div>
                """;

        ExportParams exportParams = ExportParams.builder()
                .projectId("test_project")
                .documentType(DocumentType.LIVE_REPORT)
                .language(Language.DE.name())
                .build();

        String result = processor.processHtmlForPDF(html, exportParams, List.of());

        // The marker is consumed and the following content ends up in a body-level landscape section
        assertFalse(result.contains("pdf-exporter-page-break"), result);
        assertTrue(result.contains("sbb_page_break"), result);
        assertTrue(result.contains("landA4"), result);
        assertTrue(result.contains("SOME CONTENT"), result);
    }

    private ExportParams getExportParams() {
        return ExportParams.builder()
                .projectId("test_project")
                .documentType(DocumentType.LIVE_DOC)
                .language(Language.DE.name())
                .build();
    }

}
