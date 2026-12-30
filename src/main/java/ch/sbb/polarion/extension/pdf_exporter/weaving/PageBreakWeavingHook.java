package ch.sbb.polarion.extension.pdf_exporter.weaving;

import com.polarion.alm.shared.rt.parts.impl.readonly.PageBreakPart;
import com.polarion.core.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.weaving.WeavingHook;
import org.osgi.framework.hooks.weaving.WovenClass;

import java.util.Arrays;

/**
 * Weaves Polarion's {@code PageBreakPart} when Equinox loads it, see {@link PageBreakPartWeaver}.
 * <p>
 * Equinox calls a weaving hook only for a class it has not loaded yet. After a hot redeploy onto a Polarion which already loaded the class
 * without the hook, the weave applies after a restart.
 */
public final class PageBreakWeavingHook implements WeavingHook {

    private static final Logger logger = Logger.getLogger(PageBreakWeavingHook.class);

    public static @NotNull ServiceRegistration<WeavingHook> register(@NotNull BundleContext context) {
        return context.registerService(WeavingHook.class, new PageBreakWeavingHook(), null);
    }

    /**
     * Whether Polarion keeps the paper size of a page break. When it does not, the next save of a document drops the paper sizes in it.
     */
    public static boolean isWoven() {
        return isWoven(PageBreakPart.class);
    }

    @VisibleForTesting
    static boolean isWoven(@NotNull Class<?> partClass) {
        return Arrays.stream(partClass.getDeclaredFields()).anyMatch(field -> PageBreakPartWeaver.MARKER_FIELD.equals(field.getName()));
    }

    @Override
    public void weave(WovenClass wovenClass) {
        if (PageBreakPartWeaver.TARGET_CLASS.equals(wovenClass.getClassName())) {
            byte[] woven = weave(wovenClass.getBytes());
            if (woven != null) {
                wovenClass.setBytes(woven);
            }
        }
    }

    /**
     * @return the woven class, or {@code null} if the class stays unchanged
     */
    @VisibleForTesting
    byte @Nullable [] weave(byte @NotNull [] classBytes) {
        try {
            byte[] woven = new PageBreakPartWeaver().weave(classBytes);
            if (woven == null) {
                logger.error(PageBreakPartWeaver.TARGET_CLASS + " does not have the expected code, the paper size of page breaks is not available");
            } else {
                logger.info("Polarion keeps the paper size of page breaks: " + PageBreakPartWeaver.TARGET_CLASS + " is woven");
            }
            return woven;
        } catch (RuntimeException e) { // Equinox drops a hook which throws, and fails to load the class
            logger.error("Cannot weave " + PageBreakPartWeaver.TARGET_CLASS + ", the paper size of page breaks is not available", e);
            return null;
        }
    }
}
