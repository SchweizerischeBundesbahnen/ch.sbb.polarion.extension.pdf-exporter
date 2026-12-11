package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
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
}
