package ch.sbb.polarion.extension.pdf_exporter.util;

import ch.sbb.polarion.extension.generic.regex.RegexMatcher;
import ch.sbb.polarion.extension.generic.settings.NamedSettings;
import ch.sbb.polarion.extension.generic.settings.SettingId;
import ch.sbb.polarion.extension.generic.util.HtmlUtils;
import ch.sbb.polarion.extension.pdf_exporter.constants.CssProp;
import ch.sbb.polarion.extension.pdf_exporter.constants.HtmlTag;
import ch.sbb.polarion.extension.pdf_exporter.constants.HtmlTagAttr;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ConversionParams;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.DocumentType;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ExportParams;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.Orientation;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.PaperSize;
import ch.sbb.polarion.extension.pdf_exporter.settings.LocalizationSettings;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.PageWidthAdjuster;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.Hyphenation;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.LongWordsAdjuster;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.TableAnalyzer;
import ch.sbb.polarion.extension.pdf_exporter.util.adjuster.TableRowsAdjuster;
import ch.sbb.polarion.extension.pdf_exporter.util.exporter.PageBreakPaperSize;
import ch.sbb.polarion.extension.pdf_exporter.util.html.HtmlLinksHelper;
import com.helger.css.decl.CSSDeclarationList;
import com.helger.css.property.ECSSProperty;
import com.helger.css.propertyvalue.CCSSValue;
import com.polarion.alm.shared.util.StringUtils;
import lombok.SneakyThrows;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

import static ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.DocumentType.*;
import static ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants.*;

public class HtmlProcessor {

    private static final String WORK_ITEM_ATTRIBUTE_TABLE = "table.polarion-dle-workitem-fields-end-table";

    /** What prints without any text of its own. */
    private static final String PRINTED_WITHOUT_TEXT = "img, svg, object, embed, iframe, video, table, hr, canvas";

    /** What Polarion puts between the ID of a linked work item and its title. */
    private static final String LINK_TITLE_DASH = " - ";
    private static final String DIV_START_TAG = "<div>";
    /** The class of a section a page break makes, in the orientation of its pages. */
    private static final String PAGE_BREAK_SECTION_CLASS = "sbb_page_break";
    private static final String DIV_END_TAG = "</div>";
    private static final String SPAN_END_TAG = "</span>";
    private static final String COMMENT_START = "[span";
    private static final String COMMENT_END = "[/span]";
    private static final String DOLLAR_SIGN = "$";
    private static final String DOLLAR_ENTITY = "&dollar;";
    private static final String ROWSPAN_ATTR = "rowspan";
    private static final String RIGHT_ALIGNMENT_MARGIN = "auto 0px auto auto";
    private static final String EMPTY_FIELD_TITLE = "This field is empty";
    private static final String URL_PROJECT_ID_PREFIX = "/polarion/#/project/";
    private static final String URL_WORK_ITEM_ID_PREFIX = "workitem?id=";
    private static final String WIKI_PATH_PREFIX = "wiki/";
    private static final String WORK_ITEM_ID_IN_WIKI_PATH_PREFIX = "?selection=";
    private static final String POLARION_URL_MARKER = "/polarion/#";
    private static final String TABLE_OF_FIGURES_ANCHOR_ID_PREFIX = "dlecaption_";

    private static final String UNSUPPORTED_DOCUMENT_TYPE = "Unsupported document type: %s";
    private static final String PD4ML_TOC_TAG_PATTERN = "(<pd4ml:toc[^>/]*)/?>(?!</pd4ml:toc>)";
    private static final String PD4ML_TOC_CLOSE_TAG_REPLACEMENT = "$1></pd4ml:toc>";
    // Polarion 2612 renders the TOC macro for PDF as this anchor instead of <pd4ml:toc>
    private static final String POLARION_TOC_ANCHOR_PATTERN = "<p>\\s*<a name=\"polarion-toc\">\\s*</a>\\s*</p>";
    private static final String POLARION_TOC_ANCHOR_REPLACEMENT = "<pd4ml:toc numlen=\"4\"></pd4ml:toc><br/>";

    private final FileResourceProvider fileResourceProvider;
    private final LocalizationSettings localizationSettings;
    private final HtmlLinksHelper httpLinksHelper;

    public HtmlProcessor(FileResourceProvider fileResourceProvider, LocalizationSettings localizationSettings, HtmlLinksHelper httpLinksHelper) {
        this.fileResourceProvider = fileResourceProvider;
        this.localizationSettings = localizationSettings;
        this.httpLinksHelper = httpLinksHelper;
    }

    public String processHtmlForPDF(@NotNull String html, @NotNull ExportParams exportParams, @NotNull List<String> selectedRoleEnumValues) {
        return processHtmlForPDF(html, exportParams, selectedRoleEnumValues, null);
    }

    public String processHtmlForPDF(@NotNull String html, @NotNull ExportParams exportParams, @NotNull List<String> selectedRoleEnumValues, @Nullable PdfGenerationLog generationLog) {
        return processHtmlForPDF(html, exportParams, selectedRoleEnumValues, Hyphenation.NONE, generationLog);
    }

    /**
     * @param hyphenation the language of the document, in which its tables hyphenate their long words of letters, and
     *                    the rules of the CSS which turn hyphenation off
     */
    public String processHtmlForPDF(@NotNull String html, @NotNull ExportParams exportParams, @NotNull List<String> selectedRoleEnumValues, @NotNull Hyphenation hyphenation, @Nullable PdfGenerationLog generationLog) {
        return processHtmlForPDF(html, exportParams, selectedRoleEnumValues, hyphenation, PageLayout.NONE, generationLog);
    }

    /**
     * @param pageLayout what the CSS of the export says of the page which fitting the content to it needs: the rules which
     *                   make a table header taller, and the height a page leaves its content
     */
    @SuppressWarnings("java:S3776")
    public String processHtmlForPDF(@NotNull String html, @NotNull ExportParams exportParams, @NotNull List<String> selectedRoleEnumValues, @NotNull Hyphenation hyphenation,
                                    @NotNull PageLayout pageLayout, @Nullable PdfGenerationLog generationLog) {
        if (exportParams.getDocumentType() == BASELINE_COLLECTION) {
            // Unsupported document type
            throw new IllegalArgumentException(UNSUPPORTED_DOCUMENT_TYPE.formatted(exportParams.getDocumentType()));
        }

        // I. FIRST SECTION - manipulate HTML as a String. These changes are either not possible or not made easier with JSoup
        // ----------------

        // Replace all dollar-characters in HTML document before applying any regular expressions, as it has special meaning there
        html = encodeDollarSigns(html);

        // Remove all <pd4ml:page> tags which only have meaning for PD4ML library which we are not using.
        html = removePd4mlPageTags(html);

        // Change path of enum images from internal Polarion to publicly available
        html = html.replace("/ria/images/enums/", "/icons/default/enums/");

        // Was noticed that some externally imported/pasted elements (at this moment tables) contain strange extra block like
        // <div style="clear:both;"> with the duplicated content inside.
        // Potential fix below is simple: just hide these blocks.
        html = html.replace("style=\"clear:both;\"", "style=\"clear:both;display:none;\"");

        // fix HTML adding closing tag for <pd4ml:toc> - JSoup requires it
        html = sanitizeHtmlForToc(html);

        if (exportParams.getRenderComments() != null) {
            html = processComments(html);
        }

        // II. SECOND SECTION - manipulate HTML as a JSoup document. These changes are vice versa fulfilled easier with JSoup.
        // ----------------

        String htmlForParsing = html;
        Document document = timedIfNotNull(generationLog, "Parse HTML with JSoup", () -> JSoupUtils.parseHtml(htmlForParsing));

        // From Polarion perspective h1 - is a document title, h2 are h1 heading etc. We are making such headings' uplifting here
        timedIfNotNull(generationLog, "Adjust document headings", () -> adjustDocumentHeadings(document));

        // Polarion ends a document with an empty paragraph, which prints nothing and can take a page of its own
        timedIfNotNull(generationLog, "Cut trailing empty paragraphs", () -> cutTrailingEmptyParagraphs(document));

        // Cut empty chapters if explicitly requested by user
        boolean emptyChaptersCut = exportParams.isCutEmptyChapters() && timedIfNotNull(generationLog, "Cut empty chapters", () -> cutEmptyChapters(document));
        // Leave only chapters explicitly selected by user
        boolean notNeededChaptersCut = exportParams.getChapters() != null && timedIfNotNull(generationLog, "Cut not needed chapters", () -> cutNotNeededChapters(document, exportParams.getChapters()));
        boolean chaptersCut = emptyChaptersCut || notNeededChaptersCut;

        if (exportParams.getDocumentType() == LIVE_DOC || exportParams.getDocumentType() == WIKI_PAGE) {
            // Moves WorkItem content out of table wrapping it
            timedIfNotNull(generationLog, "Remove page break avoids", () -> removePageBreakAvoids(document, pageOf(exportParams)));

            // Fixes nested HTML lists structure
            timedIfNotNull(generationLog, "Fix nested lists", () -> fixNestedLists(document));

            // Localize enumeration values
            timedIfNotNull(generationLog, "Localize enums", () -> localizeEnums(document, exportParams));

            timedIfNotNull(generationLog, "Renumber captions", () -> renumberCaptions(document));

            timedIfNotNull(generationLog, "Add table of figures", () -> addTableOfFigures(document));
        }

        if (exportParams.getDocumentType() == LIVE_REPORT || exportParams.getDocumentType() == TEST_RUN) {
            // Searches for div containing 'Reported by' text and adjusts its styles
            timedIfNotNull(generationLog, "Adjust reported by", () -> adjustReportedBy(document));

            // Cuts "Export To PDF" button from report's content
            timedIfNotNull(generationLog, "Cut export to PDF button", () -> cutExportToPdfButton(document));

            // Remove "float: left;" style definition from tables
            timedIfNotNull(generationLog, "Remove float left from reports", () -> removeFloatLeftFromReports(document));

            // Replaces fixed width value of report tables by relative one
            timedIfNotNull(generationLog, "Adjust column width in reports", () -> adjustColumnWidthInReports(document));

            // Turns PageBreakWidget markers into body-level orientation sections (orientation can't be set from inside
            // the widget's table cell, so the content following a marker is lifted out to report-content level)
            timedIfNotNull(generationLog, "Process page break widgets", () -> processPageBreakWidgets(document, exportParams));
        }

        // Polarion doesn't place table rows with th-tags into thead, placing them in table's tbody, which is wrong as table header won't
        // repeat on each next page if table is split across multiple pages. We are fixing this moving such rows into thead.
        timedIfNotNull(generationLog, "Fix table heads", () -> fixTableHeads(document));

        // If on next step we placed into thead rows which contain rowspan > 1 and this "covers" rows which are still in tbody, we are fixing
        // this here, moving such rows also in thead
        timedIfNotNull(generationLog, "Fix table head rowspan", () -> fixTableHeadRowspan(document));

        // Images with styles and "display: block" are searched here. For such images we do following: wrap them into div with text-align style
        // and value "right" if image margin is "auto 0px auto auto" or "center" otherwise.
        timedIfNotNull(generationLog, "Adjust image alignment", () -> adjustImageAlignment(document));

        // Polarion's icons beside a link have no alt, which a tagged PDF takes for a picture without a description
        timedIfNotNull(generationLog, "Describe Polarion icons", () -> describePolarionIcons(document));

        // Adjusts WorkItem attributes tables to stretch to full page width for better usage of page space and better readability.
        // Also changes absolute widths of normal table cells from absolute values to "auto" if "Fit tables and images to page" is on
        timedIfNotNull(generationLog, "Adjust cell width", () -> adjustCellWidth(document, exportParams));

        // ----
        // This sequence is important! We need first filter out Linked WorkItems and only then cut empty attributes,
        // cause after filtering Linked WorkItems can become empty. Also cutting local URLs should happen afterwards
        // as filtering workitems relies among other on anchors.
        if (!selectedRoleEnumValues.isEmpty()) {
            timedIfNotNull(generationLog, "Filter tabular linked work items", () -> filterTabularLinkedWorkItems(document, selectedRoleEnumValues));
            timedIfNotNull(generationLog, "Filter non-tabular linked work items", () -> filterNonTabularLinkedWorkItems(document, selectedRoleEnumValues));
        }
        if (exportParams.isCutEmptyWIAttributes()) {
            timedIfNotNull(generationLog, "Cut empty WI attributes", () -> cutEmptyWIAttributes(document));
        }
        timedIfNotNull(generationLog, "Keep link IDs with their dash", () -> keepLinkIdsWithTheirDash(document));
        // Rewrites Polarion Work Item hyperlinks so that they become intra-document anchor links.
        timedIfNotNull(generationLog, "Rewrite Polarion URLs", () -> rewritePolarionUrls(document));
        if (exportParams.isCutLocalUrls()) {
            timedIfNotNull(generationLog, "Cut local URLs", () -> cutLocalUrls(document));
        }
        // ----

        timedIfNotNull(generationLog, "Generate table of content", () -> getTocGenerator(exportParams.getDocumentType()).addTableOfContent(document));

        boolean customPageBreaks = hasCustomPageBreaks(html);
        // The page break widgets of a Live Report print their sections on named pages, the rest on the page every page is
        PageLayout printedOn = document.select("div." + PAGE_BREAK_SECTION_CLASS).isEmpty() ? pageLayout : pageLayout.on(PageLayout.Pages.EITHER_PAGE);
        if (exportParams.isFitToPage() && !customPageBreaks) {
            // ---- BOOKMARK 1
            // In case of custom page breaks adjustContentToFitPage() will be called separately for each HTML block between
            // page breaks separately (see BOOKMARK 2 below), as paper orientation can be changed by page break
            timedIfNotNull(generationLog, "Adjust content to fit page", () -> adjustContentToFitPage(document, exportParams, printedOn));
            // ----
        }
        timedIfNotNull(generationLog, "Break long words in table cells", () -> LongWordsAdjuster.addBreakPoints(document, hyphenation));
        // Page breaks print every area on a page of its own name (see processPageBrakes), fitted to the page or not
        PageLayout rowsPrintedOn = customPageBreaks ? pageLayout.on(PageLayout.Pages.NAMED_PAGE) : printedOn;
        timedIfNotNull(generationLog, "Keep table rows whole", () -> keepTableRowsWholeUnlessFittedBetweenPageBreaks(document, exportParams, customPageBreaks, rowsPrintedOn));
        // Last, as the text of a cell decides how the steps above treat it, and the layer is not the text of its cell. Fitted
        // between page breaks, a block is fitted to its page below, and its formulas get their text after it (BOOKMARK 2)
        if (!(exportParams.isFitToPage() && customPageBreaks)) {
            timedIfNotNull(generationLog, "Lay formula text over formulas", () -> FormulaTextLayer.addTo(document, exportParams.getPdfVariant()));
        }

        html = document.body().html();

        // Jsoup may convert &dollar; back to $ in some cases, so we need to replace it again
        html = encodeDollarSigns(html);

        String htmlBeforeBase64 = html;
        html = timedIfNotNull(generationLog, "Encode resources as Base64", () -> replaceResourcesAsBase64Encoded(htmlBeforeBase64));

        if (hasCustomPageBreaks(html)) {
            // ---- BOOKMARK 2
            // processPageBrakes() contains its own adjustContentToFitPage() calls, see BOOKMARK 1 for same logic without custom page breaks
            String htmlBeforePageBreaks = html;
            html = timedIfNotNull(generationLog, "Process page breaks", () -> processPageBrakes(htmlBeforePageBreaks, exportParams, pageLayout, chaptersCut));
            // ----
        }

        // Do not change this entry order, '&nbsp;' can be used in the logic above, so we must cut them off as the last step
        html = cutExtraNbsp(html);
        return html;
    }

