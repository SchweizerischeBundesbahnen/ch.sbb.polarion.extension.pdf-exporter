package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class WikiRendererTest {

    @Test
    void xwikiConfigLiesInWebInfOfTheWikiPlugin() {
        Path jar = Path.of("polarion", "plugins", "com.polarion.alm.wiki_3.26.12", "src", "main", "webapp", "WEB-INF", "lib", "xwiki-core-1.0-polarion-3.26.12.jar");

        assertThat(WikiRenderer.getXWikiConfigPath(jar))
                .isEqualTo(Path.of("polarion", "plugins", "com.polarion.alm.wiki_3.26.12", "src", "main", "webapp", "WEB-INF", "xwiki.cfg").toString());
    }

    @Test
    void aJarUrlWithEncodedCharactersResolvesToThePlainPath() throws Exception {
        Path jar = Path.of(new URI("file:///opt/polarion/plugins/com.polarion.alm.wiki%203.26.12/src/main/webapp/WEB-INF/lib/xwiki-core.jar"));

        assertThat(WikiRenderer.getXWikiConfigPath(jar))
                .isEqualTo(Path.of("/opt/polarion/plugins/com.polarion.alm.wiki 3.26.12/src/main/webapp/WEB-INF/xwiki.cfg").toString());
    }
}
