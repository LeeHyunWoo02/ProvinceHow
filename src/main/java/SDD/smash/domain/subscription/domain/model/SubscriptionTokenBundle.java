package SDD.smash.domain.subscription.domain.model;

import SDD.smash.global.exception.DomainException;
import SDD.smash.global.exception.ErrorCode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 확정 링크 하나에 실리는 확인 토큰 묶음. 지역마다 토큰이 따로 있고, 링크에는 {@code <t1>.<t2>} 처럼
 * 점으로 이어 붙인다. base64url 토큰에는 점이 나오지 않으므로 나누는 위치가 모호하지 않다.
 *
 * <p>토큰 하나짜리 묶음의 문자열은 예전 단일 토큰 링크와 같다 — 이미 보낸 링크도 그대로 읽힌다.
 * 저장하는 값이 아니다. 저장소에는 지역별 토큰의 해시만 남는다.
 */
public record SubscriptionTokenBundle(List<SubscriptionToken> tokens) {

    /** 한 신청이 담을 수 있는 지역 수와 같다. */
    public static final int MAX_SIZE = SubscriptionRegions.MAX_SIZE;

    private static final String SEPARATOR = ".";
    private static final Pattern SPLITTER = Pattern.compile(Pattern.quote(SEPARATOR));

    public SubscriptionTokenBundle {
        if (tokens == null || tokens.isEmpty() || tokens.stream().anyMatch(Objects::isNull)) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_LINK_INVALID, "유효하지 않은 링크입니다.");
        }
        tokens = List.copyOf(new LinkedHashSet<>(tokens));
        if (tokens.size() > MAX_SIZE) {
            throw new DomainException(ErrorCode.SUBSCRIPTION_LINK_INVALID, "유효하지 않은 링크입니다.");
        }
    }

    public static SubscriptionTokenBundle of(List<SubscriptionToken> tokens) {
        return new SubscriptionTokenBundle(tokens);
    }

    /**
     * 링크로 들어온 문자열을 묶음으로 읽는다. 조각이 {@value #MAX_SIZE}개를 넘거나, 형식이 틀린 조각이
     * 하나라도 있으면 링크 전체를 무효로 보고 empty 다. 같은 토큰이 거듭 오면 하나로 친다.
     */
    public static Optional<SubscriptionTokenBundle> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        // 한도보다 하나 더 나눠 보면 넘쳤는지 알 수 있다. 끝의 빈 조각("t1.")도 남겨 형식 오류로 걸러진다.
        String[] parts = SPLITTER.split(raw, MAX_SIZE + 1);
        if (parts.length > MAX_SIZE) {
            return Optional.empty();
        }
        List<SubscriptionToken> tokens = new ArrayList<>(parts.length);
        for (String part : parts) {
            Optional<SubscriptionToken> token = SubscriptionToken.parse(part);
            if (token.isEmpty()) {
                return Optional.empty();
            }
            tokens.add(token.get());
        }
        return Optional.of(new SubscriptionTokenBundle(tokens));
    }

    /** 링크에 싣는 문자열. */
    public String value() {
        return tokens.stream().map(SubscriptionToken::value).collect(Collectors.joining(SEPARATOR));
    }

    /** 원문이 로그에 찍히지 않게 한다. */
    @Override
    public String toString() {
        return "SubscriptionTokenBundle[" + tokens.size() + " x ***]";
    }
}