    public static @NotNull String sanitizeHtmlForToc(@NotNull String html) {
        // Add a closing tag for both self-closing tags (e.g., <pd4ml:toc/>, <pd4ml:toc attr="val"/>) and unclosed tags (e.g., <pd4ml:toc>).
        // Do not add a closing tag if one already exists (e.g., <pd4ml:toc></pd4ml:toc>).
        return html.replaceAll(POLARION_TOC_ANCHOR_PATTERN, POLARION_TOC_ANCHOR_REPLACEMENT)
                .replaceAll(PD4ML_TOC_TAG_PATTERN, PD4ML_TOC_CLOSE_TAG_REPLACEMENT);
    }

    @NotNull
    @VisibleForTesting
    static String removePd4mlPageTags(@NotNull String html) {
        // The tag alone: a quoted value may contain '>', and the content after the tag stays
        return RegexMatcher.get("<pd4ml:page(?:[^>\"]|\"[^\"]*\")*>").removeAll(html);
    }

    /**
     * Escapes dollar signs in HTML to prevent them from being interpreted as regex special characters.
     * Should be called after Jsoup parsing operations that may convert &dollar; back to $.
     *
     * @param html HTML content to escape
     * @return HTML with dollar signs replaced by &dollar; entity
     */
    @NotNull
    private String encodeDollarSigns(@NotNull String html) {
        return html.replace(DOLLAR_SIGN, DOLLAR_ENTITY);
    }

    /**
     * Drops the empty paragraphs a document ends with. Polarion ends a document with one, a line break alone, which prints
     * nothing but takes a line: after a table or an image which fills the last page, a page of its own, blank.
     */
    @VisibleForTesting
    void cutTrailingEmptyParagraphs(@NotNull Document document) {
        Elements paragraphs = document.body().select(HtmlTag.P);
        for (int index = paragraphs.size() - 1; index >= 0; index--) {
            Element paragraph = paragraphs.get(index);
            if (!isEmptyParagraph(paragraph) || hasContentAfter(paragraph, document.body())) {
                return;
            }
            paragraph.remove();
        }
    }

    /** Whether the paragraph prints nothing: no text but spaces, no element but line breaks, and no background or border of its own. */
    private static boolean isEmptyParagraph(@NotNull Element paragraph) {
        return paragraph.text().replace('\u00A0', ' ').isBlank()
                && paragraph.select("*").stream().allMatch(element -> element == paragraph || HtmlTag.BR.equals(element.tagName()))
                && JSoupUtils.isVisuallyEmpty(paragraph);
    }

    /** Whether anything which prints follows the element up to the end of the body. */
    private static boolean hasContentAfter(@NotNull Element element, @NotNull Element body) {
        for (Element current = element; current != null && current != body; current = current.parent()) {
            for (Node next = current.nextSibling(); next != null; next = next.nextSibling()) {
                if (next instanceof TextNode text && !text.isBlank()
                        || next instanceof Element following && (!following.text().isBlank() || !following.select(PRINTED_WITHOUT_TEXT).isEmpty())) {
                    return true;
                }
            }
        }
        return false;
    }

    @VisibleForTesting
    boolean cutEmptyChapters(@NotNull Document document) {
        // 'Empty chapter' is a heading tag which doesn't have any visible content "under it",
        // i.e. there are only not visible or whitespace elements between itself and next heading of same/higher level or end of parent/document.

        // Process from lowest to highest priority (h6 to h1), otherwise logic can be broken
        boolean chaptersCut = false;
        for (int headingLevel = H_TAG_MIN_PRIORITY; headingLevel >= 1; headingLevel--) {
            chaptersCut |= removeEmptyHeadings(document, headingLevel);
        }
        return chaptersCut;
    }

    /** Removes the empty headings of the level, and tells whether there were any. */
    private boolean removeEmptyHeadings(@NotNull Document document, int headingLevel) {
        List<Element> headingsToRemove = JSoupUtils.selectEmptyHeadings(document, headingLevel);
        for (Element heading : headingsToRemove) {

            // In addition to removing heading itself, remove all following empty siblings until next heading, but not comments as they can have special meaning
            // We don't check additionally if sibling is empty, because if a heading was selected for removal there are only empty siblings under it
            Node nextSibling = heading.nextSibling();
            while (nextSibling != null) {
                if (JSoupUtils.isHeading(nextSibling)) {
                    break;
                } else {
                    Node siblingToRemove = nextSibling instanceof Comment ? null : nextSibling;
                    nextSibling = nextSibling.nextSibling();
                    if (siblingToRemove != null) {
                        siblingToRemove.remove();
                    }
                }
            }

            heading.remove();
        }
        return !headingsToRemove.isEmpty();
    }

    /** Leaves only the selected chapters, and tells whether any other was there to cut. */
    @VisibleForTesting
    boolean cutNotNeededChapters(@NotNull Document document, @NotNull List<String> selectedChapters) {
        List<ChapterInfo> chapters = getChaptersInfo(document, selectedChapters);

        // Process chapters to remove unwanted ones
        for (ChapterInfo currentChapter : chapters) {
            if (!currentChapter.shouldKeep()) {
                // Remember parent element for possible future usage
                Element parent = currentChapter.heading().parent();

                // Collect the marks of the first page break in the block to remove
                List<Comment> topPageBreakComments = collectPageBreakComments(currentChapter);

                Node nextChapterNode = removeChapter(currentChapter);

                // Re-insert page break comments at the position where the block was removed
                if (nextChapterNode != null) {
                    // Insert before the next H1
                    for (Comment pageBreak : topPageBreakComments) {
                        nextChapterNode.before(pageBreak);
                    }
                } else if (parent != null) {
                    // Otherwise insert at the end of parent
                    for (Comment pageBreak : topPageBreakComments) {
                        parent.appendChild(pageBreak);
                    }
                }
            }
        }
        return chapters.stream().anyMatch(chapter -> !chapter.shouldKeep());
    }

