package ch.sbb.polarion.extension.pdf_exporter;

import ch.sbb.polarion.extension.generic.GenericUiServlet;
import ch.sbb.polarion.extension.pdf_exporter.util.exporter.WikiRenderer;

import java.io.Serial;

public class PdfExporterUiServlet extends GenericUiServlet {
    @Serial
    private static final long serialVersionUID = 8956634237920845540L;

    public PdfExporterUiServlet() {
        super("pdf-exporter");
    }

    /**
     * The servlet loads on startup, so the servlet context is there before the first export.
     */
    @Override
    public void init() {
        WikiRenderer.setServletContext(getServletContext());
    }

    @Override
    public void destroy() {
        WikiRenderer.setServletContext(null);
        super.destroy();
    }
}
