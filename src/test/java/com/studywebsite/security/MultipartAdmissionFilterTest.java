package com.studywebsite.security;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.assertj.core.api.Assertions.*;

class MultipartAdmissionFilterTest {
    private MockHttpServletRequest upload() {
        var request = new MockHttpServletRequest("POST", "/api/forum/posts");
        request.setContentType("multipart/form-data; boundary=test");
        return request;
    }

    @Test void excessUploadIsRejectedBeforeItsBodyOrChainIsTouched() throws Exception {
        var filter = new MultipartAdmissionFilter(1);
        filter.doFilter(upload(), new MockHttpServletResponse(), (request, response) -> {
            var denied = new MockHttpServletResponse();
            filter.doFilter(upload(), denied, (req, res) -> fail("Must not parse another multipart request"));
            assertThat(denied.getStatus()).isEqualTo(429);
            assertThat(denied.getHeader("Retry-After")).isEqualTo("5");
            // Ordinary reads remain available while every upload slot is occupied.
            var read = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/api/forum/posts"), read,
                    (req, res) -> res.getWriter().write("read available"));
            assertThat(read.getContentAsString()).isEqualTo("read available");
        });
        filter.doFilter(upload(), new MockHttpServletResponse(), (req, res) -> res.getWriter().write("released"));
    }

    @Test void failedUploadReleasesAdmissionSlot() throws Exception {
        var filter = new MultipartAdmissionFilter(1);
        assertThatThrownBy(() -> filter.doFilter(upload(), new MockHttpServletResponse(),
                (req, res) -> { throw new IOException("Simulated parser failure"); })).isInstanceOf(IOException.class);
        var response = new MockHttpServletResponse();
        filter.doFilter(upload(), response, (req, res) -> res.getWriter().write("accepted"));
        assertThat(response.getContentAsString()).isEqualTo("accepted");
    }
}
