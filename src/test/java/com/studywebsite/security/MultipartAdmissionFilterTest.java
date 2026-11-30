package com.studywebsite.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MultipartAdmissionFilterTest {

    @Test
    void excessUploadIsRejectedBeforeItsBodyOrChainIsTouched() throws Exception {
        MultipartAdmissionFilter filter = new MultipartAdmissionFilter(1);
        AtomicInteger reached = new AtomicInteger();
        MockHttpServletResponse second = new MockHttpServletResponse();

        // The first upload holds the only slot while a second one arrives.
        filter.doFilter(multipart(), new MockHttpServletResponse(), (request, response) -> {
            reached.incrementAndGet();
            filter.doFilter(multipart(), second, (r, s) -> reached.incrementAndGet());
        });

        assertThat(reached).hasValue(1);
        assertThat(second.getStatus()).isEqualTo(429);
        assertThat(second.getHeader("Retry-After")).isEqualTo("5");
        assertThat(second.getContentAsString()).contains("Uploads are busy");
    }

    @Test
    void failedUploadReleasesItsSlot() throws Exception {
        MultipartAdmissionFilter filter = new MultipartAdmissionFilter(1);
        FilterChain failing = (request, response) -> { throw new IOException("client disconnected"); };
        assertThatThrownBy(() -> filter.doFilter(multipart(), new MockHttpServletResponse(), failing))
                .isInstanceOf(IOException.class);

        AtomicInteger reached = new AtomicInteger();
        filter.doFilter(multipart(), new MockHttpServletResponse(), (request, response) -> reached.incrementAndGet());
        assertThat(reached).hasValue(1);
    }

    @Test
    void nonMultipartRequestsAreNeverThrottled() throws ServletException, IOException {
        MultipartAdmissionFilter filter = new MultipartAdmissionFilter(1);
        AtomicInteger reached = new AtomicInteger();
        filter.doFilter(multipart(), new MockHttpServletResponse(), (request, response) -> {
            MockHttpServletRequest json = new MockHttpServletRequest("POST", "/api/forum/posts");
            json.setContentType("application/json");
            filter.doFilter(json, new MockHttpServletResponse(), (r, s) -> reached.incrementAndGet());
        });
        assertThat(reached).hasValue(1);
    }

    @Test
    void outOfRangeConcurrencyIsRejectedAtStartup() {
        assertThatThrownBy(() -> new MultipartAdmissionFilter(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MultipartAdmissionFilter(33)).isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest multipart() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/learning-materials");
        request.setContentType("multipart/form-data; boundary=test");
        return request;
    }
}
