package SDD.smash.global.exception.handler;

import SDD.smash.global.exception.ErrorCode;
import org.springframework.http.HttpStatus;

import java.util.EnumMap;
import java.util.Map;

/**
 * ErrorCode → HttpStatus 매핑. HTTP 지식은 이 클래스에만 존재한다.
 *
 * <p>매핑이 없는 코드는 500 으로 떨어지므로, ErrorCode 를 추가하면 여기도 함께 추가한다.
 */
final class ErrorCodeHttpMapper {

    private static final Map<ErrorCode, HttpStatus> STATUS = new EnumMap<>(ErrorCode.class);

    static {
        STATUS.put(ErrorCode.ADDRESS_CODE_NOT_FOUND, HttpStatus.NOT_FOUND);
        STATUS.put(ErrorCode.JOB_CODE_NOT_FOUND, HttpStatus.NOT_FOUND);
        // 외부(사람인) 응답의 데이터 무결성 문제 = 서버측 문제이므로 500. 실제로는 어댑터가 잡아 건너뛴다.
        STATUS.put(ErrorCode.JOB_VACANCY_INVALID, HttpStatus.INTERNAL_SERVER_ERROR);
        STATUS.put(ErrorCode.JOB_PROFILE_INVALID, HttpStatus.INTERNAL_SERVER_ERROR);
        // 고용행정통계 값의 무결성 문제도 적재 소스(CSV)의 문제이므로 서버측 500 이다.
        STATUS.put(ErrorCode.JOB_STATISTICS_INVALID, HttpStatus.INTERNAL_SERVER_ERROR);
        STATUS.put(ErrorCode.INDUSTRY_CODE_NOT_FOUND, HttpStatus.NOT_FOUND);
        STATUS.put(ErrorCode.NOT_FOUND_YEARMONTH, HttpStatus.NOT_FOUND);

        STATUS.put(ErrorCode.PRICE_AMOUNT_NOT_VALID, HttpStatus.BAD_REQUEST);
        STATUS.put(ErrorCode.SCORE_OUT_OF_RANGE, HttpStatus.BAD_REQUEST);

        STATUS.put(ErrorCode.EMAIL_NOT_VALID, HttpStatus.BAD_REQUEST);
        // 구독 신청에 개인정보 수집·이용 동의가 없다. 프론트는 동의 체크를 안내한다.
        STATUS.put(ErrorCode.PRIVACY_CONSENT_REQUIRED, HttpStatus.BAD_REQUEST);
        // 한 신청에 담은 지역이 한도(중복 제외 5곳)를 넘었다. 프론트는 고를 수 있는 지역 수를 안내한다.
        STATUS.put(ErrorCode.SUBSCRIPTION_REGION_LIMIT_EXCEEDED, HttpStatus.BAD_REQUEST);
        STATUS.put(ErrorCode.SUBSCRIPTION_LINK_INVALID, HttpStatus.NOT_FOUND);
        // 확인 메일이 나가지 못했다(메일 서버 쪽 실패). 프론트는 "잠시 후 다시 시도"를 안내한다.
        STATUS.put(ErrorCode.SUBSCRIPTION_MAIL_SEND_FAILED, HttpStatus.BAD_GATEWAY);
        // 메일 발송 설정이 없어 신청 자체를 받지 않는다. 다시 시도해도 결과가 같다.
        STATUS.put(ErrorCode.SUBSCRIPTION_MAIL_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE);
        // 한 IP 의 구독 신청이 한도를 넘었다. 응답은 컨트롤러 앞의 IpRateLimitFilter 가 직접 쓴다(Retry-After 포함).
        STATUS.put(ErrorCode.SUBSCRIPTION_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);

        STATUS.put(ErrorCode.VALIDATION_FAILED, HttpStatus.BAD_REQUEST);
        STATUS.put(ErrorCode.BIND_FAILED, HttpStatus.BAD_REQUEST);
        STATUS.put(ErrorCode.MALFORMED_JSON, HttpStatus.BAD_REQUEST);
        STATUS.put(ErrorCode.METHOD_NOT_ALLOWED, HttpStatus.METHOD_NOT_ALLOWED);
        STATUS.put(ErrorCode.UNSUPPORTED_MEDIA_TYPE, HttpStatus.UNSUPPORTED_MEDIA_TYPE);

        STATUS.put(ErrorCode.OPENAI_SERVER_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        STATUS.put(ErrorCode.OPENAI_TOKEN_EXPIRED, HttpStatus.TOO_MANY_REQUESTS);
    }

    private ErrorCodeHttpMapper() {
    }

    static HttpStatus of(ErrorCode code) {
        return STATUS.getOrDefault(code, HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
