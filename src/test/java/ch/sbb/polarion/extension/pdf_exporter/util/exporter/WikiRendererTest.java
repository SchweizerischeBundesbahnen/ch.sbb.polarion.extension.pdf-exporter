package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import com.polarion.alm.server.util.VelocityInstanceFilter;
import com.polarion.platform.core.IPlatform;
import com.polarion.platform.core.PlatformContext;
import com.polarion.wiki.util.RequestParser;
import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.doc.XWikiDocument;
import com.xpn.xwiki.render.XWikiRenderingEngine;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WikiRendererTest {

    // XWikiDocument reads the platform in its static initializer. Polarion has started it before the wiki plugin loads.
    @BeforeAll
    static void initXWikiDocument() throws ClassNotFoundException {
        try (MockedStatic<PlatformContext> platformContext = mockStatic(PlatformContext.class)) {
            IPlatform platform = mock(IPlatform.class, RETURNS_MOCKS);
            platformContext.when(PlatformContext::getPlatform).thenReturn(platform);
            Class.forName(XWikiDocument.class.getName(), true, WikiRendererTest.class.getClassLoader());
        }
    }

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

    @ParameterizedTest
    @NullAndEmptySource
    void withoutARevisionTheStoredPageIsRendered(String revision) throws Exception {
        XWiki xwiki = wikiAppXWiki();
        XWikiDocument stored = new XWikiDocument("project/_default", "Page");
        when(xwiki.getDocument(eq("project/_default/Page"), any(XWikiContext.class))).thenReturn(stored);
        renders(xwiki, stored, "<p>page</p>");

        assertThat(withBaseUrl(() -> new WikiRenderer().render("project", "_default/Page", revision, null))).isEqualTo("<p>page</p>");
        verify(xwiki, never()).getDocument(any(XWikiDocument.class), anyString(), any(XWikiContext.class));
    }

    @Test
    void withARevisionThatRevisionIsRendered() throws Exception {
        XWiki xwiki = wikiAppXWiki();
        XWikiDocument atRevision = new XWikiDocument("project/_default", "Page");
        when(xwiki.getDocument(any(XWikiDocument.class), eq("1234"), any(XWikiContext.class))).thenReturn(atRevision);
        renders(xwiki, atRevision, "<p>old page</p>");

        assertThat(withBaseUrl(() -> new WikiRenderer().render("project", "_default/Page", "1234", null))).isEqualTo("<p>old page</p>");

        ArgumentCaptor<XWikiDocument> requested = ArgumentCaptor.forClass(XWikiDocument.class);
        verify(xwiki).getDocument(requested.capture(), eq("1234"), any(XWikiContext.class));
        // XWiki of Polarion 2606 turns the space of a page address into its internal form when the context has a URL
        assertThat(requested.getValue().getFullName()).isEqualTo("project/project/page/_default/Page");
        verify(xwiki, never()).getDocument(anyString(), any(XWikiContext.class));
    }

    @Test
    void thePageReadsTheParametersOfItsAddressFromTheRequest() throws Exception {
        XWiki xwiki = wikiAppXWiki();
        XWikiDocument stored = new XWikiDocument("project/_default", "Page");
        when(xwiki.getDocument(eq("project/_default/Page"), any(XWikiContext.class))).thenReturn(stored);
        XWikiRenderingEngine engine = mock(XWikiRenderingEngine.class);
        when(engine.renderDocument(same(stored), any(XWikiContext.class)))
                .thenAnswer(invocation -> "x: [" + invocation.<XWikiContext>getArgument(1).getRequest().getParameter("x") + "]");
        when(xwiki.getRenderingEngine()).thenReturn(engine);

        assertThat(withBaseUrl(() -> new WikiRenderer().render("project", "_default/Page", null, Map.of("x", "hello")))).isEqualTo("x: [hello]");
        assertThat(withBaseUrl(() -> new WikiRenderer().render("project", "_default/Page", null, null))).isEqualTo("x: [null]");
    }

    @ParameterizedTest
    @CsvSource({
            // a page of a project: Polarion looks for a page named without a project in that project
            "project, Space/Page, project/project/page/Space",
            "project, _default/Page, project/project/page/_default",
            "project, My Space/My Page, project/project/page/My%20Space",
            // a page of the repository: Polarion looks for a page named without a project in the repository
            "'', Space/Page, page/Space",
    })
    void theAddressInTheContextTellsPolarionWhereThePageIs(String projectId, String locationPath, String expectedLocation) throws Exception {
        XWiki xwiki = wikiAppXWiki();
        XWikiDocument page = new XWikiDocument();
        when(xwiki.getDocument(anyString(), any(XWikiContext.class))).thenReturn(page);
        rendersTheLocationPolarionReads(xwiki);

        assertThat(withBaseUrl(() -> new WikiRenderer().render(projectId, locationPath, null, null))).isEqualTo(expectedLocation);
    }

    @Test
    void theAddressOfAPageAtARevisionTellsPolarionWhereThePageIs() throws Exception {
        XWiki xwiki = wikiAppXWiki();
        when(xwiki.getDocument(any(XWikiDocument.class), eq("1234"), any(XWikiContext.class))).thenAnswer(invocation -> invocation.getArgument(0));
        rendersTheLocationPolarionReads(xwiki);

        assertThat(withBaseUrl(() -> new WikiRenderer().render("project", "Space/Page", "1234", null))).isEqualTo("project/project/page/Space");
    }

    @ParameterizedTest
    @CsvSource({
            "http://localhost, project, Space/Page, http://localhost/polarion/wiki/bin/view/project/project/page/Space/Page",
            "https://polarion.example:8443/, project, _default/Page, https://polarion.example:8443/polarion/wiki/bin/view/project/project/page/_default/Page",
            "http://localhost/polarion, '', Space/Page, http://localhost/polarion/wiki/bin/view/page/Space/Page",
            "http://localhost, project, My Space/100% {Page}?, http://localhost/polarion/wiki/bin/view/project/project/page/My%20Space/100%25%20%7BPage%7D%3F",
    })
    void thePageUrlIsTheOneOfAPageView(String baseUrl, String projectId, String locationPath, String expected) throws Exception {
        assertThat(WikiRenderer.getPageUrl(new URI(baseUrl).toURL(), projectId, locationPath)).hasToString(expected);
    }

    /**
     * The page renders as the location which Polarion's own parser reads from the address in the context.
     * {@link XWikiDocument#setFullName(String, XWikiContext)} looks for a page named without a project, like {@code Space.Page} or
     * {@code Space/Page}, in the project of this location.
     */
    private static void rendersTheLocationPolarionReads(XWiki xwiki) throws Exception {
        XWikiRenderingEngine engine = mock(XWikiRenderingEngine.class);
        when(engine.renderDocument(any(XWikiDocument.class), any(XWikiContext.class))).thenAnswer(invocation -> {
            XWikiContext context = invocation.getArgument(1);
            return RequestParser.parseQuery(RequestParser.getPathInfo(context), context).get("location");
        });
        when(xwiki.getRenderingEngine()).thenReturn(engine);
    }

    private static XWiki wikiAppXWiki() {
        XWiki xwiki = mock(XWiki.class);
        ServletContext wikiContext = mock(ServletContext.class);
        when(wikiContext.getAttribute(WikiRenderer.XWIKI_ATTRIBUTE)).thenReturn(xwiki);
        ServletContext ownContext = mock(ServletContext.class);
        when(ownContext.getContext(WikiRenderer.WIKI_CONTEXT_PATH)).thenReturn(wikiContext);
        WikiRenderer.setServletContext(ownContext);
        return xwiki;
    }

    private static void renders(XWiki xwiki, XWikiDocument document, String html) throws Exception {
        XWikiRenderingEngine engine = mock(XWikiRenderingEngine.class);
        when(engine.renderDocument(same(document), any(XWikiContext.class))).thenReturn(html);
        when(xwiki.getRenderingEngine()).thenReturn(engine);
    }

    private static String withBaseUrl(Callable<String> action) throws Exception {
        String baseUrl = System.getProperty("base.url");
        System.setProperty("base.url", "http://localhost/polarion");
        try {
            return action.call();
        } finally {
            if (baseUrl == null) {
                System.clearProperty("base.url");
            } else {
                System.setProperty("base.url", baseUrl);
            }
        }
    }

    @Test
    void aFailureOfRenderIsRethrownUnwrapped() {
        WikiRenderer renderer = new WikiRenderer();
        String baseUrl = System.getProperty("base.url");
        System.setProperty("base.url", "no-scheme");
        try {
            assertThatThrownBy(() -> renderer.render("project", "_default/Page", null, null))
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
