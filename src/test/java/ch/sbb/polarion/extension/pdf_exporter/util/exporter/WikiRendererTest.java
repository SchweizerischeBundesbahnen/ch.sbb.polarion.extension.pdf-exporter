package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import com.polarion.alm.server.util.VelocityInstanceFilter;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WikiRendererTest {

    @AfterEach
    void resetServletContext() {
        WikiRenderer.setServletContext(null);
    }

    @Test
    void theXWikiOfTheWikiWebApplicationIsFound() {
        Object xwiki = new Object();
        ServletContext wikiContext = mock(ServletContext.class);
        when(wikiContext.getAttribute(WikiRenderer.XWIKI_ATTRIBUTE)).thenReturn(xwiki);
        ServletContext ownContext = mock(ServletContext.class);
        when(ownContext.getContext(WikiRenderer.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);

        WikiRenderer.setServletContext(ownContext);

        assertThat(WikiRenderer.getWikiAppXWikiAttribute()).isSameAs(xwiki);
    }

    @Test
    void noXWikiBeforeTheFirstWikiRequest() {
        ServletContext wikiContext = mock(ServletContext.class);
        ServletContext ownContext = mock(ServletContext.class);
        when(ownContext.getContext(WikiRenderer.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);

        WikiRenderer.setServletContext(ownContext);

        assertThat(WikiRenderer.getWikiAppXWikiAttribute()).isNull();
    }

    @Test
    void noXWikiWithoutCrossContextAccess() {
        WikiRenderer.setServletContext(mock(ServletContext.class));

        assertThat(WikiRenderer.getWikiAppXWikiAttribute()).isNull();
    }

    @Test
    void noXWikiBeforeTheServletStarts() {
        assertThat(WikiRenderer.getWikiAppXWikiAttribute()).isNull();
    }

    // XWiki stands in as String: Mockito cannot mock XWiki, because its methods refer to classes which are not on the test classpath.
    @Test
    @SuppressWarnings("unchecked")
    void theSharedXWikiIsUsedWhenItExists() {
        Supplier<String> privateXWiki = mock(Supplier.class);

        assertThat(WikiRenderer.sharedOrPrivate("shared", String.class, privateXWiki)).isEqualTo("shared");
        verify(privateXWiki, never()).get();
    }

    @Test
    void aPrivateXWikiIsCreatedWithoutTheSharedOne() {
        assertThat(WikiRenderer.sharedOrPrivate(null, String.class, () -> "private")).isEqualTo("private");
    }

    @Test
    void aPrivateXWikiIsCreatedWhenTheAttributeIsNoXWiki() {
        assertThat(WikiRenderer.sharedOrPrivate(42, String.class, () -> "private")).isEqualTo("private");
    }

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

    @Test
    void theRenderingRunsInsideTheVelocityInstanceFilter() throws Exception {
        AtomicBoolean insideFilter = new AtomicBoolean();
        AtomicBoolean renderedInsideFilter = new AtomicBoolean();
        Filter filter = (request, response, chain) -> {
            insideFilter.set(true);
            chain.doFilter(request, response);
            insideFilter.set(false);
        };

        String html = WikiRenderer.inRequestScopedVelocity(filter, () -> {
            renderedInsideFilter.set(insideFilter.get());
            return "<p>page</p>";
        });

        assertThat(html).isEqualTo("<p>page</p>");
        assertThat(renderedInsideFilter).isTrue();
    }

    @Test
    void theVelocityInstanceFilterReturnsTheRenderedPage() throws Exception {
        assertThat(WikiRenderer.inRequestScopedVelocity(new VelocityInstanceFilter(), () -> "<p>page</p>")).isEqualTo("<p>page</p>");
    }

    @Test
    void aRenderingFailureIsRethrownUnwrapped() {
        IOException failure = new IOException("page not found");

        assertThatThrownBy(() -> WikiRenderer.inRequestScopedVelocity(new VelocityInstanceFilter(), () -> {
            throw failure;
        })).isSameAs(failure);
    }

    @Test
    void aFailureOfRenderIsRethrownUnwrapped() {
        WikiRenderer renderer = new WikiRenderer();
        String baseUrl = System.getProperty("base.url");
        System.setProperty("base.url", "no-scheme");
        try {
            assertThatThrownBy(() -> renderer.render("project", "_default/Page", null))
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            if (baseUrl == null) {
                System.clearProperty("base.url");
            } else {
                System.setProperty("base.url", baseUrl);
            }
        }
    }
}
