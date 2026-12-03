package com.callforge.identity;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter(3, 100);

    private int login(String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void limitsLoginsPerIpAddress() throws Exception {
        assertThat(login("10.0.0.1")).isEqualTo(200);
        assertThat(login("10.0.0.1")).isEqualTo(200);
        assertThat(login("10.0.0.1")).isEqualTo(200);
        assertThat(login("10.0.0.1")).isEqualTo(429);
        assertThat(login("10.0.0.2")).isEqualTo(200);
    }

    @Test
    void leavesOtherRequestsAlone() throws Exception {
        for (int i = 0; i < 10; i++) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/leads"), response, new MockFilterChain());
            assertThat(response.getStatus()).isEqualTo(200);
        }
    }
}
