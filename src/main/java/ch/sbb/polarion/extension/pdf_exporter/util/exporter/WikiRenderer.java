package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import com.xpn.xwiki.XWiki;
import com.xpn.xwiki.XWikiConfig;
import com.xpn.xwiki.XWikiContext;
import com.xpn.xwiki.doc.XWikiDocument;
import com.xpn.xwiki.render.DefaultXWikiRenderingEngine;
import com.xpn.xwiki.web.XWikiServletURLFactory;
import lombok.SneakyThrows;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.VisibleForTesting;

import java.net.URI;
import java.net.URL;
import java.nio.file.Path;

/**
 * Renders wiki page using internal polarion XWiki renderer.
 */
public class WikiRenderer {

    @SneakyThrows
    public String render(@NotNull String projectId, @NotNull String locationPath, String revision) {
        XWikiContext context = new XWikiContext();

        URL url = URI.create(System.getProperty("base.url")).toURL(); //is there any better way to get polarion url?
        context.setURL(url);
        context.setURLFactory(new XWikiServletURLFactory(url, null, null));

        //it would be great to find a less hacky solution
        XWiki xwiki = new XWiki(new XWikiConfig(getXWikiConfigPath(XWiki.class.getProtectionDomain().getCodeSource().getLocation().getPath())), context);
        context.setWiki(xwiki);

        XWikiDocument doc = new XWikiDocument();
        doc.setFullName("%s/%s".formatted(projectId, locationPath), context);
        XWikiDocument document = xwiki.getDocument(doc, revision, context);

        //taken from com.xpn.xwiki.pdf.impl.PdfExportImpl#createPD4ML
        context.setDoc(document);
        context.setAction("view");
        context.put("pdf_generate", "1");
        context.getWiki().prepareResources(context);

        return new DefaultXWikiRenderingEngine(xwiki, context).renderDocument(document, context);
    }

    /**
     * XWiki classes come in {@code WEB-INF/lib} of the wiki plugin, and {@code xwiki.cfg} lies in {@code WEB-INF}.
     */
    @VisibleForTesting
    static @NotNull String getXWikiConfigPath(@NotNull String xwikiJarPath) {
        return Path.of(xwikiJarPath).getParent().resolveSibling("xwiki.cfg").toString();
    }
}
