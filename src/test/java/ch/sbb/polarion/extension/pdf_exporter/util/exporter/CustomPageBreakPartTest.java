package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import com.polarion.alm.shared.api.utils.html.RichTextRenderTarget;
import com.polarion.alm.shared.api.utils.html.impl.HtmlBuilder;
import com.polarion.alm.shared.rt.RichTextRenderingContext;
import com.polarion.alm.shared.rt.document.PartIdGeneratorImpl;
import com.polarion.alm.shared.rt.parts.impl.readonly.PageBreakPart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomPageBreakPartTest {

    @Test
    @SuppressWarnings("unused")
    void testConstructor() {
        PageBreakPart originalPart = mock(PageBreakPart.class, RETURNS_DEEP_STUBS);

        try (MockedConstruction<PartIdGeneratorImpl> ignored = mockConstruction(PartIdGeneratorImpl.class)) {
            assertDoesNotThrow(() -> new CustomPageBreakPart(originalPart),
                    "Constructor should not throw exception with mocked PageBreakPart");
        }
    }

    @Test
    @SuppressWarnings({"unused", "java:S2699"})
    void testRenderPdfTargetPortraitAndLandscape() {
        // Arrange
        PageBreakPart originalPart = mock(PageBreakPart.class, RETURNS_DEEP_STUBS);
        when(originalPart.getElement().getAttribute().byName("data-is-landscape")).thenReturn("true");

        HtmlBuilder builder = mock(HtmlBuilder.class, RETURNS_DEEP_STUBS);

        RichTextRenderingContext context = mock(RichTextRenderingContext.class, RETURNS_DEEP_STUBS);

        doReturn(RichTextRenderTarget.PDF_EXPORT).when(context).getRenderTarget();

        try (MockedConstruction<PartIdGeneratorImpl> ignored = mockConstruction(PartIdGeneratorImpl.class)) {
            CustomPageBreakPart customPart = new CustomPageBreakPart(originalPart);

            // Act - using reflection internally, so just verify no exceptions
            assertDoesNotThrow(() -> customPart.render(builder, context, 0));

            when(originalPart.getElement().getAttribute().byName("data-is-landscape")).thenReturn("false");
            // same for portrait
            assertDoesNotThrow(() -> customPart.render(builder, context, 0));
        }
    }

    @ParameterizedTest
    @CsvSource({
            "false, polarion_wiki macro name=page_break;params=uid=1, <!--PAGE_BREAK--><!--PORTRAIT_ABOVE-->",
            "true, polarion_wiki macro name=page_break;params=uid=1, <!--PAGE_BREAK--><!--LANDSCAPE_ABOVE-->",
            "false, polarion_wiki macro name=page_break;params=uid=1|pdfPaperSize=A3, <!--PAGE_BREAK--><!--PORTRAIT_ABOVE--><!--PAPER_SIZE_ABOVE=A3-->",
            "true, polarion_wiki macro name=page_break;params=uid=2|pdfPaperSize=LEDGER, <!--PAGE_BREAK--><!--LANDSCAPE_ABOVE--><!--PAPER_SIZE_ABOVE=LEDGER-->",
            "false, polarion_wiki macro name=page_break;params=uid=1|pdfPaperSize=A0, <!--PAGE_BREAK--><!--PORTRAIT_ABOVE-->"
    })
    @SuppressWarnings("unused")
    void marksTheOrientationAndThePaperSizeOfTheSectionAbove(boolean landscape, String id, String expectedMarks) {
        PageBreakPart originalPart = mock(PageBreakPart.class, RETURNS_DEEP_STUBS);
        when(originalPart.getElement().getAttribute().byName("data-is-landscape")).thenReturn(String.valueOf(landscape));
        when(originalPart.getElement().getId()).thenReturn(id);

        try (MockedConstruction<PartIdGeneratorImpl> ignored = mockConstruction(PartIdGeneratorImpl.class)) {
            assertEquals(expectedMarks, new CustomPageBreakPart(originalPart).marks());
        }
    }

    @Test
    @SuppressWarnings("unused")
    void testRenderNonPdfTargetDelegatesToSuper() {
        // Arrange
        PageBreakPart originalPart = mock(PageBreakPart.class, RETURNS_DEEP_STUBS);

        HtmlBuilder builder = mock(HtmlBuilder.class, RETURNS_DEEP_STUBS);
        RichTextRenderingContext context = mock(RichTextRenderingContext.class, RETURNS_DEEP_STUBS);

        doReturn(RichTextRenderTarget.PREVIEW).when(context).getRenderTarget();

        try (MockedConstruction<PartIdGeneratorImpl> ignored = mockConstruction(PartIdGeneratorImpl.class)) {
            CustomPageBreakPart customPart = spy(new CustomPageBreakPart(originalPart));

            // Act - should delegate to super, just verify no exception
            assertDoesNotThrow(() -> customPart.render(builder, context, 0));
        }
    }

}
