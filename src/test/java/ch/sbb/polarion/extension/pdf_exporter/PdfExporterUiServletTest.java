package ch.sbb.polarion.extension.pdf_exporter;

import ch.sbb.polarion.extension.pdf_exporter.util.exporter.WikiRenderer;
import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PdfExporterUiServletTest {

    @Test
    void testConstruction() {
        assertDoesNotThrow(PdfExporterUiServlet::new);
    }

    @Test
    void theWikiRendererGetsTheServletContextWhileTheServletRuns() throws Exception {
        ServletContext servletContext = mock(ServletContext.class);
        ServletConfig servletConfig = mock(ServletConfig.class);
        when(servletConfig.getServletContext()).thenReturn(servletContext);
        PdfExporterUiServlet servlet = new PdfExporterUiServlet();

        try (MockedStatic<WikiRenderer> wikiRenderer = mockStatic(WikiRenderer.class)) {
            servlet.init(servletConfig);
            wikiRenderer.verify(() -> WikiRenderer.setServletContext(servletContext));

            servlet.destroy();
            wikiRenderer.verify(() -> WikiRenderer.setServletContext(null));
        }
    }

}