    @NotNull
    private List<ChapterInfo> getChaptersInfo(@NotNull Document document, @NotNull List<String> selectedChapters) {
        List<ChapterInfo> chapters = new ArrayList<>();

        for (Element h1 : document.select(HtmlTag.H1)) {
            boolean shouldKeep = false;

            // Extract chapter number from the h1 structure: <h1><span><span>NUMBER</span></span>...</h1>
            Elements innerSpans = h1.select("span > span");
            if (!innerSpans.isEmpty()) {
                String chapterNumber = Objects.requireNonNull(innerSpans.first()).text();
                shouldKeep = selectedChapters.contains(chapterNumber);
            }
            chapters.add(new ChapterInfo(h1, shouldKeep));
        }
        return chapters;
    }

    /**
     * Collects top PAGE_BREAK related comments starting from current to next chapter (H1 elements)
     */
    @NotNull
    private List<Comment> collectPageBreakComments(@NotNull ChapterInfo currentChapter) {
        List<Comment> topPageBreakComments = new ArrayList<>();
        Node current = currentChapter.heading().nextSibling();

        // Traverse siblings until we reach the next h1 or end of siblings
        while (current != null && !JSoupUtils.isH1(current) && !JSoupUtils.containsH1(current)) {
            // Collect top PAGE_BREAK comments at current level
            collectPageBreakComments(current, topPageBreakComments);
            current = current.nextSibling();
        }

        return topPageBreakComments;
    }

    /**
     * Recursively collects top PAGE_BREAK related comments from an element and its descendants,
     * but only first 2 of them: <!--PAGE_BREAK--> and next to it like <!--PORTRAIT_ABOVE--> (see {@link ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants}) for the full list,
     * and the paper size which a page break names next to its orientation, if it names one: the rest won't be relevant as they
     * belong to removed content.
     */
    private void collectPageBreakComments(@NotNull Node node, @NotNull List<Comment> topPageBreakComments) {
        if (topPageBreakComments.size() < 2) {
            if (node instanceof Comment comment && isPageBreakComment(comment)) {
                topPageBreakComments.add(new Comment(comment.getData()));
                if (topPageBreakComments.size() == 2 && comment.nextSibling() instanceof Comment paperSize && PageBreakPaperSize.isMark(paperSize)) {
                    topPageBreakComments.add(new Comment(paperSize.getData()));
                }
            } else if (node instanceof Element element) {
                for (Node child : element.childNodes()) {
                    collectPageBreakComments(child, topPageBreakComments);
                }
            }
        }
    }

    @VisibleForTesting
    boolean isPageBreakComment(@NotNull Comment comment) {
        String commentData = comment.getData();
        return commentData.equals(PAGE_BREAK)
                || commentData.equals(LANDSCAPE_ABOVE)
                || commentData.equals(PORTRAIT_ABOVE)
                || commentData.equals(ROTATE_BELOW)
                || commentData.equals(RESET_BELOW)
                || commentData.equals(BREAK_BELOW);
    }

    @Nullable
    private Node removeChapter(@NotNull ChapterInfo currentChapter) {
        Node current = currentChapter.heading();
        Node nextChapterNode = null; // Can return null if no next chapter found

        // Remove chapter itself and all siblings between it and next h1-tag
        while (current != null) {
            Node next = current.nextSibling();
            current.remove();

            // Check if next sibling is H1
            if (next != null && (JSoupUtils.isH1(next) || JSoupUtils.containsH1(next))) {
                nextChapterNode = next;
                break;
            }

            current = next;
        }

        return nextChapterNode;
    }

    @VisibleForTesting
    void fixTableHeads(@NotNull Document document) {
        Elements tables = document.select(HtmlTag.TABLE);
        for (Element table : tables) {
            List<Element> headerRows = JSoupUtils.getRowsWithHeaders(table);
            if (headerRows.isEmpty()) {
                continue;
            }

            Element header = table.selectFirst(HtmlTag.THEAD);
            if (header == null) {
                header = new Element(HtmlTag.THEAD);
                table.prependChild(header);
            }

            for (Element headerRow : headerRows) {
                // Parent of each header row can't be null as we got them as child nodes of a table
                if (!Objects.requireNonNull(headerRow.parent()).tagName().equals(HtmlTag.THEAD)) {
                    // Header row is located not in thead - moving it there
                    headerRow.remove();
                    header.appendChild(headerRow);
                }
            }
        }
    }

    /**
     * Fixes malformed tables where thead contains single one row which cells has rowspan attribute greater than 1.
     * Such cells semantically extend beyond the thead boundary, which causes incorrect table rendering.
     * This method extends thead by moving rows from tbody into thead to match the rowspan values.
     */
    @VisibleForTesting
    public void fixTableHeadRowspan(@NotNull Document document) {
        Elements tables = document.select(HtmlTag.TABLE);

        for (Element table : tables) {
            Element thead = table.selectFirst(HtmlTag.THEAD);
            if (thead != null) {
                Element headRow = getHeadRow(thead);
                if (headRow != null) {
                    int maxRowspan = getMaxRowspan(headRow);
                    // If all cells have rowspan=1 or no rowspan, nothing to fix
                    if (maxRowspan <= 1) {
                        continue;
                    }

                    List<Element> tbodyRows = JSoupUtils.getBodyRows(table);

                    // Move (maxRowspan - 1) rows from tbody to thead
                    int rowsToMove = Math.min(maxRowspan - 1, tbodyRows.size());
                    for (int i = 0; i < rowsToMove; i++) {
                        Element rowToMove = tbodyRows.get(i);
                        rowToMove.remove();
                        thead.appendChild(rowToMove);
                    }
                }
            }
        }
    }

    private Element getHeadRow(@NotNull Element thead) {
        Elements theadRows = thead.select("> tr");
        if (theadRows.size() != 1) {
            return null;
        }
        return theadRows.first();
    }

    private int getMaxRowspan(@NotNull Element headRow) {
        Elements cells = headRow.select("> th, > td");
        int maxRowspan = 1;

        // Find the maximum rowspan value
        for (Element cell : cells) {
            if (cell.hasAttr(ROWSPAN_ATTR)) {
                try {
                    int rowspan = Integer.parseInt(cell.attr(ROWSPAN_ATTR));
                    if (rowspan > maxRowspan) {
                        maxRowspan = rowspan;
                    }
                } catch (NumberFormatException e) {
                    // Ignore invalid rowspan values
                }
            }
        }
        return maxRowspan;
    }

    private void adjustDocumentHeadings(@NotNull Document document) {
        Elements headings = document.select("h1, h2, h3, h4, h5, h6");

        for (Element heading : headings) {
            if (JSoupUtils.isH1(heading)) {
                heading.tagName(HtmlTag.DIV);
                heading.addClass("title");
            } else {
                int level = heading.tagName().charAt(1) - '0';
                int newLevel = (int) Math.clamp((long) level - 1, 1L, 6L);
                heading.tagName("h" + newLevel);
            }
        }

        // Polarion uses <div class="heading-N"> for heading levels beyond h6 (levels 7-30).
        // Convert these to proper h6 tags so they are treated as headings in the export.
        convertDivHeadingsToHtmlHeadings(document);
    }

    private void convertDivHeadingsToHtmlHeadings(@NotNull Document document) {
        StringBuilder selector = new StringBuilder();
        for (int i = H_TAG_MIN_PRIORITY + 1; i <= H_TAG_MAX_LEVEL; i++) {
            if (!selector.isEmpty()) {
                selector.append(", ");
            }
            selector.append("div.heading-").append(i);
        }
        Elements divHeadings = document.select(selector.toString());

        for (Element divHeading : divHeadings) {
            divHeading.tagName("h" + H_TAG_MIN_PRIORITY);
        }
    }

    /**
     * Gives the icons Polarion draws without an {@code alt} their {@code title} as one, or an empty one where they have
     * none. An icon with a title says something of its own, as the marker of a suspect link; one without repeats the
     * link it stands in, as the type of a work item or a document, so it is decorative. Without an {@code alt}, HTML
     * takes either for a picture of content which lacks a description, and a tagged PDF variant names it a figure
     * without an alternative text (PDF/UA-1, 7.3).
     */
    @VisibleForTesting
    void describePolarionIcons(@NotNull Document document) {
        for (Element icon : document.select("img.polarion-Icons:not([alt])")) {
            icon.attr(HtmlTagAttr.ALT, icon.attr(HtmlTagAttr.TITLE));
        }
    }

    @VisibleForTesting
    @SuppressWarnings("java:S135") //multiple continues for early-exit guard clauses
    void adjustImageAlignment(@NotNull Document document) {
        Elements images = document.select(HtmlTag.IMG);
        for (Element image : images) {
            if (image.hasAttr(HtmlTagAttr.STYLE)) {
                String style = image.attr(HtmlTagAttr.STYLE);
                CSSDeclarationList cssStyles = parseCss(style);

                String displayValue = CssUtils.getPropertyValue(cssStyles, ECSSProperty.DISPLAY);
                if (!CCSSValue.BLOCK.equals(displayValue)) {
                    continue;
                }

                // Formula images already have correct block/centering styles from Polarion,
                // wrapping them in an extra <div> disrupts the text flow around them
                if (image.hasClass("polarion-rte-formula")) {
                    continue;
                }

                wrapImageWithAlignment(document, image, cssStyles);
            }
        }
    }

    private void wrapImageWithAlignment(@NotNull Document document, @NotNull Element image, @NotNull CSSDeclarationList cssStyles) {
        String marginValue = CssUtils.getPropertyValue(cssStyles, ECSSProperty.MARGIN);
        String alignment = RIGHT_ALIGNMENT_MARGIN.equals(marginValue) ? CCSSValue.RIGHT : CCSSValue.CENTER;

        Element wrapper = new Element(HtmlTag.DIV);
        wrapper.attr(HtmlTagAttr.STYLE, CssUtils.declaration(ECSSProperty.TEXT_ALIGN, alignment));

        Element previousSibling = image.previousElementSibling();
        if (previousSibling != null) {
            previousSibling.after(wrapper);
        } else {
            Objects.requireNonNullElse(image.parent(), document.body()).prependChild(wrapper);
        }
        image.remove();
        wrapper.appendChild(image);
    }

    @VisibleForTesting
    void adjustCellWidth(@NotNull Document document, @NotNull ExportParams exportParams) {
        if (exportParams.isFitToPage()) {
            autoCellWidth(document);
        }

        Elements wiAttrTables = document.select(WORK_ITEM_ATTRIBUTE_TABLE);
        for (Element table : wiAttrTables) {
            // Fitted to the page, the columns keep the widths below whatever a cell holds: a picture the editor states wider
            // than the page is then fitted to the column of the values, instead of taking the room of the labels (#1160).
            // The widths then hold the padding of a cell too, which a fixed layout would otherwise add to the table.
            boolean fixed = exportParams.isFitToPage();
            table.attr(HtmlTagAttr.STYLE, fixed ? "width: 100%; table-layout: fixed" : "width: 100%");
            String cellSizing = fixed ? "; box-sizing: border-box" : "";

            Elements attrNameCells = table.select("td.polarion-dle-workitem-fields-end-table-label");
            for (Element attrNameCell : attrNameCells) {
                attrNameCell.attr(HtmlTagAttr.STYLE, "width: 20%" + cellSizing);
            }

            Elements attrNameValues = table.select("td.polarion-dle-workitem-fields-end-table-value");
            for (Element attrNameValue : attrNameValues) {
                attrNameValue.attr(HtmlTagAttr.STYLE, "width: 80%" + cellSizing);
            }
        }
    }

