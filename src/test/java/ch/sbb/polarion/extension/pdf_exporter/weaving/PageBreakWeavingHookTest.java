package ch.sbb.polarion.extension.pdf_exporter.weaving;

import com.polarion.alm.server.html.ServerHtmlElement;
import com.polarion.alm.server.html.ServerHtmlNodeFactory;
import com.polarion.alm.shared.api.utils.html.HtmlAttributesBuilder;
import com.polarion.alm.shared.api.utils.html.HtmlTagBuilder;
import com.polarion.alm.shared.api.utils.html.HtmlTagSelector;
import com.polarion.alm.shared.api.utils.html.RichTextRenderTarget;
import com.polarion.alm.shared.html.HtmlElement;
import com.polarion.alm.shared.rt.RichTextRenderingContext;
import com.polarion.alm.shared.rt.parts.CommonRichTextPart;
import com.polarion.alm.shared.rt.parts.PartIdGenerator;
import com.polarion.alm.shared.rt.parts.impl.readonly.PageBreakPart;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.weaving.WeavingHook;
import org.osgi.framework.hooks.weaving.WovenClass;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class PageBreakWeavingHookTest {

    private static final String ORIENTATION = "data-is-landscape";
    private static final String PAPER_SIZE = "data-pdf-paper-size";

    private final PageBreakWeavingHook hook = new PageBreakWeavingHook();

    @Test
    @SuppressWarnings("unchecked")
    void registersAsWeavingHook() {
        BundleContext context = mock(BundleContext.class);
        ServiceRegistration<WeavingHook> registration = mock(ServiceRegistration.class);
        when(context.registerService(eq(WeavingHook.class), any(PageBreakWeavingHook.class), isNull())).thenReturn(registration);

        assertSame(registration, PageBreakWeavingHook.register(context));
    }

    @Test
    void weavesThePageBreakPartOnly() throws IOException {
        WovenClass pageBreakPart = wovenClass(PageBreakPart.class);
        WovenClass other = wovenClass(CommonRichTextPart.class);

        hook.weave(pageBreakPart);
        hook.weave(other);

        verify(pageBreakPart).setBytes(any(byte[].class));
        verify(other, never()).setBytes(any());
    }

    @Test
    void leavesAClassOfAnotherShapeAsItIs() throws IOException {
        assertNull(hook.weave(classBytes(CommonRichTextPart.class)));
        assertNull(hook.weave(new byte[]{1, 2, 3}));
    }

    @Test
    void tellsTheWovenClass() throws Exception {
        assertTrue(PageBreakWeavingHook.isWoven(wovenPart()));
        assertFalse(PageBreakWeavingHook.isWoven());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "A3")
    void rendersThePaperSizeNextToTheOrientation(String paperSize) throws Exception {
        HtmlAttributesBuilder attributes = mock(HtmlAttributesBuilder.class, RETURNS_SELF);
        HtmlTagBuilder tag = mock(HtmlTagBuilder.class);
        when(tag.attributes()).thenReturn(attributes);
        HtmlTagSelector<?> selector = mock(HtmlTagSelector.class);
        doReturn(tag).when(selector).div();
        RichTextRenderingContext context = mock(RichTextRenderingContext.class);
        when(context.getRenderTarget()).thenReturn(RichTextRenderTarget.SAVE);
        Class<?> woven = wovenPart();
        Method render = woven.getDeclaredMethod("render", HtmlTagSelector.class, RichTextRenderingContext.class, int.class);
        render.setAccessible(true);

        render.invoke(part(woven, element("true", paperSize)), selector, context, 0);

        verify(attributes).byName(ORIENTATION, "true");
        verify(attributes).byName(PAPER_SIZE, paperSize);
    }

    /** What somebody else saved in between is the current part, which is not the original one then. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "A3")
    void mergesTheChangeOfTheEditorIntoTheCurrentPart(String paperSize) throws Exception {
        Class<?> woven = wovenPart();
        HtmlElement current = element("false", "B5");

        part(woven, current).merge(null, part(woven, element("false", "B5")), part(woven, element("true", paperSize)));

        assertEquals("true", current.getAttribute().byName(ORIENTATION));
        assertEquals(paperSize, current.getAttribute().byName(PAPER_SIZE));
    }

    private static HtmlElement element(String landscape, String paperSize) {
        Element element = new Element("div").attr("id", "polarion_wiki macro name=page_break;params=uid=1").attr(ORIENTATION, landscape);
        if (paperSize != null) {
            element.attr(PAPER_SIZE, paperSize);
        }
        return new ServerHtmlElement(element, new ServerHtmlNodeFactory());
    }

    private static CommonRichTextPart part(Class<?> partClass, HtmlElement element) throws ReflectiveOperationException {
        return (CommonRichTextPart) partClass.getConstructor(HtmlElement.class, PartIdGenerator.class).newInstance(element, mock(PartIdGenerator.class));
    }

    private Class<?> wovenPart() throws IOException {
        byte[] woven = Objects.requireNonNull(hook.weave(classBytes(PageBreakPart.class)));
        return new ClassLoader(PageBreakPart.class.getClassLoader()) {
            private Class<?> define() {
                return defineClass(PageBreakPart.class.getName(), woven, 0, woven.length);
            }
        }.define();
    }

    private static WovenClass wovenClass(Class<?> target) throws IOException {
        WovenClass wovenClass = mock(WovenClass.class);
        when(wovenClass.getClassName()).thenReturn(target.getName());
        lenient().when(wovenClass.getBytes()).thenReturn(classBytes(target));
        return wovenClass;
    }

    private static byte[] classBytes(Class<?> target) throws IOException {
        try (InputStream stream = Objects.requireNonNull(target.getResourceAsStream("/" + target.getName().replace('.', '/') + ".class"))) {
            return stream.readAllBytes();
        }
    }
}
