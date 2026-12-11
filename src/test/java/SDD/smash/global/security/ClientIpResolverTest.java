package SDD.smash.global.security;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.ForwardedHeaderFilter;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    private static final String PROXY = "172.18.0.5";          // compose 네트워크 안의 Caddy
    private static final String CLIENT = "198.51.100.23";

    @Test
    @DisplayName("프록시 뒤에서는 X-Forwarded-For 의 맨 오른쪽 값을 쓴다")
    void usesRightmostForwardedForBehindProxy() {
        assertThat(ClientIpResolver.resolve(request(PROXY, CLIENT))).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("클라이언트가 왼쪽에 끼워 넣은 값은 결과를 바꾸지 못한다")
    void ignoresValuesTheClientPrepended() {
        assertThat(ClientIpResolver.resolve(request(PROXY, "1.1.1.1, " + CLIENT))).isEqualTo(CLIENT);
        assertThat(ClientIpResolver.resolve(request(PROXY, "2.2.2.2,3.3.3.3 ,  " + CLIENT))).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("헤더가 여러 줄이면 마지막 줄(프록시가 붙인 줄)을 본다")
    void usesLastHeaderLine() {
        MockHttpServletRequest request = request(PROXY, "9.9.9.9");
        request.addHeader("X-Forwarded-For", CLIENT);

        assertThat(ClientIpResolver.resolve(request)).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("공인 주소가 직접 연결하면 X-Forwarded-For 를 믿지 않고 연결 주소를 쓴다")
    void ignoresForwardedForFromPublicPeer() {
        assertThat(ClientIpResolver.resolve(request(CLIENT, "1.1.1.1"))).isEqualTo(CLIENT);
        assertThat(ClientIpResolver.resolve(request(CLIENT, "2.2.2.2"))).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("헤더가 없거나 값이 비어 있으면 연결 주소를 쓴다")
    void fallsBackToPeer() {
        assertThat(ClientIpResolver.resolve(request(PROXY, null))).isEqualTo(PROXY);
        assertThat(ClientIpResolver.resolve(request(PROXY, "1.1.1.1, "))).isEqualTo(PROXY);
    }

    @Test
    @DisplayName("ForwardedHeaderFilter 가 바꿔 놓은 remoteAddr(클라이언트가 보낸 Forwarded 값)에 속지 않는다")
    void seesThroughForwardedHeaderFilter() throws Exception {
        MockHttpServletRequest original = request(PROXY, "7.7.7.7, " + CLIENT);
        original.addHeader("Forwarded", "for=6.6.6.6");
        AtomicReference<HttpServletRequest> wrapped = new AtomicReference<>();

        new ForwardedHeaderFilter().doFilter(original, new MockHttpServletResponse(),
                (request, response) -> wrapped.set((HttpServletRequest) request));

        // server.forward-headers-strategy=framework 에서 보안 필터가 받는 요청의 모습
        assertThat(wrapped.get().getRemoteAddr()).isEqualTo("6.6.6.6");
        assertThat(wrapped.get().getHeader("X-Forwarded-For")).isNull();
        assertThat(ClientIpResolver.resolve(wrapped.get())).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("IPv6 는 /64 단위로 묶는다")
    void groupsIpv6BySlash64() {
        String first = ClientIpResolver.resolve(request(PROXY, "2001:db8:1:2:aaaa::1"));
        String sameSubnet = ClientIpResolver.resolve(request(PROXY, "2001:DB8:1:2:bbbb:cccc:dddd:2"));
        String otherSubnet = ClientIpResolver.resolve(request(PROXY, "2001:db8:1:3::1"));

        assertThat(first).isEqualTo("20010db800010002/64").isEqualTo(sameSubnet);
        assertThat(otherSubnet).isNotEqualTo(first);
    }

    @Test
    @DisplayName("IPv4 를 감싼 IPv6 표기는 같은 IPv4 로 본다")
    void treatsIpv4MappedAddressAsIpv4() {
        assertThat(ClientIpResolver.resolve(request(PROXY, "::ffff:" + CLIENT))).isEqualTo(CLIENT);
    }

    @Test
    @DisplayName("IP 로 읽히지 않는 값은 길이를 제한해 그대로 쓴다")
    void boundsUnparseableValue() {
        assertThat(ClientIpResolver.resolve(request(PROXY, "Unknown"))).isEqualTo("unknown");
        assertThat(ClientIpResolver.resolve(request(PROXY, "x".repeat(500)))).hasSize(64);
    }

    private MockHttpServletRequest request(String remoteAddr, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/subscriptions");
        request.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        return request;
    }
}