    private void autoCellWidth(@NotNull Document document) {
        // Searches for <td> or <th> elements of regular tables whose width in styles specified not in percentage.
        // If they contain absolute values we replace them with auto, otherwise tables containing them can easily go outside boundaries of a page.
        Elements cells = document.select(HtmlTag.TH + ", " + HtmlTag.TD);
        for (Element cell : cells) {
            if (cell.hasAttr(HtmlTagAttr.STYLE)) {
                String style = cell.attr(HtmlTagAttr.STYLE);
                CSSDeclarationList cssStyles = parseCss(style);

                String widthValue = CssUtils.getPropertyValue(cssStyles, ECSSProperty.WIDTH);
                if (!widthValue.isEmpty() && !widthValue.contains("%")) {
                    CssUtils.setPropertyValue(cssStyles, ECSSProperty.WIDTH, CCSSValue.AUTO);
                    cell.attr(HtmlTagAttr.STYLE, cssStyles.getAsCSSString());
                }
            }
        }
    }

    /**
     * Polarion prints a link to a work item as its icon, its ID, and " - " before its title. The title may wrap, but a
     * column as narrow as the ID would leave the dash alone on the next line. The dash joins the ID, which never wraps.
     */
    @VisibleForTesting
    void keepLinkIdsWithTheirDash(@NotNull Document document) {
        for (Element title : document.select("a.polarion-Hyperlink > span")) {
            Element id = title.previousElementSibling();
            if (id != null && HtmlTag.SPAN.equals(id.tagName()) && id.children().isEmpty()
                    && title.childNodeSize() > 0 && title.childNode(0) instanceof TextNode text && text.getWholeText().startsWith(LINK_TITLE_DASH)) {
                text.text(text.getWholeText().substring(LINK_TITLE_DASH.length() - 1));
                // The dash keeps the color of the title, which the ID does not share
                Element idWithDash = new Element(HtmlTag.SPAN).attr(HtmlTagAttr.STYLE, CssUtils.declaration(ECSSProperty.WHITE_SPACE, CCSSValue.NOWRAP));
                id.before(idWithDash);
                idWithDash.appendChild(id);
                idWithDash.appendElement(HtmlTag.SPAN).text(LINK_TITLE_DASH.stripTrailing());
            }
        }
    }

    @VisibleForTesting
    void cutLocalUrls(@NotNull Document document) {
        // Looks for <a>-tags containing "/polarion/#" in its href attribute or for <a>-tags which href attribute starts with "http" and containing <img>-tag inside of it.
        // Then it moves content of such links outside it and removing links themselves.
        for (Element link : document.select("a[href]")) {
            String href = link.attr(HtmlTagAttr.HREF);
            boolean cutUrl = href.contains(POLARION_URL_MARKER) || JSoupUtils.isImg(link.firstElementChild());
            if (cutUrl) {
                for (Node contentNodes : link.childNodes()) {
                    link.before(contentNodes.clone());
                }
                link.remove();
            }
        }
    }

    @VisibleForTesting
    void rewritePolarionUrls(@NotNull Document document) {
        Set<String> workItemAnchors = document.select("a[id^=work-item-anchor-]").stream()
                .map(Element::id)
                .collect(Collectors.toSet());

        for (Element link : document.select("a[href]")) {
            String href = link.attr(HtmlTagAttr.HREF);

            String afterProject = substringAfter(href, URL_PROJECT_ID_PREFIX);
            String projectId = substringBefore(afterProject, "/", false);
            String workItemId = extractWorkItemId(afterProject);

            if (afterProject == null || projectId == null || workItemId == null) {
                continue;
            }

            workItemId = substringBefore(workItemId, "&", true);
            workItemId = workItemId != null ? substringBefore(workItemId, "#", true) : null;
            if (!StringUtils.isEmpty(workItemId)) {
                String expectedAnchorId = "work-item-anchor-" + projectId + "/" + workItemId;
                if (workItemAnchors.contains(expectedAnchorId)) {
                    link.attr(HtmlTagAttr.HREF, "#" + expectedAnchorId);
                }
            }
        }
    }

    private String extractWorkItemId(@Nullable String afterProject) {
        String workItemId = substringAfter(afterProject, URL_WORK_ITEM_ID_PREFIX);
        if (workItemId != null) {
            return workItemId;
        } else {
            String wikiPath = substringAfter(afterProject, WIKI_PATH_PREFIX);
            return substringAfter(wikiPath, WORK_ITEM_ID_IN_WIKI_PATH_PREFIX);
        }
    }

    @Nullable
    private String substringBefore(@Nullable String str, @NotNull String marker, boolean initialStringIfNotFound) {
        if (str != null && str.contains(marker)) {
            return str.substring(0, str.indexOf(marker));
        } else {
            return initialStringIfNotFound ? str : null;
        }
    }

    @Nullable
    private String substringAfter(@Nullable String str, @NotNull String marker) {
        return str != null && str.contains(marker) ? str.substring(str.indexOf(marker) + marker.length()) : null;
    }

    /**
     * Whether each area between page breaks is printed on a landscape page. The marks next to a page break turn the area
     * above it, and a wiki block turns or resets the area below it.
     */
    static @NotNull List<Boolean> landscapeOfAreas(@NotNull List<String> areas, boolean defaultLandscape) {
        List<Boolean> result = new ArrayList<>();
        boolean landscape = defaultLandscape;
        for (int index = 0; index < areas.size(); index++) {
            String area = areas.get(index);
            String nextArea = index + 1 < areas.size() ? areas.get(index + 1) : null;
            if (nextArea != null && nextArea.startsWith(LANDSCAPE_ABOVE_MARK)) {
                landscape = true;
            } else if (nextArea != null && nextArea.startsWith(PORTRAIT_ABOVE_MARK)) {
                landscape = false;
            } else if (area.startsWith(LANDSCAPE_ABOVE_MARK) || area.startsWith(PORTRAIT_ABOVE_MARK) || area.startsWith(RESET_BELOW_MARK)) {
                landscape = defaultLandscape;
            } else if (area.startsWith(ROTATE_BELOW_MARK)) {
                landscape = !defaultLandscape;
            }
            result.add(landscape);
        }
        return result;
    }

    /**
     * The paper size each area between page breaks is printed on: the one the page break below it names for the section above
     * it (see {@link PageBreakPaperSize}), or the paper size of the export. Unlike the orientation a paper size does not carry
     * on to the areas below: it is the size of one section, and a wiki block names none.
     */
    static @NotNull List<PaperSize> paperSizeOfAreas(@NotNull List<String> areas, PaperSize defaultPaperSize) {
        List<PaperSize> result = new ArrayList<>();
        for (int index = 0; index < areas.size(); index++) {
            PaperSize named = index + 1 < areas.size() ? paperSizeAbove(areas.get(index + 1)) : null;
            result.add(named != null ? named : defaultPaperSize);
        }
        return result;
    }

    /** The paper size which the marks a page break leads the next area with name for the area above it. */
    private static @Nullable PaperSize paperSizeAbove(@NotNull String nextArea) {
        for (String orientationMark : List.of(LANDSCAPE_ABOVE_MARK, PORTRAIT_ABOVE_MARK)) {
            if (nextArea.startsWith(orientationMark)) {
                return PageBreakPaperSize.ofLeadingMark(nextArea.substring(orientationMark.length()));
            }
        }
        return null;
    }

    /**
     * {@link ch.sbb.polarion.extension.pdf_exporter.util.exporter.CustomPageBreakPart} and {@link ch.sbb.polarion.extension.pdf_exporter.util.exporter.CustomWikiBlockPart} insert specific
     * 'marks' into positions where we must place page breaks.
     * The solution below replaces marks with proper html tags and does additional processing.
     */
    @NotNull
    @VisibleForTesting
    String processPageBrakes(@NotNull String html, ExportParams exportParams) {
        return processPageBrakes(html, exportParams, PageLayout.NONE);
    }

    String processPageBrakes(@NotNull String html, ExportParams exportParams, @NotNull PageLayout pageLayout) {
        return processPageBrakes(html, exportParams, pageLayout, false);
    }

    @VisibleForTesting
    @SuppressWarnings("java:S3776")
    String processPageBrakes(@NotNull String html, ExportParams exportParams, @NotNull PageLayout pageLayout, boolean chaptersCut) {
        StringBuilder resultBuf = new StringBuilder();
        LinkedList<String> areas = new LinkedList<>(Arrays.asList(html.split(PAGE_BREAK_MARK)));
        //we start by using global orientation setting
        Iterator<Boolean> landscapeOfAreas = landscapeOfAreas(areas, exportParams.getOrientation() == Orientation.LANDSCAPE).iterator();
        Iterator<PaperSize> paperSizeOfAreas = paperSizeOfAreas(areas, exportParams.getPaperSize()).iterator();
        boolean firstArea = true;

        //the idea here is to wrap areas with different orientation into divs with correspondent class
        while (!areas.isEmpty()) {
            String area = areas.pollFirst();
            String nextArea = areas.isEmpty() ? null : areas.getFirst();
            boolean landscape = landscapeOfAreas.next();
            PaperSize paperSize = paperSizeOfAreas.next();

            // A page break the document ends with leaves an area which shows nothing, and that is not worth a page.
            // Cut chapters leave such areas anywhere. Without a cut any other area is the page the document asks for, blank or not.
            // Whether anything of an area shows is asked of the areas which can be dropped, and of those alone.
            boolean droppableArea = chaptersCut || (areas.isEmpty() && !firstArea);
            if (!(droppableArea && JSoupUtils.isVisuallyEmpty(area))) {
                boolean startsWithWikiBlock = area.startsWith(ROTATE_BELOW_MARK) || area.startsWith(RESET_BELOW_MARK) || area.startsWith(BREAK_BELOW_MARK);
                boolean endsWithWikiBlock = nextArea != null && (nextArea.startsWith(ROTATE_BELOW_MARK) || nextArea.startsWith(RESET_BELOW_MARK) || nextArea.startsWith(BREAK_BELOW_MARK));

                // remove leading comment/mark, and the paper size a page break names next to its orientation (read above)
                area = firstArea ? area : PageBreakPaperSize.withoutLeadingMark(area.substring(area.indexOf(">") + 1));

                // current mark is from wiki block - emulate wiki block opening, otherwise the whole layout will be broken
                if (startsWithWikiBlock) {
                    area = DIV_START_TAG + DIV_START_TAG + area;
                }
                // next mark is from wiki block - now we emulate wiki block closing
                if (endsWithWikiBlock) {
                    area = area + DIV_END_TAG + DIV_END_TAG;
                }

                if (exportParams.isFitToPage()) { //here we can make additional areas processing if needed
                    // A block is fitted to the page it is printed on, which a page break may have turned or resized
                    ConversionParams page = ConversionParams.builder()
                            .paperSize(paperSize)
                            .orientation(landscape ? Orientation.LANDSCAPE : Orientation.PORTRAIT)
                            .build();
                    area = adjustContentToFitPage(area, page, pageLayout.on(PageLayout.Pages.NAMED_PAGE));
                    area = keepTableRowsWhole(area, page, pageLayout.on(PageLayout.Pages.NAMED_PAGE));
                    area = layFormulaText(area, exportParams);
                }

                String orientationClass = (landscape ? "land" : "port") + paperSize;
                if (firstArea) {
                    //instead of wrapping  the first area into div we place on the body specific orientation (IMPORTANT: here we must use page identifiers but luckily in our case they are the same as the class names)
                    //this will prevent weasyprint from creating leading empty page
                    resultBuf.append(String.format("<style>body {page: %s;}</style>%s", orientationClass, area));
                } else {
                    resultBuf.append(String.format("<div class=\"sbb_page_break %s\">%s</div>", orientationClass, area));
                }
            }
            firstArea = false;
        }
        return resultBuf.toString();
    }

