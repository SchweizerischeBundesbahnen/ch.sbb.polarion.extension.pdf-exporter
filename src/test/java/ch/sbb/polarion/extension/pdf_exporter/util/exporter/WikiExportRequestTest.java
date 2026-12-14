package ch.sbb.polarion.extension.pdf_exporter.util.exporter;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WikiExportRequestTest {

    @Test
    void aParameterOfTheAddressIsReturned() {
        HttpServletRequest request = WikiExportRequest.of(Map.of("x", "hello"));

        assertThat(request.getParameter("x")).isEqualTo("hello");
        assertThat(request.getParameterValues("x")).containsExactly("hello");
    }

    @Test
    void aParameterNotInTheAddressIsNull() {
        HttpServletRequest request = WikiExportRequest.of(Map.of("x", "hello"));

        assertThat(request.getParameter("y")).isNull();
        assertThat(request.getParameterValues("y")).isNull();
        assertThat(request.getParameter(null)).isNull();
        assertThat(request.getParameterValues(null)).isNull();
    }

    @Test
    void allParametersAreListed() {
        HttpServletRequest request = WikiExportRequest.of(Map.of("b", "2", "a", "1"));

        assertThat(Collections.list(request.getParameterNames())).containsExactly("a", "b");
        assertThat(request.getParameterMap()).containsOnlyKeys("a", "b");
        assertThat(request.getParameterMap().get("a")).containsExactly("1");
    }

    @Test
    void theQueryStringIsEncodedInTheOrderOfTheNames() {
        HttpServletRequest request = WikiExportRequest.of(Map.of("b", "x y", "a", "ä&="));

        assertThat(request.getQueryString()).isEqualTo("a=%C3%A4%26%3D&b=x+y");
    }

    @Test
    void withoutParametersTheRequestIsEmpty() {
        HttpServletRequest request = WikiExportRequest.of(null);

        assertThat(request.getParameter("x")).isNull();
        assertThat(request.getParameterMap()).isEmpty();
        assertThat(request.getParameterNames().hasMoreElements()).isFalse();
        assertThat(request.getQueryString()).isNull();
    }

    @Test
    void aNullNameOrValueIsLeftOut() {
        Map<String, String> parameters = new HashMap<>();
        parameters.put("x", null);
        parameters.put(null, "hello");
        parameters.put("y", "kept");

        HttpServletRequest request = WikiExportRequest.of(parameters);

        assertThat(request.getParameterMap()).containsOnlyKeys("y");
    }

    @Test
    void everyOtherMethodReturnsTheDefaultOfItsType() {
        HttpServletRequest request = WikiExportRequest.of(Map.of("x", "hello"));

        assertThat(request.getSession()).isNull();
        assertThat(request.getHeader("Accept-Language")).isNull();
        assertThat(request.getCookies()).isNull();
        assertThat(request.getUserPrincipal()).isNull();
        assertThat(request.isSecure()).isFalse();
        assertThat(request.getContentLength()).isZero();
        assertThat(request.getDateHeader("Date")).isZero();
    }

    @Test
    void theRequestEqualsOnlyItself() {
        HttpServletRequest request = WikiExportRequest.of(Map.of());

        assertThat(request).isEqualTo(request).isNotEqualTo(WikiExportRequest.of(Map.of()));
        assertThat(request.hashCode()).isEqualTo(System.identityHashCode(request));
        assertThat(request).hasToString("WikiExportRequest{}");
    }

    @Test
    void voidHasNoDefault() {
        assertThat(WikiExportRequest.defaultValue(void.class)).isNull();
        assertThat(WikiExportRequest.defaultValue(String.class)).isNull();
        assertThat(WikiExportRequest.defaultValue(char.class)).isEqualTo('\0');
    }
}
