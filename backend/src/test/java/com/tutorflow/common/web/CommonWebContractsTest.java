package com.tutorflow.common.web;

import java.util.UUID;

import com.tutorflow.common.error.ErrorCode;
import com.tutorflow.common.error.GlobalExceptionHandler;
import com.tutorflow.common.tenant.TenantContext;
import com.tutorflow.common.tenant.TenantContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommonWebContractsTest {

    @Test
    void boundedPageableClampsOversizedPageRequests() {
        Pageable oversized = PageResponse.boundedPageable(-3, 500, Sort.by("createdAt"));
        assertThat(oversized.getPageNumber()).isZero();
        assertThat(oversized.getPageSize()).isEqualTo(PageResponse.MAX_PAGE_SIZE);

        Pageable defaultSized = PageResponse.boundedPageable(1, 0, null);
        assertThat(defaultSized.getPageNumber()).isEqualTo(1);
        assertThat(defaultSized.getPageSize()).isEqualTo(PageResponse.DEFAULT_PAGE_SIZE);
    }

    @Test
    void problemDetailIncludesStandardMetadata() {
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-test-12345");
        try {
            ProblemDetail problem = GlobalExceptionHandler.buildProblem(
                    ErrorCode.CONFLICT,
                    "Duplicate admission number.",
                    "/api/v1/students",
                    null
            );

            assertThat(problem.getStatus()).isEqualTo(409);
            assertThat(problem.getProperties())
                    .containsEntry("errorCode", "CONFLICT")
                    .containsEntry("correlationId", "corr-test-12345")
                    .containsKey("timestamp");
        } finally {
            MDC.clear();
        }
    }

    @Test
    void correlationFilterClearsTenantContextAndMdcEvenOnFailure() {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/system/health");
        request.addHeader(CorrelationIdFilter.HEADER_NAME, "req-12345678");
        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain failingChain = (req, res) -> {
            TenantContextHolder.set(new TenantContext(UUID.randomUUID(), UUID.randomUUID(), "ADMIN"));
            throw new ServletException("Simulated failure");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failingChain))
                .isInstanceOf(ServletException.class);

        assertThat(response.getHeader(CorrelationIdFilter.HEADER_NAME)).isEqualTo("req-12345678");
        assertThat(TenantContextHolder.get()).isEmpty();
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
}
