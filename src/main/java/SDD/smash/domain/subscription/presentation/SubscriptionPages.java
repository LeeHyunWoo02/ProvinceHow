package SDD.smash.domain.subscription.presentation;

import SDD.smash.domain.subscription.application.dto.SubscriptionLinkView;
import org.springframework.web.util.HtmlUtils;

/** 메일 링크 결과 화면의 HTML. 외부 리소스를 불러오지 않고, 바깥에서 온 값은 전부 이스케이프한다. */
final class SubscriptionPages {

    private static final String INVALID_TITLE = "유효하지 않은 링크입니다";

    /** 개인정보 처리방침 링크. 확정 화면은 {@code /api/subscriptions/confirm} 이라 상대 경로로 가리킨다. */
    private static final String PRIVACY_NOTE =
            "<p class=\"note\">구독 정보는 <a href=\"privacy\">개인정보 처리방침</a>에 따라 처리됩니다.</p>\n";

    private SubscriptionPages() {
    }

    static String confirm(SubscriptionLinkView view, String token) {
        return switch (view.state()) {
            case READY -> page("구독 확정",
                    region(view) + "에 새 청년정책이 등록되면 이메일로 알려 드립니다. 아래 버튼을 누르면 구독이 완료됩니다.",
                    form("confirm", token, "구독 확정하기") + PRIVACY_NOTE);
            case DONE -> page("구독이 확정되었습니다",
                    region(view) + "에 새 청년정책이 등록되면 이메일로 알려 드리겠습니다. "
                            + "받는 메일마다 수신 거부 링크가 들어 있습니다.", PRIVACY_NOTE);
            case INVALID -> page(INVALID_TITLE,
                    "링크가 만료되었거나 올바르지 않습니다. 지방어때에서 다시 구독을 신청해 주세요.", "");
        };
    }

    static String unsubscribe(SubscriptionLinkView view, String token) {
        return switch (view.state()) {
            case READY -> page("수신 거부",
                    region(view) + " 새 청년정책 알림을 더 이상 받지 않으시겠어요? "
                            + "아래 버튼을 누르면 바로 해지되고 이메일 주소도 삭제됩니다.",
                    form("unsubscribe", token, "수신 거부하기"));
            case DONE -> page("수신 거부가 완료되었습니다",
                    region(view) + " 알림 구독을 해지하고 이메일 주소를 삭제했습니다. 더 이상 메일을 보내지 않습니다.", "");
            case INVALID -> page(INVALID_TITLE,
                    "이미 해지되었거나 올바르지 않은 링크입니다. 해지된 구독으로는 메일을 보내지 않습니다.", "");
        };
    }

    /** 링크가 다루는 지역들. 확정 링크는 여러 지역일 수 있다("경상북도 안동시, 전라남도 순천시"). */
    private static String region(SubscriptionLinkView view) {
        return "<strong>" + escape(String.join(", ", view.regionNames())) + "</strong>";
    }

    /** 토큰은 주소가 아니라 본문으로 보낸다. */
    private static String form(String action, String token, String label) {
        return """
                <form method="post" action="%s">
                  <input type="hidden" name="token" value="%s">
                  <button type="submit">%s</button>
                </form>
                """.formatted(action, escape(token), label);
    }

    private static String page(String title, String messageHtml, String formHtml) {
        return """
                <!DOCTYPE html>
                <html lang="ko">
                <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex, nofollow">
                <title>%s | 지방어때</title>
                <style>
                body{font-family:-apple-system,BlinkMacSystemFont,"Malgun Gothic",sans-serif;background:#f5f6f8;color:#222;margin:0;padding:24px}
                main{max-width:440px;margin:48px auto;background:#fff;border-radius:12px;padding:32px;box-shadow:0 1px 4px rgba(0,0,0,.08)}
                .brand{font-size:14px;color:#666;margin:0 0 12px}
                h1{font-size:20px;margin:0 0 16px}
                p{line-height:1.6;margin:0 0 20px}
                button{width:100%%;padding:14px;border:0;border-radius:8px;background:#2f6fed;color:#fff;font-size:16px;cursor:pointer}
                .note{font-size:13px;color:#666;margin:16px 0 0}
                a{color:#2f6fed}
                </style>
                </head>
                <body>
                <main>
                <p class="brand">지방어때</p>
                <h1>%s</h1>
                <p>%s</p>
                %s</main>
                </body>
                </html>
                """.formatted(title, title, messageHtml, formHtml);
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }
}
