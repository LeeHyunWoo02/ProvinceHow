package SDD.smash.global.security;

import SDD.smash.global.exception.ErrorCode;
import SDD.smash.global.exception.handler.ErrorResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * {@code target} 에 맞는 요청만 IP 단위로 제한한다. 넘으면 429 + Retry-After + API 오류 형식의 본문을 돌려주고
 * 뒤로 넘기지 않는다(컨트롤러가 실행되지 않으므로 메일도 DB 저장도 없다).
 *
 * <p>어느 경로를 제한할지는 생성하는 쪽(SecurityConfig)이 정한다. 이 클래스는 컨텍스트를 모른다.
 * <b>스프링 빈으로 등록하지 않는다</b> - 빈이면 서블릿 컨테이너가 보안 필터체인과 별개로 한 번 더 건다.
 *
 * <p>제한 확인이 예외로 실패하면(Redis 장애 등) 요청을 막지 않고 통과시킨다.
 */
@Slf4j
public class IpRateLimitFilter extends OncePerRequestFilter {

    private static final int LOGGED_HASH_LENGTH = 12;

    private final RequestMatcher target;
    private final SlidingWindowRateLimiter rateLimiter;
    private final IpHasher ipHasher;
    private final ErrorCode errorCode;
    private final byte[] body;

    public IpRateLimitFilter(RequestMatcher target, SlidingWindowRateLimiter rateLimiter, IpHasher ipHasher,
                             ErrorCode errorCode, String message) {
        this.target = target;
        this.rateLimiter = rateLimiter;
        this.ipHasher = ipHasher;
        this.errorCode = errorCode;
        try {
            this.body = new ObjectMapper().writeValueAsBytes(new ErrorResponse(errorCode.code(), message));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("요청 제한 응답 본문을 만들 수 없습니다.", e);
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !target.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        SlidingWindowRateLimiter.Decision decision = null;
        String client = null;
        try {
            client = ipHasher.hash(ClientIpResolver.resolve(request));
            decision = rateLimiter.tryAcquire(client);
        } catch (RuntimeException e) {
            log.warn("[ratelimit] 요청 제한 확인 실패 - 제한 없이 통과시킵니다 code={}", errorCode, e);
        }

        if (decision == null || decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = decision.retryAfterSeconds();
        if (decision.newlyLocked()) {
            // IP 원문은 남기지 않는다. 해시 앞부분만 찍는다.
            log.warn("[ratelimit] 한도 초과로 잠금 code={}, client={}, retryAfter={}s",
                    errorCode, client.substring(0, LOGGED_HASH_LENGTH), retryAfterSeconds);
        }

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }
}
