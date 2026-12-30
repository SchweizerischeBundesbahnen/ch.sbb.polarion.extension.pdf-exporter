package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.PaperSize;
import org.jsoup.nodes.Comment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageBreakPaperSizeTest {

    @ParameterizedTest
    @EnumSource(PaperSize.class)
    void readsThePaperSizeAPageBreakNames(PaperSize paperSize) {
        assertEquals(paperSize, PageBreakPaperSize.named(paperSize.name()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "a3", "A0"})
    void namesNoPaperSizeWhereThePageBreakNamesNoKnownOne(String name) {
        // A name it does not know is no reason to fail an export: the section is printed on the paper size of the export
        assertNull(PageBreakPaperSize.named(name));
    }

    @Test
    void marksThePaperSizeOfTheSectionAbove() {
        assertEquals("<!--PAPER_SIZE_ABOVE=JIS_B4-->", PageBreakPaperSize.mark(PaperSize.JIS_B4));
    }

    @Test
    void readsTheMarkAnAreaStartsWith() {
        assertEquals(PaperSize.A3, PageBreakPaperSize.ofLeadingMark("<!--PAPER_SIZE_ABOVE=A3--><p>Text</p>"));
        assertNull(PageBreakPaperSize.ofLeadingMark("<p>Text</p><!--PAPER_SIZE_ABOVE=A3-->"), "Only a mark the area starts with belongs to its page break");
        assertNull(PageBreakPaperSize.ofLeadingMark("<!--PAPER_SIZE_ABOVE=A3"), "A mark which never ends names nothing");
    }

    @Test
    void takesTheMarkAnAreaStartsWithAway() {
        assertEquals("<p>Text</p>", PageBreakPaperSize.withoutLeadingMark("<!--PAPER_SIZE_ABOVE=A3--><p>Text</p>"));
        assertEquals("<!--LANDSCAPE_ABOVE--><p>Text</p>", PageBreakPaperSize.withoutLeadingMark("<!--LANDSCAPE_ABOVE--><p>Text</p>"));
        assertEquals("<p>Text</p><!--PAPER_SIZE_ABOVE=A3-->", PageBreakPaperSize.withoutLeadingMark("<p>Text</p><!--PAPER_SIZE_ABOVE=A3-->"));
    }

    @Test
    void tellsAMarkByItsComment() {
        assertTrue(PageBreakPaperSize.isMark(new Comment("PAPER_SIZE_ABOVE=A3")));
        assertEquals(PaperSize.LEDGER, PageBreakPaperSize.ofMark(new Comment("PAPER_SIZE_ABOVE=LEDGER")));
        assertFalse(PageBreakPaperSize.isMark(new Comment("PAGE_BREAK")));
        assertNull(PageBreakPaperSize.ofMark(new Comment("LANDSCAPE_ABOVE")));
    }
}
