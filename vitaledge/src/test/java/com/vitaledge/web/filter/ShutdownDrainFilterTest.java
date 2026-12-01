package com.vitaledge.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vitaledge.service.ShutdownFlag;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * B10: unit tests for {@link ShutdownDrainFilter}.
 *
 * <p>Hermetic: no Spring context. The {@link ShutdownFlag} is driven directly and
 * the servlet request/response/chain are mocked, so both the drain (503) and the
 * health-endpoint exemption paths are exercised deterministically.</p>
 */
class ShutdownDrainFilterTest {

    @Test
    void passesThroughWhenNotShuttingDown() throws Exception {
        ShutdownFlag flag = new ShutdownFlag();
        ShutdownDrainFilter filter = new ShutdownDrainFilter(flag);

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        FilterChain chain = Mockito.mock(FilterChain.class);
        when(request.getRequestURI()).thenReturn("/api/v1/products");

        filter.doFilter(request, response, chain);

        verify(chain, times(1)).doFilter(request, response);
        verify(response, never()).setStatus(503);
    }

    @Test
    void returns503WhenShuttingDown() throws Exception {
        ShutdownFlag flag = new ShutdownFlag();
        flag.shutdown();
        ShutdownDrainFilter filter = new ShutdownDrainFilter(flag);

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        FilterChain chain = Mockito.mock(FilterChain.class);
        when(request.getRequestURI()).thenReturn("/api/v1/products");

        StringWriter body = new StringWriter();
        PrintWriter writer = new PrintWriter(body);
        when(response.getWriter()).thenReturn(writer);

        filter.doFilter(request, response, chain);

        verify(response, times(1)).setStatus(503);
        verify(chain, never()).doFilter(request, response);
        writer.flush();
        assertTrue(body.toString().contains("Service unavailable"));
        assertTrue(body.toString().contains("\"status\":503"));
    }

    @Test
    void healthEndpointsAreExemptFromDrainWhenShuttingDown() throws Exception {
        ShutdownFlag flag = new ShutdownFlag();
        flag.shutdown();
        ShutdownDrainFilter filter = new ShutdownDrainFilter(flag);

        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        HttpServletResponse response = Mockito.mock(HttpServletResponse.class);
        FilterChain chain = Mockito.mock(FilterChain.class);
        when(request.getRequestURI()).thenReturn("/health/ready");

        filter.doFilter(request, response, chain);

        // Health endpoints must still be served so the container can detect state.
        verify(chain, times(1)).doFilter(request, response);
        verify(response, never()).setStatus(503);
    }
}