    /** Lays the text of the formulas of a block over them, once the block is fitted to its page. */
    private @NotNull String layFormulaText(@NotNull String area, @NotNull ExportParams exportParams) {
        if (!area.contains(FormulaTextLayer.FORMULA_CLASS)) {
            return area;
        }
        // Written out as the fitting wrote the block: not pretty printed, which would change its spaces and its lines
        Document block = JSoupUtils.parseHtml(area);
        FormulaTextLayer.addTo(block, exportParams.getPdfVariant());
        return encodeDollarSigns(block.body().html());
    }

    @VisibleForTesting
    void filterTabularLinkedWorkItems(@NotNull Document document, @NotNull List<String> selectedRoleEnumValues) {
        Elements linkedWorkItemsCells = document.select("td[id='polarion_editor_field=linkedWorkItems']");
        for (Element linkedWorkItemsCell : linkedWorkItemsCells) {
            filterByRoles(linkedWorkItemsCell, selectedRoleEnumValues);
        }
    }

    @VisibleForTesting
    void filterNonTabularLinkedWorkItems(@NotNull Document document, @NotNull List<String> selectedRoleEnumValues) {
        Elements linkedWorkItemsContainers = document.select("span[id='polarion_editor_field=linkedWorkItems']");
        for (Element linkedWorkItemsContainer : linkedWorkItemsContainers) {
            filterByRoles(linkedWorkItemsContainer, selectedRoleEnumValues);
        }
    }

    private void filterByRoles(@NotNull Element linkedWorkItemsContainer, @NotNull List<String> selectedRoleEnumValues) {
        Element nextChild = linkedWorkItemsContainer.firstElementChild();

        List<LinkedWorkitemNodes> linkedWorkitemNodesList = new LinkedList<>();
        while (nextChild != null) {
            LinkedWorkitemNodes linkedWorkitemNodes = extractLinkedWorkItemNodes(nextChild);
            if (linkedWorkitemNodes != null) {
                nextChild = linkedWorkitemNodes.getNextSibling();
                if (!selectedRoleEnumValues.contains(linkedWorkitemNodes.role)) {
                    linkedWorkitemNodes.removeAll();
                } else {
                    linkedWorkitemNodesList.add(linkedWorkitemNodes);
                }
            } else {
                nextChild = null;
            }
        }

        for (int i = 0; i < linkedWorkitemNodesList.size(); i++) {
            if (i < linkedWorkitemNodesList.size() - 1) {
                linkedWorkitemNodesList.get(i).appendComma(); // Separate each group by comma
            } else {
                linkedWorkitemNodesList.get(i).removeBr(); // Remove br-tag after last group
            }
        }
    }

    private LinkedWorkitemNodes extractLinkedWorkItemNodes(@NotNull Element nextChild) {
        Element roleElement = null;
        String role = null;
        if (nextChild.tagName().equals(HtmlTag.DIV)) {
            Element internalElement = nextChild.children().size() == 1 ? nextChild.firstElementChild() : null;
            if (internalElement != null && internalElement.tagName().equals(HtmlTag.SPAN) && !internalElement.text().isBlank()) {
                roleElement = nextChild;
                role = internalElement.text();
            }
        }
        if (roleElement == null) {
            return null; // Not expected elements structure, stop processing
        }

        TextNode colonNode = extractColonNode(roleElement.nextSibling());
        if (colonNode == null) {
            return null; // Not expected elements structure, stop processing
        }

        // A link marked as suspect is rendered with an extra icon element placed between the colon and the linked
        // WorkItem, so it must be skipped over (and removed together with the rest) instead of aborting processing.
        Element suspectElement = extractSuspectElement(colonNode.nextSibling());
        Node nodeAfterColon = suspectElement != null ? suspectElement.nextSibling() : colonNode.nextSibling();

        Element linkedWorkItemElement = extractLinkedWorkItemElement(nodeAfterColon);
        if (linkedWorkItemElement == null) {
            return null; // Not expected elements structure, stop processing
        }

        // There will be no br-tag after last linked WorkItem, so not obligatory
        Element brElement = extractBrElement(linkedWorkItemElement.nextElementSibling());

        Node revisionNode;
        if (brElement != null) {
            revisionNode = extractRevisionNode(brElement.previousSibling());
        } else {
            revisionNode = extractRevisionNode(linkedWorkItemElement.nextSibling());
        }

        return new LinkedWorkitemNodes(role, roleElement, colonNode, suspectElement, linkedWorkItemElement, revisionNode, brElement);
    }

    /**
     * Detects the icon element which Polarion renders for a link marked as suspect. It is recognized structurally:
     * unlike the linked WorkItem element it holds an image and no hyperlink at all.
     */
    @VisibleForTesting
    Element extractSuspectElement(@Nullable Node node) {
        if (node instanceof Element element && element.selectFirst("a.polarion-Hyperlink") == null && element.selectFirst("img") != null) {
            return element;
        } else {
            return null;
        }
    }

    private TextNode extractRevisionNode(Node node) {
        if (node instanceof TextNode textNode && textNode.text().matches("^ *: *\\d+$")) {
            return textNode;
        } else {
            return null;
        }
    }

    private TextNode extractColonNode(@Nullable Node node) {
        if (node instanceof TextNode textNode && textNode.text().contains(":")) {
            return textNode;
        } else {
            return null;
        }
    }

    private Element extractLinkedWorkItemElement(@Nullable Node node) {
        if (node instanceof Element element) {
            return element.select("> a.polarion-Hyperlink").isEmpty() ? null : element;
        } else {
            return null;
        }
    }

    private Element extractBrElement(@Nullable Element element) {
        return element != null && element.tagName().equals(HtmlTag.BR) ? element : null;
    }

    @VisibleForTesting
    void cutEmptyWIAttributes(@NotNull Document document) {
        cutEmptyWIAttributesInTables(document);
        cutEmptyWIAttributesInText(document);
    }

    private void cutEmptyWIAttributesInTables(@NotNull Document document) {
        // Iterates through <td class="polarion-dle-workitem-fields-end-table-value"> elements and if they are empty (no value) removes enclosing them tr-elements.
        // A rich text field holding only a picture has no text and is a value all the same (#1158)
        Elements attributeValueCells = document.select("td.polarion-dle-workitem-fields-end-table-value");
        for (Element attributeValueCell : attributeValueCells) {
            if (attributeValueCell.text().isEmpty() && attributeValueCell.select(PRINTED_WITHOUT_TEXT).isEmpty()) {
                Element parent = attributeValueCell.parent();
                if (parent != null && parent.nodeName().equals(HtmlTag.TR)) {
                    parent.remove();
                }
            }
        }
    }

    private void cutEmptyWIAttributesInText(@NotNull Document document) {
        // Iterates through sequential spans and if second one in this sequence has title="This field is empty", removes such sequence.
        // Finally removes comma separator which and if precedes this sequence
        Elements sequentialSpans = document.select("span > span");
        for (Element span : sequentialSpans) {
            if (EMPTY_FIELD_TITLE.equals(span.attr("title"))) {
                Element parent = span.parent();
                if (parent != null) {
                    Node previousSibling = parent.previousSibling();
                    if (previousSibling instanceof TextNode previousSiblingTextNode && ", ".equals(previousSiblingTextNode.text())) {
                        previousSiblingTextNode.remove();
                    }
                    parent.remove();
                }
            }
        }
    }

    /**
     * @param pageWidth  the width a work item is laid out at
     * @param pageHeight the height of the page a work item kept whole must fit
     */
    void removePageBreakAvoids(@NotNull Document document, int pageWidth, int pageHeight) {
        removePageBreakAvoids(document, table -> pageWidth, table -> pageHeight);
    }

    /** Each work item is measured on the page of the area it is printed in, which a page break may have turned or resized. */
    void removePageBreakAvoids(@NotNull Document document, @NotNull ConversionParams page) {
        List<String> areas = hasCustomPageBreaks(document.body().html()) ? Arrays.asList(document.body().html().split(PAGE_BREAK_MARK)) : List.of("");
        List<Boolean> landscapeOfAreas = landscapeOfAreas(areas, page.getOrientation() == Orientation.LANDSCAPE);
        List<PaperSize> paperSizeOfAreas = paperSizeOfAreas(areas, page.getPaperSize());

        Map<Element, ConversionParams> pageOfTable = new IdentityHashMap<>();
        int[] area = {0};
        NodeTraversor.traverse((node, depth) -> {
            if (node instanceof Comment comment && PAGE_BREAK.equals(comment.getData())) {
                area[0]++;
            } else if (node instanceof Element element && HtmlTag.TABLE.equals(element.tagName())) {
                int index = Math.min(area[0], landscapeOfAreas.size() - 1);
                pageOfTable.put(element, ConversionParams.builder()
                        .paperSize(paperSizeOfAreas.get(index))
                        .orientation(landscapeOfAreas.get(index) ? Orientation.LANDSCAPE : Orientation.PORTRAIT)
                        .build());
            }
        }, document.body());

        removePageBreakAvoids(document,
                table -> PaperSizeUtils.getMaxWidth(pageOfTable.getOrDefault(table, page)),
                table -> PaperSizeUtils.getMaxHeight(pageOfTable.getOrDefault(table, page)));
    }

