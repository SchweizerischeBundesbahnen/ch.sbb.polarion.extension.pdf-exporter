package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import com.polarion.alm.server.util.VelocityInstanceFilter;
import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiConfig;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.doc.XWikiDocument;
import com.xpn.xwiki.web.XWikiServletRequest;
import com.xpn.xwiki.web.XWikiServletURLFactory;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import lombok.SneakyThrows;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Renders wiki page using internal polarion XWiki renderer.
 */
public class WikiRenderer {

    @VisibleForTesting
    static final String WIKI_CONTEXT_PATH = "/polarion/wiki";
    // XWiki.getXWiki keeps the XWiki instance of the wiki web application under this servlet context attribute.
    @VisibleForTesting
    static final String XWIKI_ATTRIBUTE = "xwiki";

    private static final AtomicReference<ServletContext> servletContext = new AtomicReference<>();

    /**
     * @param context any servlet context of this extension; Polarion allows cross-context access, so it reaches the wiki web application
     */
    public static void setServletContext(@Nullable ServletContext context) {
        servletContext.set(context);
    }

    /**
     * @param parameters the parameters of the page address, which the page reads as {@code $request} and {@code $pageParameters}
     */
    @SneakyThrows
    public String render(@NotNull String projectId, @NotNull String locationPath, String revision, @Nullable Map<String, String> parameters) {
        return inRequestScopedVelocity(new VelocityInstanceFilter(), () -> renderDocument(projectId, locationPath, revision, parameters));
    }

    /**
     * Outside {@link VelocityInstanceFilter}, which wraps every request of the wiki web application but not of this one,
     * XWiki evaluates Velocity on the global runtime, so a {@code #macro} of one page stays defined for every later export.
     * Inside it, each call gets a runtime of its own, as a page view does.
     */
    @VisibleForTesting
    static <T> T inRequestScopedVelocity(@NotNull Filter velocityInstanceFilter, @NotNull Callable<T> action) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        velocityInstanceFilter.doFilter(null, null, (request, response) -> {
            try {
                result.set(action.call());
            } catch (Exception e) {
                failure.set(e);
            }
        });
        if (failure.get() != null) {
            throw failure.get();
        }
        return result.get();
    }

    @SneakyThrows
    private String renderDocument(@NotNull String projectId, @NotNull String locationPath, String revision, @Nullable Map<String, String> parameters) {
        XWikiContext context = new XWikiContext();
        // XWikiVelocityRenderer binds $request and $pageParameters to the request of the context; without one they have no values.
        context.setRequest(new XWikiServletRequest(WikiExportRequest.of(parameters)));

        URL url = URI.create(System.getProperty("base.url")).toURL(); //is there any better way to get polarion url?
        context.setURL(getPageUrl(url, projectId, locationPath));
        context.setURLFactory(new XWikiServletURLFactory(url, null, null));

        // Other extensions add renderers to the rendering engine of the wiki web application, for example api-extender for {velocityV2} regions.
        // A private XWiki instance has only the default renderers, so it is used only until the first wiki request creates the shared one.
        XWiki xwiki = sharedOrPrivate(getWikiAppXWikiAttribute(), XWiki.class, () -> createPrivateXWiki(context));
        context.setWiki(xwiki);

        String fullName = "%s/%s".formatted(projectId, locationPath);
        // XWiki.getDocument(XWikiDocument, String, XWikiContext) loads nothing for an empty revision: it returns a new document whose
        // content is a line break. The page body still renders, because the rendering engine reloads the text, but $doc is that document.
        XWikiDocument document;
        if (revision == null || revision.isEmpty()) {
            document = xwiki.getDocument(fullName, context);
        } else {
            XWikiDocument doc = new XWikiDocument();
            doc.setFullName(fullName, context);
            document = xwiki.getDocument(doc, revision, context);
        }

        //taken from com.xpn.xwiki.pdf.impl.PdfExportImpl#createPD4ML
        context.setDoc(document);
        context.setAction("view");
        context.put("pdf_generate", "1");
        context.getWiki().prepareResources(context);

        return xwiki.getRenderingEngine().renderDocument(document, context);
    }

    /**
     * The address of the page view. {@link XWikiDocument#setFullName(String, XWikiContext)} takes the project of a page name without one,
     * like {@code Space.Page} or {@code Space/Page}, from the address in the context. An address which names no project makes it look
     * for a page of the repository. Polarion has no API which returns this address: {@code com.polarion.alm.wiki.WikiPlugin} builds
     * the same one by hand when it renders wiki markup outside a wiki request.
     */
    @VisibleForTesting
    static @NotNull URL getPageUrl(@NotNull URL baseUrl, @NotNull String projectId, @NotNull String locationPath) throws URISyntaxException, MalformedURLException {
        String project = projectId.isEmpty() ? "" : "project/%s/".formatted(projectId);
        String path = "%s/bin/view/%spage/%s".formatted(WIKI_CONTEXT_PATH, project, locationPath);
        // this constructor quotes the characters a path must not contain
        return new URI(baseUrl.getProtocol(), baseUrl.getAuthority(), path, null, null).toURL();
    }

    @VisibleForTesting
    static <T> @NotNull T sharedOrPrivate(@Nullable Object shared, @NotNull Class<T> type, @NotNull Supplier<T> privateInstance) {
        return type.isInstance(shared) ? type.cast(shared) : privateInstance.get();
    }

    @SneakyThrows
    private static @NotNull XWiki createPrivateXWiki(@NotNull XWikiContext context) {
        //it would be great to find a less hacky solution
        return new XWiki(new XWikiConfig(getXWikiConfigPath(Path.of(XWiki.class.getProtectionDomain().getCodeSource().getLocation().toURI()))), context);
    }

    @VisibleForTesting
    static @Nullable Object getWikiAppXWikiAttribute() {
        ServletContext current = servletContext.get();
        ServletContext wikiContext = current != null ? current.getContext(WIKI_CONTEXT_PATH) : null;
        return wikiContext != null ? wikiContext.getAttribute(XWIKI_ATTRIBUTE) : null;
    }

    /**
     * XWiki classes come in {@code WEB-INF/lib} of the wiki plugin, and {@code xwiki.cfg} lies in {@code WEB-INF}.
     */
    @VisibleForTesting
    static @NotNull String getXWikiConfigPath(@NotNull Path xwikiJar) {
        return xwikiJar.getParent().resolveSibling("xwiki.cfg").toString();
    }
}
