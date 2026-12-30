package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.PaperSize;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jsoup.nodes.Comment;

import java.util.Arrays;

import static ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants.PAPER_SIZE_ABOVE;
import static ch.sbb.polarion.extension.pdf_exporter.util.exporter.Constants.PAPER_SIZE_ABOVE_MARK_START;

/**
 * The paper size a page break of a Live Document asks for the section above it, as it asks for the orientation of that section.
 * <p>
 * The context menu of a page break ({@code js/page-break-paper-size.js}) sets it as the attribute {@link #ATTRIBUTE}. Polarion drops
 * an attribute it does not know, so {@code PageBreakPartWeaver} makes it keep this one. {@link CustomPageBreakPart} passes the paper size on
 * as a mark next to the mark of the orientation, {@code <!--PAPER_SIZE_ABOVE=A3-->}, which {@code HtmlProcessor} reads when it puts each
 * section on its page.
 */
public final class PageBreakPaperSize {

    /** The attribute of a page break which names the paper size of the section above it. */
    public static final String ATTRIBUTE = "data-pdf-paper-size";

    private static final String MARK_END = "-->";

    private PageBreakPaperSize() {
        // Utility class
    }

    /** The mark a page break leaves for the paper size of the section above it. */
    public static @NotNull String mark(@NotNull PaperSize paperSize) {
        return PAPER_SIZE_ABOVE_MARK_START + paperSize.name() + MARK_END;
    }

    /** The paper size the mark the HTML starts with names, or {@code null} when it starts with no such mark. */
    public static @Nullable PaperSize ofLeadingMark(@NotNull String html) {
        int end = html.startsWith(PAPER_SIZE_ABOVE_MARK_START) ? html.indexOf(MARK_END) : -1;
        return end < 0 ? null : named(html.substring(PAPER_SIZE_ABOVE_MARK_START.length(), end));
    }

    /** The HTML without the paper size mark it starts with, or as it is when it starts with none. */
    public static @NotNull String withoutLeadingMark(@NotNull String html) {
        int end = html.startsWith(PAPER_SIZE_ABOVE_MARK_START) ? html.indexOf(MARK_END) : -1;
        return end < 0 ? html : html.substring(end + MARK_END.length());
    }

    /** Whether the comment is the mark of a paper size. */
    public static boolean isMark(@NotNull Comment comment) {
        return comment.getData().startsWith(PAPER_SIZE_ABOVE);
    }

    /** The paper size a comment which is a mark names, or {@code null}. */
    public static @Nullable PaperSize ofMark(@NotNull Comment comment) {
        return isMark(comment) ? named(comment.getData().substring(PAPER_SIZE_ABOVE.length())) : null;
    }

    /** The paper size of that name, or {@code null} when there is no name, or one this extension does not know. */
    public static @Nullable PaperSize named(@Nullable String name) {
        // Not PaperSize.fromString, which answers a name it does not know with an HTTP error of a REST call
        return Arrays.stream(PaperSize.values()).filter(paperSize -> paperSize.name().equals(name)).findFirst().orElse(null);
    }
}