    private void removePageBreakAvoids(@NotNull Document document, @NotNull ToIntFunction<Element> pageWidth, @NotNull ToIntFunction<Element> pageHeight) {
        // Polarion wraps content of a work item as it is into table's cell with table's styling "page-break-inside: avoid"
        // if it's configured to avoid page breaks:
        //
        // <table style="page-break-inside:avoid;">
        //   <tr>
        //     <td>
        //       <CONTENT>
        //     </td>
        //   </tr>
        // </table>
        //
        // This styling "page-break-inside: avoid" doesn't influence rendering by pd4ml converter,
        // but breaks rendering of tables with help of WeasyPrint. Moreover, this configuration was initially introduced
        // for pd4ml converter because table headers are not repeated at page start when table takes more than 1 page.
        // Last drawback is not applied to WeasyPrint and thus such workaround can be safely removed.
        //
        // Taking into account that work item content can also contain tables this task should be done with cautious.
        // Removing "page-break-inside:avoid;" from table's styling doesn't help, tables are still broken. So, solution
        // is to remove that table wrapping. A work item without tables of its own is kept on one page by a block, as
        // the table meant to:
        //
        // <div style="break-inside: avoid;">
        //   <CONTENT>
        // </div>
        //
        // A work item with tables which fits a page is kept on it the same way. A work item with tables which is taller than a
        // page is unwrapped, so that its tables can run across pages and repeat their headers there.
        // To preserve the user's intent of avoiding page breaks, "break-inside: avoid" is propagated to rows of the
        // inner tables instead:
        //
        // <CONTENT> (with "break-inside: avoid" on inner table rows)
        //

        Elements tables = document.select(HtmlTag.TABLE);
        for (Element table : tables) {
            String pageBreakInsideValue = getCssValue(table, ECSSProperty.PAGE_BREAK_INSIDE);
            if (pageBreakInsideValue.equals(CssProp.PAGE_BREAK_INSIDE_AVOID_VALUE)) {
                processPageBreakAvoidTable(table, pageWidth.applyAsInt(table), pageHeight.applyAsInt(table));
            }
        }
    }

    private void processPageBreakAvoidTable(Element table, int pageWidth, int pageHeight) {
        Element tbody = JSoupUtils.getSingleChildByTag(table, HtmlTag.TBODY);
        Element tr = JSoupUtils.getSingleChildByTag(tbody != null ? tbody : table, HtmlTag.TR);
        if (tr != null && unwrapWrapperTable(table, tr, pageWidth, pageHeight)) {
            return;
        }

        // Content table with page-break-inside:avoid: replace table-level constraint with
        // row-level break-inside:avoid so individual rows stay intact across page boundaries
        // while the table itself is allowed to span multiple pages
        propagateBreakInsideAvoidToRows(table);
        removePageBreakInsideAvoid(table);
    }

    private boolean unwrapWrapperTable(Element table, Element tr, int pageWidth, int pageHeight) {
        Element td = JSoupUtils.getSingleChildByTag(tr, HtmlTag.TD);
        if (td == null) {
            return false;
        }

        Elements innerTables = td.select(HtmlTag.TABLE);
        // The attribute table of the work item belongs to it as its title does: a work item with no other table is kept
        // on one page with its attributes, as the user who asked for No Page Break wants it
        if (innerTables.not(WORK_ITEM_ATTRIBUTE_TABLE).isEmpty() || fitsAPage(table, pageWidth, pageHeight)) {
            // Nothing in the work item needs to run across pages, so a block keeps it on one page
            Element block = new Element(HtmlTag.DIV).attr(HtmlTagAttr.STYLE, CssUtils.declaration(ECSSProperty.BREAK_INSIDE, CssProp.PAGE_BREAK_INSIDE_AVOID_VALUE));
            for (Node contentNodes : td.childNodes()) {
                block.appendChild(contentNodes.clone());
            }
            table.replaceWith(block);
            return true;
        }

        // Propagate page-break avoidance to rows of inner tables
        for (Element innerTable : innerTables) {
            propagateBreakInsideAvoidToRows(innerTable);
            if (CssProp.PAGE_BREAK_INSIDE_AVOID_VALUE.equals(getCssValue(innerTable, ECSSProperty.PAGE_BREAK_INSIDE))) {
                removePageBreakInsideAvoid(innerTable);
            }
        }

        // Move td's children to replace the table
        for (Node contentNodes : td.childNodes()) {
            table.before(contentNodes.clone());
        }
        table.remove();
        return true;
    }

    /**
     * Whether the work item the wrapper table holds, its tables and all, is laid out no taller than a page. An image is not
     * in the document yet, only the address it comes from, so a work item with one the measure cannot size is not known to fit.
     */
    private boolean fitsAPage(@NotNull Element wrapperTable, int pageWidth, int pageHeight) {
        if (!TableRowsAdjuster.isMeasured(wrapperTable)) {
            return false;
        }
        List<Integer> heights = TableAnalyzer.analyze(wrapperTable, pageWidth).rowHeights();
        return heights.size() == 1 && heights.getFirst() <= pageHeight;
    }

    private void propagateBreakInsideAvoidToRows(Element table) {
        // Use direct-child selectors to avoid processing rows of nested tables
        for (Element row : table.select("> tr, > thead > tr, > tbody > tr, > tfoot > tr")) {
            CSSDeclarationList rowStyles = getCssStyles(row);
            CssUtils.setPropertyValue(rowStyles, ECSSProperty.BREAK_INSIDE, CssProp.PAGE_BREAK_INSIDE_AVOID_VALUE);
            // The default CSS keeps the first and last rows with their neighbors ("break-after/break-before: avoid").
            // With rows that must not split, WeasyPrint 70+ honors that by moving the whole table to the next page,
            // and loses its header when the two rows do not fit a page anyway. Allow breaks between these rows.
            allowBreakUnlessDeclared(rowStyles, ECSSProperty.BREAK_BEFORE, ECSSProperty.PAGE_BREAK_BEFORE);
            allowBreakUnlessDeclared(rowStyles, ECSSProperty.BREAK_AFTER, ECSSProperty.PAGE_BREAK_AFTER);
            row.attr(HtmlTagAttr.STYLE, rowStyles.getAsCSSString());
        }
    }

    private void allowBreakUnlessDeclared(@NotNull CSSDeclarationList rowStyles, @NotNull ECSSProperty property, @NotNull ECSSProperty legacyProperty) {
        // A break declared on the row itself already overrides the default CSS, and a forced one must stay
        if (CssUtils.getPropertyValue(rowStyles, property).isEmpty() && CssUtils.getPropertyValue(rowStyles, legacyProperty).isEmpty()) {
            CssUtils.setPropertyValue(rowStyles, property, CCSSValue.AUTO);
        }
    }

    private void removePageBreakInsideAvoid(Element table) {
        CSSDeclarationList tableStyles = getCssStyles(table);
        CssUtils.removeProperty(tableStyles, ECSSProperty.PAGE_BREAK_INSIDE);
        table.attr(HtmlTagAttr.STYLE, tableStyles.getAsCSSString());
    }

    public void fixNestedLists(Document doc) {
        // Polarion generates not valid HTML for multi-level lists:
        //
        // <ol>
        //   <li>first item</li>
        //   <ol>
        //     <li>sub-item</li
        //   </ol>
        // </ol>
        //
        // By HTML specification ol/ul elements can contain only li-elements as their direct children.
        // So, valid HTML will be:
        //
        // <ol>
        //   <li>first item
        //     <ol>
        //       <li>sub-item</li
        //     </ol>
        //   </li>
        // </ol>
        //
        // This method fixes the problem described above.

        boolean modified;
        String listsSelector = HtmlTag.OL + ", " + HtmlTag.UL;
        do {
            modified = false;
            Elements lists = doc.select(listsSelector);

            for (Element list : lists) {
                modified = fixNestedLists(list);
                if (modified) {
                    break; // Restart to avoid concurrent modification
                }
            }
        } while (modified); // Repeat to cover all nesting levels, until the point when nothing was modified / fixed
    }

    private boolean fixNestedLists(@NotNull Element list) {
        for (Element child : list.children()) {
            if (child.tagName().equals(HtmlTag.OL) || child.tagName().equals(HtmlTag.UL)) {
                Element previousSibling = child.previousElementSibling();
                if (previousSibling != null && previousSibling.tagName().equals(HtmlTag.LI)) {
                    child.remove();
                    previousSibling.appendChild(child);
                    return true;
                }
            }
        }
        return false;
    }

    @VisibleForTesting
    void localizeEnums(@NotNull Document document, @NotNull ExportParams exportParams) {
        String localizationSettingsName = exportParams.getLocalization() != null ? exportParams.getLocalization() : NamedSettings.DEFAULT_NAME;
        Map<String, String> localizationMap = localizationSettings.load(exportParams.getProjectId(), SettingId.fromName(localizationSettingsName)).getLocalizationMap(exportParams.getLanguage());

        Elements enums = document.select("span.polarion-JSEnumOption");
        for (Element enumElement : enums) {
            // jsoup 1.23 puts a space for an <img> into text(), so the label is read from the text nodes only
            String label = enumElement.wholeText().replaceAll("\\s+", " ").trim();
            String replacementString = localizationMap.get(label);
            if (!StringUtils.isEmptyTrimmed(replacementString)) {
                replaceEnumLabel(enumElement, replacementString);
            }
        }
    }

    /**
     * Replaces the label text of an enum option in place while preserving child elements such as
     * the leading enum icon {@code <img>}. Using {@link Element#text(String)} directly would drop
     * the icon, since it removes all child nodes. The localized text replaces the first non-blank
     * text node (the visible label) in its original position, so it stays after the icon even when
     * the markup contains formatting whitespace; remaining non-blank text nodes are removed.
     */
    private void replaceEnumLabel(@NotNull Element enumElement, @NotNull String replacement) {
        boolean replaced = false;
        for (TextNode textNode : enumElement.textNodes()) {
            if (textNode.isBlank()) {
                continue;
            }
            if (replaced) {
                textNode.remove();
            } else {
                textNode.text(replacement);
                replaced = true;
            }
        }
        if (!replaced) {
            enumElement.appendText(replacement);
        }
    }

    /**
     * The rows are measured at the widths their tables end up with. Fitted between page breaks, a table gets its width in
     * the block it is in, so its rows are measured there (see BOOKMARK 2), once its images are embedded.
     */
    private void keepTableRowsWholeUnlessFittedBetweenPageBreaks(@NotNull Document document, @NotNull ExportParams exportParams, boolean customPageBreaks,
                                                                 @NotNull PageLayout pageLayout) {
        if (exportParams.isFitToPage() && customPageBreaks) {
            // By then an embedded icon is no longer known by its address
            TableRowsAdjuster.markIcons(document);
        } else {
            keepTableRowsWhole(document, exportParams, customPageBreaks, pageLayout);
        }
    }

    /**
     * Keeps each short table row on one page. A document with page breaks which may turn the page, marked in its HTML or
     * already made sections of their own as the page break widget of a Live Report makes them, may lay a table out in
     * either orientation, and on any paper size its page breaks name, so its rows are measured against the lowest of those
     * pages. Its tables are measured against the width the CSS leaves a table on the page.
     */
    public void keepTableRowsWhole(@NotNull Document document, @NotNull ConversionParams conversionParams, boolean customPageBreaks, @NotNull PageLayout pageLayout) {
        ConversionParams page = pageOf(conversionParams);
        int pageHeight = pageHeight(page, customPageBreaks || !document.select("div." + PAGE_BREAK_SECTION_CLASS).isEmpty(), paperSizesNamedIn(document));
        new TableRowsAdjuster(document, page, pageLayout.widthForATable(page), pageHeight).execute();
    }

