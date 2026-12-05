package ch.sbb.polarion.extension.pdf_exporter.widgets;

import com.polarion.alm.shared.api.model.rp.widget.RichPageWidgetRenderingContext;
import org.jetbrains.annotations.NotNull;

/**
 * Deprecated: the "Export to PDF" button of the report toolbar does the same. Version 15.0.0 removes this widget.
 * Not {@code @Deprecated}: the report authors are the ones to act, and the widget sidebar tells them.
 */
public class ExportToPdfButton extends AbstractPdfExporterButtonWidget {

    public ExportToPdfButton() {
        super("Export to PDF Button (deprecated)",
                "Deprecated: use the \"Export to PDF\" button of the report toolbar instead. Version 15.0.0 removes this widget. " +
                        "Renders a button which opens a popup of exporting the report to PDF");
    }

    @NotNull
    @Override
    public String renderHtml(@NotNull RichPageWidgetRenderingContext renderingContext) {
        renderingContext.setInlineBlockStyle();
        return (new ExportToPdfButtonRenderer(renderingContext)).render();
    }

}
