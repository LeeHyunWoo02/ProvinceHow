package SDD.smash.global.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * 요청 제한의 기준이 되는 클라이언트 IP 를 정한다. 클라이언트가 헤더로 바꿀 수 없는 값만 쓴다.
 *
 * <ul>
 *   <li>래퍼를 벗긴 <b>원본 요청</b>에서 읽는다. {@code server.forward-headers-strategy=framework} 의
 *       ForwardedHeaderFilter 는 {@code getRemoteAddr()} 을 {@code Forwarded}/{@code X-Forwarded-For} 의
 *       <b>맨 왼쪽</b> 값(클라이언트가 쓴 값)으로 바꾸고 헤더를 숨기므로, 감싼 요청을 믿으면 우회된다.</li>
 *   <li>직접 연결한 상대가 사설·루프백 주소(리버스 프록시)일 때만 {@code X-Forwarded-For} 의
 *       <b>맨 오른쪽</b> 값을 쓴다. 그 값은 프록시가 자신에게 연결한 상대를 적은 것이다.</li>
 *   <li>그 외(공인 주소가 직접 연결)에는 헤더를 무시하고 연결 주소를 쓴다.</li>
 *   <li>IPv6 는 /64 로 묶는다. 한 가입자가 /64 전체를 쓸 수 있어 주소 단위로는 제한이 무의미하다.</li>
 * </ul>
 */
public final class ClientIpResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final int MAX_LENGTH = 64;

    private static final String OCTET = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IPV4 = Pattern.compile(OCTET + "(\\." + OCTET + "){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request) {
        HttpServletRequest original = unwrap(request);
        String peer = original.getRemoteAddr();
        if (isProxy(peer)) {
            String forwarded = rightmostForwardedFor(original);
            if (forwarded != null) {
                return normalize(forwarded);
            }
        }
        return normalize(peer);
    }

    private static HttpServletRequest unwrap(HttpServletRequest request) {
        HttpServletRequest current = request;
        while (current instanceof HttpServletRequestWrapper wrapper
                && wrapper.getRequest() instanceof HttpServletRequest inner) {
            current = inner;
        }
        return current;
    }

    /** 헤더가 여러 줄이어도 마지막 줄의 마지막 값을 본다. */
    private static String rightmostForwardedFor(HttpServletRequest request) {
        Enumeration<String> lines = request.getHeaders(FORWARDED_FOR);
        String last = null;
        while (lines != null && lines.hasMoreElements()) {
            last = lines.nextElement();
        }
        if (last == null) {
            return null;
        }
        String rightmost = last.substring(last.lastIndexOf(',') + 1).strip();
        return rightmost.isEmpty() ? null : rightmost;
    }

    private static boolean isProxy(String peer) {
        InetAddress address = parse(peer);
        if (address == null) {
            return false;
        }
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || isUniqueLocal(address);
    }

    /** IPv6 사설 대역 fc00::/7 */
    private static boolean isUniqueLocal(InetAddress address) {
        return address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc;
    }

    private static String normalize(String raw) {
        String value = (raw == null) ? "" : raw.strip();
        InetAddress address = parse(value);
        if (address instanceof Inet6Address) {
            return HexFormat.of().formatHex(address.getAddress(), 0, 8) + "/64";
        }
        if (address != null) {
            return address.getHostAddress();
        }
        // IP 로 읽히지 않는 값은 길이만 제한해 그대로 쓴다(어차피 해시된다).
        String lower = value.toLowerCase();
        return lower.length() > MAX_LENGTH ? lower.substring(0, MAX_LENGTH) : lower;
    }

    /** IP 리터럴만 해석한다. 형식을 먼저 걸러 호스트 이름 조회(DNS)가 일어나지 않게 한다. */
    private static InetAddress parse(String value) {
        if (value == null) {
            return null;
        }
        String literal = value.strip();
        int zone = literal.indexOf('%');
        if (zone >= 0) {
            literal = literal.substring(0, zone);
        }
        boolean ipv6 = literal.indexOf(':') >= 0;
        if (!(ipv6 ? IPV6 : IPV4).matcher(literal).matches()) {
            return null;
        }
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException e) {
            return null;
        }
    }
}
