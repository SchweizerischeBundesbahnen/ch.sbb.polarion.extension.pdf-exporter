package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import jakarta.servlet.http.HttpServletRequest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The request a Classic Wiki page is rendered with in an export: it carries the parameters of the page address and nothing else.
 * <p>
 * An export runs outside any request of the wiki web application, and {@link HttpServletRequest} has some 70 methods,
 * so this is a proxy. Every method it does not answer returns {@code null}, {@code false} or {@code 0}.
 */
final class WikiExportRequest implements InvocationHandler {

    private final @NotNull SortedMap<String, String> parameters = new TreeMap<>();

    private WikiExportRequest(@Nullable Map<String, String> parameters) {
        if (parameters != null) {
            parameters.forEach((name, value) -> {
                if (name != null && value != null) {
                    this.parameters.put(name, value);
                }
            });
        }
    }

    static @NotNull HttpServletRequest of(@Nullable Map<String, String> parameters) {
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(), new Class<?>[]{HttpServletRequest.class}, new WikiExportRequest(parameters));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) {
        return switch (method.getName()) {
            case "getParameter" -> args[0] == null ? null : parameters.get((String) args[0]);
            case "getParameterValues" -> args[0] == null || !parameters.containsKey((String) args[0]) ? null : new String[]{parameters.get((String) args[0])};
            case "getParameterMap" -> getParameterMap();
            case "getParameterNames" -> Collections.enumeration(parameters.keySet());
            case "getQueryString" -> getQueryString();
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "WikiExportRequest" + parameters;
            default -> defaultValue(method.getReturnType());
        };
    }

    private @NotNull Map<String, String[]> getParameterMap() {
        Map<String, String[]> map = new LinkedHashMap<>();
        parameters.forEach((name, value) -> map.put(name, new String[]{value}));
        return Collections.unmodifiableMap(map);
    }

    /**
     * XWiki puts the query string into the cache key of a rendered text, so two exports of a page with other values must not share it.
     */
    private @Nullable String getQueryString() {
        if (parameters.isEmpty()) {
            return null;
        }
        return parameters.entrySet().stream()
                .map(parameter -> encode(parameter.getKey()) + "=" + encode(parameter.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static @NotNull String encode(@NotNull String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    @VisibleForTesting
    static @Nullable Object defaultValue(@NotNull Class<?> type) {
        return type.isPrimitive() && type != void.class ? Array.get(Array.newInstance(type, 1), 0) : null;
    }
}