    /** The height of the page, or of the lowest page a page break may turn it to or print a section on. */
    private static int pageHeight(@NotNull ConversionParams page, boolean mayTurn, @NotNull Set<PaperSize> namedPaperSizes) {
        if (!mayTurn) {
            return PaperSizeUtils.getMaxHeight(page);
        }
        int lowest = lowerOrientation(page.getPaperSize());
        for (PaperSize paperSize : namedPaperSizes) {
            lowest = Math.min(lowest, lowerOrientation(paperSize));
        }
        return lowest;
    }

    private static int lowerOrientation(@NotNull PaperSize paperSize) {
        return Math.min(PaperSizeUtils.MAX_PORTRAIT_HEIGHTS.get(paperSize), PaperSizeUtils.MAX_LANDSCAPE_HEIGHTS.get(paperSize));
    }

    /** The paper sizes the page breaks of a document name for their sections (see {@link PageBreakPaperSize}). */
    private static @NotNull Set<PaperSize> paperSizesNamedIn(@NotNull Document document) {
        Set<PaperSize> result = EnumSet.noneOf(PaperSize.class);
        NodeTraversor.traverse((node, depth) -> {
            PaperSize named = node instanceof Comment comment ? PageBreakPaperSize.ofMark(comment) : null;
            if (named != null) {
                result.add(named);
            }
        }, document);
        return result;
    }

    /** The page an export is laid out on: one which names no paper size or orientation is laid out on a portrait A4. */
    private static @NotNull ConversionParams pageOf(@NotNull ConversionParams conversionParams) {
        return ConversionParams.builder()
                .paperSize(conversionParams.getPaperSize() != null ? conversionParams.getPaperSize() : PaperSize.A4)
                .orientation(conversionParams.getOrientation() != null ? conversionParams.getOrientation() : Orientation.PORTRAIT)
                .build();
    }

    /** Keeps each short table row of a block between page breaks on one page, measured on the page of the block. */
    @NotNull String keepTableRowsWhole(@NotNull String html, @NotNull ConversionParams conversionParams, @NotNull PageLayout pageLayout) {
        PageWidthAdjuster block = new PageWidthAdjuster(html, conversionParams);
        keepTableRowsWhole(block.getDocument(), conversionParams, false, pageLayout);
        return block.toHTML();
    }

    public void adjustContentToFitPage(@NotNull Document document, @NotNull ConversionParams conversionParams) {
        adjustContentToFitPage(document, conversionParams, PageLayout.NONE);
    }

    public void adjustContentToFitPage(@NotNull Document document, @NotNull ConversionParams conversionParams, @NotNull PageLayout pageLayout) {
        new PageWidthAdjuster(document, conversionParams, pageLayout)
                .adjustImageSizeInTables()
                .adjustImageSize()
                .adjustTableSize();
    }

    public @NotNull String adjustContentToFitPage(@NotNull String html, @NotNull ConversionParams conversionParams) {
        return adjustContentToFitPage(html, conversionParams, PageLayout.NONE);
    }

    public @NotNull String adjustContentToFitPage(@NotNull String html, @NotNull ConversionParams conversionParams, @NotNull PageLayout pageLayout) {
        return new PageWidthAdjuster(Jsoup.parseBodyFragment(html), conversionParams, pageLayout)
                .adjustImageSizeInTables()
                .adjustImageSize()
                .adjustTableSize()
                .toHTML();
    }

    @NotNull
    @VisibleForTesting
    String processComments(@NotNull String html) {
        html = RegexMatcher.get("\\[span class=comment level-(?<level>\\d+)\\]").replace(html, regexEngine -> {
            String nestingLevel = regexEngine.group("level");
            return String.format("<span class='comment level-%s'>", nestingLevel);
        });
        html = html.replace("[span class=meta]", "<span class='meta'>");
        html = html.replace("[span class=details]", "<span class='details'>");
        html = html.replace("[span class=date]", "<span class='date'>");
        html = html.replace("[span class=status-resolved]", "<span class='status-resolved'>");
        html = html.replace("[span class=author]", "<span class='author'>");
        html = html.replace("[span class=text]", "<span class='text'>");
        html = html.replace(COMMENT_END, SPAN_END_TAG);

        html = html.replace("[span class=sticky-note]", "<span class='sticky-note'>");
        html = html.replace("[span class=sticky-note-time]", "<span class='sticky-note-time'>");
        html = html.replace("[span class=sticky-note-username]", "<span class='sticky-note-username'>");
        html = html.replace("[span class=sticky-note-text]", "<span class='sticky-note-text'>");

        html = html.replace("[span class=unreferenced-comments-delimiter]", "<span class='unreferenced-comments-delimiter'>");
        return html;
    }

    @NotNull
    @VisibleForTesting
    public String cutExtraNbsp(@NotNull String html) {
        // Polarion editfield inserts a lot of extra nbsp. Also, user can copy&paste html from different sources
        // which may contain a lot of nbsp too. This may occasionally result in exceeding page width lines.
        // Replace them with thin spaces to prevent overflow while maintaining some visual spacing.
        return html.replaceAll("&nbsp;|\u00A0", "&thinsp;");
    }

    /**
     * Reassigns caption numbers ("Table 1", "Figure 2", ...) following the visual (DOM) order of the captions.
     * <p>
     * Polarion generates caption numbers server-side via a single stateful counter that increments in render
     * order (see {@code RichTextCaption.render} / {@code CaptionIdGenerator}). For PDF export Polarion renders
     * all wiki/macro blocks first (see {@code ServerRichTextDocumentBase.renderImpl}) and only then the document's
     * own parts. When a macro re-renders a work item's rich text that already contains a numbered caption, the
     * macro copy grabs the lower number, so the numbering ends up reversed relative to what the editor shows
     * (the editor numbers captions with CSS counters, i.e. in DOM order). We restore DOM-order numbering here.
     */
    @VisibleForTesting
    @SuppressWarnings("java:S135") // several continue used to keep logic simple
    void renumberCaptions(@NotNull Document document) {
        Map<String, Integer> sequenceCounters = new HashMap<>();
        // Scope must match generateTableOfFigures so the numbers stay consistent with the generated list.
        for (Element captionSpan : document.select(JSoupUtils.CAPTION_SELECTOR + "[data-sequence]")) {
            String sequence = captionSpan.dataset().get("sequence");
            if (StringUtils.isEmpty(sequence)) {
                continue;
            }
            Node numberNode = captionSpan.childNodes().stream().filter(TextNode.class::isInstance).findFirst().orElse(null);
            if (!(numberNode instanceof TextNode numberTextNode) || !numberTextNode.text().trim().matches("\\d+")) {
                continue;
            }
            int nextNumber = sequenceCounters.merge(sequence, 1, Integer::sum);
            if (!numberTextNode.text().trim().equals(String.valueOf(nextNumber))) {
                numberTextNode.text(String.valueOf(nextNumber));
            }
        }
    }

    @VisibleForTesting
    void addTableOfFigures(@NotNull Document document) {
        for (Element tofPlaceholder : document.select(JSoupUtils.TOF_PLACEHOLDER_SELECTOR)) {
            String label = tofPlaceholder.dataset().get("sequence");
            Element tof = generateTableOfFigures(document, label);
            tofPlaceholder.before(tof);
            tofPlaceholder.remove();
        }
    }

    private Element generateTableOfFigures(@NotNull Document document, @NotNull String label) {
        Element tof = new Element(HtmlTag.UL);
        tof.addClass("tof");
        int generatedAnchorIndex = 0;

        // Find all caption spans with the specified data-sequence, regardless of whether they have anchors
        for (Element captionSpan : document.select(String.format(JSoupUtils.CAPTION_SELECTOR + "[data-sequence=%s]",
                escapeCssSelectorValue(label)))) {

            // Check if anchor already exists inside the span
            Element existingAnchor = captionSpan.selectFirst(String.format("a[name^=%s]", TABLE_OF_FIGURES_ANCHOR_ID_PREFIX));
            String anchorId;

            if (existingAnchor != null) {
                // Use existing anchor id
                anchorId = existingAnchor.attr("name").substring(TABLE_OF_FIGURES_ANCHOR_ID_PREFIX.length());
            } else {
                // Generate new anchor and insert it into the span
                // Include label in anchor id to avoid conflicts between different sequences (Figure, Table, etc.)
                anchorId = label.toLowerCase(Locale.ROOT) + "_generated_" + generatedAnchorIndex++;
                Element newAnchor = new Element(HtmlTag.A);
                newAnchor.attr("name", TABLE_OF_FIGURES_ANCHOR_ID_PREFIX + anchorId);
                captionSpan.appendChild(newAnchor);
            }

            // The rule which says what becomes an entry is shared with JSoupUtils.holdsTableWithEntries, which
            // keeps the chapter of a table only where that table has entries.
            JSoupUtils.CaptionEntry entry = JSoupUtils.readCaptionEntry(captionSpan);
            if (StringUtils.isEmpty(anchorId) || entry == null) {
                continue;
            }
            String number = entry.number();
            String caption = entry.title();

            while (caption.contains(COMMENT_START)) {
                StringBuilder captionBuf = new StringBuilder(caption);
                int start = caption.indexOf(COMMENT_START);
                int ending = HtmlUtils.getEnding(caption, start, COMMENT_START, COMMENT_END);
                captionBuf.replace(start, ending, "");
                caption = captionBuf.toString();
            }

            String href = "#" + TABLE_OF_FIGURES_ANCHOR_ID_PREFIX + anchorId;

            Element tofItem = new Element(HtmlTag.LI);

            Element textLink = new Element(HtmlTag.A);
            textLink.attr(HtmlTagAttr.HREF, href);
            textLink.text(label + " " + number + ". " + caption.trim());
            tofItem.appendChild(textLink);

            // Empty link whose ::after content is resolved by WeasyPrint to the target's page number
            // (target-counter), the same mechanism the table of contents uses.
            Element pageNumberLink = new Element(HtmlTag.A);
            pageNumberLink.attr(HtmlTagAttr.HREF, href);
            pageNumberLink.addClass("page-number");
            tofItem.appendChild(pageNumberLink);

            tof.appendChild(tofItem);
        }

        return tof;
    }

    private String escapeCssSelectorValue(String value) {
        if (value == null) {
            return "";
        }

        return "'"
                + value
                .replace("\\", "\\\\") // Escape backslash (must be first!)
                .replace("\"", "\\\"") // Escape double quotes
                .replace("'", "\\'")   // Escape single quotes
                + "'";
    }

    @VisibleForTesting
    void adjustReportedBy(@NotNull Document document) {
        Element reportedByDiv = document.select("div:contains(Reported by):not(:has(div))").first();
        if (reportedByDiv != null) {
            CSSDeclarationList cssStyles = getCssStyles(reportedByDiv);
            CssUtils.setPropertyValue(cssStyles, ECSSProperty.TOP, "0");
            CssUtils.setPropertyValue(cssStyles, ECSSProperty.FONT_SIZE, "8px");
            reportedByDiv.attr(HtmlTagAttr.STYLE, cssStyles.getAsCSSString());
        }
    }

