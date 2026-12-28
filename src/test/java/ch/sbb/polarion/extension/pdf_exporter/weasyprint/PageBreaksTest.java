package ch.sbb.polarion.extension.pdf_exporter.weasyprint;

import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.ExportParams;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.Orientation;
import ch.sbb.polarion.extension.pdf_exporter.rest.model.conversion.PaperSize;
import ch.sbb.polarion.extension.pdf_exporter.weasyprint.base.BasePdfConverterTest;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

/**
 * The page breaks of a landscape document turn the page: the page above the first is landscape, the one above the
 * second portrait, and the last page keeps the orientation of the document.
 */
class PageBreaksTest extends BasePdfConverterTest {

    public static final String RESOURCE_NAME = "pageBreaks";

    @Test
    void testPageBreaks() {
        ExportParams params = ExportParams.builder()
                .projectId("test")
                .locationPath("testLocation")
                .orientation(Orientation.LANDSCAPE)
                .paperSize(PaperSize.A4)
                .build();

        byte[] pdf = exportLiveDoc("Page breaks", readHtmlResource(RESOURCE_NAME), params);

        List<BufferedImage> images = getAllPagesAsImagesAndLogAsReports(RESOURCE_NAME, pdf);
        assertThat(images).size().isEqualTo(3);
        assertThat(isLandscape(images.get(0))).isTrue();
        assertThat(isLandscape(images.get(1))).isFalse();
        assertThat(isLandscape(images.get(2))).isTrue();
    }

    /** A page break which names a paper size prints the section above it on that paper, and the next section is back on the paper of the document. */
    @Test
    void printsASectionOnThePaperSizeItsPageBreakNames() {
        ExportParams params = ExportParams.builder()
                .projectId("test")
                .locationPath("testLocation")
                .orientation(Orientation.PORTRAIT)
                .paperSize(PaperSize.A4)
                .build();

        byte[] pdf = exportLiveDoc("Page break paper size", readHtmlResource("pageBreakPaperSize"), params);

        List<BufferedImage> images = getAllPagesAsImagesAndLogAsReports("pageBreakPaperSize", pdf);
        assertThat(images).size().isEqualTo(3);
        BufferedImage a4 = images.get(0);
        BufferedImage a3 = images.get(1);
        assertThat(isLandscape(a4)).isFalse();
        assertThat(isLandscape(a3)).isTrue();
        // A landscape A3 page is 420 x 297 mm, twice the area of a portrait A4 one of 210 x 297 mm
        assertThat((double) a3.getWidth() / a4.getWidth()).isCloseTo(2.0, offset(0.02));
        assertThat((double) a3.getHeight() / a4.getHeight()).isCloseTo(1.0, offset(0.02));
        assertThat(images.get(2).getWidth()).isEqualTo(a4.getWidth());
        assertThat(images.get(2).getHeight()).isEqualTo(a4.getHeight());
    }

    private boolean isLandscape(BufferedImage image) {
        return image.getWidth() > image.getHeight();
    }
}
