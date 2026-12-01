package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WikiRendererTest {

    @Test
    void xwikiConfigLiesInWebInfOfTheWikiPlugin() {
        String jarPath = "/opt/polarion/polarion/plugins/com.polarion.alm.wiki_3.26.12/src/main/webapp/WEB-INF/lib/xwiki-core-1.0-polarion-3.26.12.jar";

        assertThat(WikiRenderer.getXWikiConfigPath(jarPath))
                .isEqualTo("/opt/polarion/polarion/plugins/com.polarion.alm.wiki_3.26.12/src/main/webapp/WEB-INF/xwiki.cfg");
    }
}