    @VisibleForTesting
    void cutExportToPdfButton(@NotNull Document document) {
        // Searches for 'Export to PDF' button enclosed into table-element with class 'polarion-TestsExecutionButton-buttons-content',
        // which in its turn enclosed into div-element with class 'polarion-TestsExecutionButton-buttons-pdf'
        Element exportToPdfButtonStructure = document.select("div.polarion-TestsExecutionButton-buttons-pdf:has(table.polarion-TestsExecutionButton-buttons-content:has(div.polarion-TestsExecutionButton-labelTextNew:contains(Export to PDF)))").first();
        if (exportToPdfButtonStructure != null) {
            exportToPdfButtonStructure.remove();
        }
    }

    @VisibleForTesting
    void adjustColumnWidthInReports(@NotNull Document document) {
        Elements reportTables = document.select("table.polarion-rp-column-layout");
        for (Element reportTable : reportTables) {
            CSSDeclarationList cssStyles = getCssStyles(reportTable);
            String width = CssUtils.getPropertyValue(cssStyles, ECSSProperty.WIDTH);
            if ("1000px".equals(width)) {
                CssUtils.setPropertyValue(cssStyles, ECSSProperty.WIDTH, "100%");
                reportTable.attr(HtmlTagAttr.STYLE, cssStyles.getAsCSSString());
            }
        }
    }

    /**
     * Handles markers emitted by the {@code PageBreakWidget} report widget (see
     * {@link ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants#PAGE_BREAK_WIDGET_CLASS}).
     * <p>
     * The widget output sits inside its {@code polarion-rp-column-layout} table cell, where a CSS {@code page} property
     * cannot switch the page orientation (it does not propagate out of a table cell). This step lifts the content that
     * follows each marker out of the cell into a body-level {@code <div class="sbb_page_break {port|land}{paperSize}">}
     * section placed at report-content level, where the named page applies. A marker carrying the landscape modifier
     * ({@link ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants#PAGE_BREAK_WIDGET_LANDSCAPE_CLASS}) switches
     * its section to landscape; otherwise it is a plain portrait page break. Each section runs until the next marker (or
     * the end of the report), so several widgets segment the report into alternating orientations.
     */
    @VisibleForTesting
    void processPageBreakWidgets(@NotNull Document document, @NotNull ExportParams exportParams) {
        Elements markers = document.select("div." + PAGE_BREAK_WIDGET_CLASS);
        if (markers.isEmpty()) {
            return;
        }

        Element container = document.selectFirst("div.polarion-rpe-content");
        if (container == null) {
            container = document.body();
        }

        PaperSize paperSize = exportParams.getPaperSize() != null ? exportParams.getPaperSize() : PaperSize.A4;

        Element previousBlock = null;
        Element previousWrapper = null;
        Set<Element> createdWrappers = new HashSet<>();

        for (int i = 0; i < markers.size(); i++) {
            Element marker = markers.get(i);
            Element nextMarker = (i + 1 < markers.size()) ? markers.get(i + 1) : null;

            // Report-content-level block (direct child of the container) that holds the marker; the lifted section is
            // placed right after it, where a named page can take effect.
            Element containingBlock = getDirectChildAncestor(marker, container);
            if (containingBlock == null) {
                marker.remove(); // stray marker outside the report content, just drop the control
                continue;
            }

            boolean landscape = marker.hasClass(PAGE_BREAK_WIDGET_LANDSCAPE_CLASS);
            List<Node> sectionNodes = collectPageBreakSectionNodes(marker, nextMarker, container, containingBlock, createdWrappers);

            // Markers are non-visual controls, they must never reach the PDF
            marker.remove();

            // An empty list means nothing sits between this break and the next one (or the end of the report)
            if (!sectionNodes.isEmpty()) {
                // Keep document order: sections from the same containing block chain after the previous one
                Element anchor = (previousWrapper != null && containingBlock == previousBlock) ? previousWrapper : containingBlock;
                Element wrapper = buildPageBreakSection(landscape, paperSize, anchor, sectionNodes);
                createdWrappers.add(wrapper);
                previousBlock = containingBlock;
                previousWrapper = wrapper;
            }
        }
    }

    /**
     * Creates the body-level {@code <div class="sbb_page_break {port|land}{paperSize}">} section, inserts it right after
     * {@code anchor} and moves the collected section nodes into it.
     */
    @NotNull
    private Element buildPageBreakSection(boolean landscape, @NotNull PaperSize paperSize, @NotNull Element anchor, @NotNull List<Node> sectionNodes) {
        Element wrapper = new Element(HtmlTag.DIV);
        wrapper.addClass(PAGE_BREAK_SECTION_CLASS);
        wrapper.addClass((landscape ? "land" : "port") + paperSize);
        anchor.after(wrapper);
        for (Node node : sectionNodes) {
            node.remove();
            wrapper.appendChild(node);
        }
        return wrapper;
    }

    /**
     * Collects the nodes that belong to a page-break section: the marker's following siblings within its own parent
     * (the rich-text cell content placed after an inline widget), and - once the parent is exhausted - the containing
     * block's following report blocks. Collection stops at the next marker (or the block holding it), or the end of the
     * report content.
     */
    @NotNull
    private List<Node> collectPageBreakSectionNodes(@NotNull Element marker, @Nullable Element nextMarker, @NotNull Element container, @NotNull Element containingBlock, @NotNull Set<Element> createdWrappers) {
        List<Node> nodes = new ArrayList<>();

        // 1. Content following the marker within the same parent (inline placement inside a rich-text cell). The next
        //    sibling is captured before adding the current node, so moving nodes out later cannot break the walk.
        Node node = marker.nextSibling();
        while (node != null) {
            if (node == nextMarker) {
                return nodes; // the next section starts here, in the same parent
            }
            Node following = node.nextSibling();
            nodes.add(node);
            node = following;
        }

        // 2. Parent exhausted: continue with the following report blocks (standalone/block placement), up to the block
        //    that holds the next marker. Skip sections already lifted out by earlier markers in the same block.
        Element nextBlock = (nextMarker != null) ? getDirectChildAncestor(nextMarker, container) : null;
        Element sibling = containingBlock.nextElementSibling();
        while (sibling != null && sibling != nextBlock) {
            Element following = sibling.nextElementSibling();
            if (!createdWrappers.contains(sibling)) {
                nodes.add(sibling);
            }
            sibling = following;
        }
        return nodes;
    }

    /**
     * Walks up from {@code element} and returns the ancestor that is a direct child of {@code container},
     * or {@code null} if {@code element} is not contained in {@code container}.
     */
    @Nullable
    private Element getDirectChildAncestor(@NotNull Element element, @NotNull Element container) {
        Element current = element;
        while (current != null) {
            Element parent = current.parent();
            if (parent == container) {
                return current;
            }
            current = parent;
        }
        return null;
    }

    @VisibleForTesting
    void removeFloatLeftFromReports(@NotNull Document document) {
        Elements tables = document.select("table");
        for (Element table : tables) {
            CSSDeclarationList cssStyles = getCssStyles(table);
            String cssFloat = CssUtils.getPropertyValue(cssStyles, ECSSProperty.FLOAT);
            if (CCSSValue.LEFT.equals(cssFloat)) {
                CssUtils.removeProperty(cssStyles, ECSSProperty.FLOAT);
                if (cssStyles.isEmpty()) {
                    table.removeAttr(HtmlTagAttr.STYLE);
                } else {
                    table.attr(HtmlTagAttr.STYLE, cssStyles.getAsCSSString());
                }
            }
        }
    }

    @SneakyThrows
    @SuppressWarnings({"java:S5852", "java:S5857"}) //need by design
    public String replaceResourcesAsBase64Encoded(String html) {
        return MediaUtils.inlineBase64Resources(html, fileResourceProvider);
    }

    /**
     * The same for a value which is a stylesheet rather than a document, a cover page style for one.
     */
    public String replaceCssResourcesAsBase64Encoded(String css) {
        return MediaUtils.inlineCssResources(css, fileResourceProvider);
    }

    public String internalizeLinks(String html) {
        return httpLinksHelper.internalizeLinks(html);
    }

    private boolean hasCustomPageBreaks(String html) {
        return html.contains(PAGE_BREAK_MARK);
    }

    private String getCssValue(@NotNull Element element, @NotNull ECSSProperty cssProperty) {
        CSSDeclarationList cssStyles = getCssStyles(element);
        return CssUtils.getPropertyValue(cssStyles, cssProperty);
    }

    private CSSDeclarationList getCssStyles(@NotNull Element element) {
        String style = "";
        if (element.hasAttr(HtmlTagAttr.STYLE)) {
            style = element.attr(HtmlTagAttr.STYLE);
        }
        return parseCss(style);
    }

    private CSSDeclarationList parseCss(@NotNull String styleAttributeValue) {
        return CssUtils.parseDeclarations(styleAttributeValue);
    }

    private DocumentTOCGenerator getTocGenerator(DocumentType documentType) {
        return switch (documentType) {
            case LIVE_DOC, WIKI_PAGE -> new LiveDocTOCGenerator();
            case LIVE_REPORT, TEST_RUN -> new LiveReportTOCGenerator();
            default -> throw new IllegalArgumentException(UNSUPPORTED_DOCUMENT_TYPE.formatted(documentType));
        };
    }

    private <T> T timedIfNotNull(@Nullable PdfGenerationLog generationLog, @NotNull String stageName, @NotNull java.util.function.Supplier<T> supplier) {
        if (generationLog != null) {
            return generationLog.timed(stageName, supplier);
        }
        return supplier.get();
    }

    private void timedIfNotNull(@Nullable PdfGenerationLog generationLog, @NotNull String stageName, @NotNull Runnable runnable) {
        if (generationLog != null) {
            generationLog.timed(stageName, runnable);
        } else {
            runnable.run();
        }
    }

    /**
     * Internal record to hold chapter information during processing.
     */
    private record ChapterInfo(@NotNull Element heading, boolean shouldKeep) {
    }

    private record LinkedWorkitemNodes(@NotNull String role, @NotNull Element roleElement, @NotNull TextNode colonNode,
                                       @Nullable Element suspectElement, @NotNull Element linkedWorkItemElement,
                                       @Nullable Node revisionNode, @Nullable Element brElement) {
        Element getNextSibling() {
            return brElement != null ? brElement.nextElementSibling() : linkedWorkItemElement.nextElementSibling();
        }

        void removeAll() {
            roleElement.remove();
            colonNode.remove();
            if (suspectElement != null) {
                suspectElement.remove();
            }
            linkedWorkItemElement.remove();
            if (revisionNode != null) {
                revisionNode.remove();
            }
            if (brElement != null) {
                brElement.remove();
            }
        }

        void removeBr() {
            if (brElement != null) {
                brElement.remove();
            }
        }

        void appendComma() {
            if (revisionNode != null) {
                revisionNode.after(",");
            } else {
                linkedWorkItemElement.after(",");
            }
        }

    }
}
