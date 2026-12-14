package SDD.smash.domain.subscription.presentation;

import org.springframework.web.util.HtmlUtils;

/**
 * 관심 지역 알림 구독의 개인정보 처리방침 화면(HTML).
 *
 * <p>목차는 개인정보보호위원회 「개인정보 처리방침 작성지침」(2026. 4.)의 항목 순서를 따르고, 해당하지 않는
 * 항목도 "하지 않는다"고 밝혀 둔다. 내용은 지금 코드가 실제로 하는 일과 맞춰 쓴다(이슈 #31).
 * 동작을 바꾸면 이 문구도 함께 바꾼다:
 * <ul>
 *   <li>보유 기간 — 미확정 신청 삭제({@code subscription.confirm-token-ttl}), 수신 거부 시 삭제,
 *       신청 IP 해시 보관({@code subscription.rate-limit.window})</li>
 *   <li>처리 위탁·국외 이전 — 메일 발송 업체(지금은 Brevo SAS)와 프론트엔드 호스팅(Vercel Inc., 구독 신청
 *       요청을 {@code vercel.json} rewrite 로 이 서버에 전달한다). 업체나 경로를 바꾸면 해당 항목을 고친다.
 *       Brevo 의 법인명·주소·연락처는 Brevo 개인정보 처리방침(2025. 10. 1. 개정)에서 옮겼다</li>
 *   <li>전송 구간 암호화 — 프론트 rewrite 대상이 {@code https://} 라는 전제다(프론트 저장소 {@code vercel.json})</li>
 *   <li>서버·DB 보관 — 운영 서버가 Oracle Cloud Infrastructure 도쿄 리전({@code ap-tokyo-1})에 있다
 *       (2026-12-14 서버 메타데이터로 확인). 서버를 옮기면 국외 이전 ③ 항목을 고친다</li>
 *   <li>쿠키 — 구독 경로의 화면과 API 는 쿠키를 쓰지 않는다(통합 테스트가 확인한다)</li>
 *   <li>백업 — 운영 DB 백업을 두지 않는다는 전제로 "삭제하면 복구되지 않는다"고 쓴다(2026-12-14 운영자 확인).
 *       백업을 시작하면 파기 항목에 백업 보관 기간을 더한다</li>
 * </ul>
 * 개인정보 보호책임자의 이름·연락처는 공개 저장소에 넣지 않고 설정으로 받는다.
 */
final class PrivacyPolicyPage {

    /** 시행일. 내용을 바꿔 배포할 때 함께 바꾸고, 아래 변경 이력에도 한 줄을 더한다. */
    static final String EFFECTIVE_DATE = "2026년 12월 14일";

    private static final String NOT_REGISTERED = "(등록 예정)";

    private PrivacyPolicyPage() {
    }

    static String render(String officerName, String contactEmail) {
        String officer = isBlank(officerName) ? NOT_REGISTERED : escape(officerName.strip());
        String contact = isBlank(contactEmail) ? NOT_REGISTERED
                : "<a href=\"mailto:%1$s\">%1$s</a>".formatted(escape(contactEmail.strip()));
        return TEMPLATE.formatted(officer, contact, EFFECTIVE_DATE);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value);
    }

    // %1$s 보호책임자 이름, %2$s 연락처(HTML), %3$s 시행일. CSS 의 % 는 %% 로 쓴다.
    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="ko">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>개인정보 처리방침 | 지방어때</title>
            <style>
            body{font-family:-apple-system,BlinkMacSystemFont,"Malgun Gothic",sans-serif;background:#f5f6f8;color:#222;margin:0;padding:24px}
            main{max-width:760px;margin:32px auto;background:#fff;border-radius:12px;padding:32px;box-shadow:0 1px 4px rgba(0,0,0,.08);line-height:1.7}
            .brand{font-size:14px;color:#666;margin:0 0 12px}
            h1{font-size:22px;margin:0 0 8px}
            h2{font-size:17px;margin:32px 0 8px}
            p,ul,ol{margin:0 0 12px}
            li{margin:2px 0}
            table{width:100%%;border-collapse:collapse;margin:0 0 12px;font-size:14px}
            th,td{border:1px solid #ddd;padding:8px;text-align:left;vertical-align:top}
            th{background:#f0f2f5;width:30%%}
            .meta{color:#666;font-size:14px}
            .summary{background:#f7f9fc;border:1px solid #dde4f0;border-radius:8px;padding:16px;margin:16px 0 8px}
            .summary h2{margin-top:0}
            nav ol{columns:2;font-size:14px;padding-left:20px}
            a{color:#2f6fed}
            </style>
            </head>
            <body>
            <main>
            <p class="brand">지방어때</p>
            <h1>개인정보 처리방침</h1>
            <p class="meta">관심 지역 새 청년정책 알림 구독 · 시행일 %3$s</p>
            <p>지방어때(이하 "서비스")는 「개인정보 보호법」 제30조에 따라 정보주체의 개인정보를 보호하고 이와 관련한
            고충을 신속하고 원활하게 처리할 수 있도록 다음과 같이 개인정보 처리방침을 수립·공개합니다.
            이 방침은 회원가입 없이 이메일 주소만으로 관심 지역의 새 청년정책 소식을 받는 <strong>알림 구독</strong>에 적용됩니다.</p>

            <section class="summary">
            <h2>한눈에 보기</h2>
            <table>
            <tr><th>처리 항목</th><td>이메일 주소, 관심 지역(시·군·구)</td></tr>
            <tr><th>처리 목적</th><td>구독 확인, 관심 지역 새 청년정책 알림 메일 발송, 부정 신청 방지</td></tr>
            <tr><th>보유 기간</th><td>구독 해지(수신 거부) 시까지. 확정하지 않은 신청은 24시간 후 삭제</td></tr>
            <tr><th>제3자 제공</th><td>없음</td></tr>
            <tr><th>처리 위탁·국외 이전</th><td>메일 발송: Brevo SAS(프랑스) · 웹사이트 운영과 요청 전달: Vercel Inc.(미국) · 서버·데이터베이스 운영: Oracle(일본)</td></tr>
            <tr><th>문의</th><td>개인정보 보호책임자 %2$s</td></tr>
            </table>
            </section>

            <nav>
            <ol>
            <li>개인정보의 처리 목적</li>
            <li>처리하는 개인정보의 항목과 수집 방법</li>
            <li>14세 미만 아동의 개인정보 처리</li>
            <li>개인정보의 처리 및 보유 기간</li>
            <li>개인정보의 파기 절차 및 방법</li>
            <li>개인정보의 제3자 제공</li>
            <li>추가적인 이용·제공의 판단 기준</li>
            <li>개인정보 처리업무의 위탁</li>
            <li>개인정보의 국외 이전</li>
            <li>개인정보의 안전성 확보 조치</li>
            <li>민감정보·가명정보의 처리</li>
            <li>자동 수집 장치의 설치·운영 및 거부</li>
            <li>정보주체와 법정대리인의 권리·의무 및 행사 방법</li>
            <li>자동화된 결정</li>
            <li>개인정보 보호책임자 및 고충 처리</li>
            <li>권익침해 구제 방법</li>
            <li>영상정보처리기기 운영</li>
            <li>개인정보 처리방침의 변경</li>
            </ol>
            </nav>

            <h2>1. 개인정보의 처리 목적</h2>
            <p>서비스는 다음 목적을 위해 개인정보를 처리합니다. 처리한 개인정보는 다음 목적 외의 용도로는 이용하지 않으며,
            이용 목적이 바뀌면 「개인정보 보호법」 제18조에 따라 별도의 동의를 받는 등 필요한 조치를 하겠습니다.</p>
            <ol>
            <li><strong>구독 신청 확인과 구독 관리:</strong> 신청한 이메일 주소가 본인의 것인지 확인하는 메일 발송, 구독 확정·해지 처리</li>
            <li><strong>알림 메일 발송:</strong> 구독한 지역에 새로 등록된 청년정책의 이름과 신청 링크를 담은 메일 발송</li>
            <li><strong>부정 이용 방지:</strong> 같은 주소·같은 접속 환경에서의 반복 신청을 막아 다른 사람에게 원치 않는 메일이 가지 않도록 하는 것</li>
            </ol>

            <h2>2. 처리하는 개인정보의 항목과 수집 방법</h2>
            <table>
            <tr><th>구분</th><td>항목</td></tr>
            <tr><th>필수(직접 입력)</th><td>이메일 주소, 관심 지역(시·군·구)</td></tr>
            <tr><th>서비스 이용 중 생성</th><td>구독 신청 일시, 구독 확정 일시, 확인 메일 발송 횟수와 마지막 발송 일시, 알림 메일 발송 기준 일시</td></tr>
            <tr><th>자동 생성(부정 이용 방지)</th><td>신청한 접속 IP 주소를 알아볼 수 없게 변환(해시)한 값. 원래 IP 주소는 저장하지 않습니다.</td></tr>
            </table>
            <p>개인정보는 정보주체가 지방어때 웹사이트의 구독 신청 화면에 직접 입력하는 방법으로 수집합니다.
            이름, 전화번호, 생년월일, 주소 등 그 밖의 개인정보는 요구하지 않습니다.</p>

            <h2>3. 14세 미만 아동의 개인정보 처리</h2>
            <p>서비스는 만 14세 미만 아동의 구독 신청을 받지 않으며, 구독 신청 화면에서 만 14세 이상임을 확인받습니다.
            만 14세 미만 아동의 개인정보가 수집된 사실을 알게 되면 해당 정보를 지체 없이 파기합니다.</p>

            <h2>4. 개인정보의 처리 및 보유 기간</h2>
            <table>
            <tr><th>확정 전 신청</th><td>확인 메일의 링크 유효 시간(24시간)이 지나도록 구독을 확정하지 않으면 지체 없이 삭제합니다.</td></tr>
            <tr><th>확정된 구독</th><td>정보주체가 수신 거부(구독 해지)할 때까지 보관하며, 해지하면 즉시 삭제합니다. 구독은 지역별로 해지할 수 있습니다.</td></tr>
            <tr><th>신청 IP 해시값</th><td>생성 후 24시간이 지나면 자동으로 삭제됩니다.</td></tr>
            </table>
            <p>다른 법령에 따라 보존해야 하는 개인정보는 없습니다.</p>

            <h2>5. 개인정보의 파기 절차 및 방법</h2>
            <ol>
            <li><strong>파기 절차:</strong> 보유 기간이 끝나거나 처리 목적이 달성되는 등 개인정보가 불필요하게 되면 지체 없이 파기합니다.
            확정 전 신청은 1시간마다 실행되는 정리 작업이 유효 시간이 지난 신청을 찾아 삭제하고, 수신 거부는 요청 즉시 처리합니다.</li>
            <li><strong>파기 방법:</strong> 개인정보는 전자적 파일 형태로만 보관하며, 데이터베이스에서 해당 기록을 삭제하는 방법으로 파기합니다.
            데이터베이스의 별도 백업 사본을 두지 않으므로 삭제한 개인정보는 복구되지 않습니다. 종이 문서로는 보관하지 않습니다.</li>
            </ol>

            <h2>6. 개인정보의 제3자 제공</h2>
            <p>서비스는 정보주체의 개인정보를 제3자에게 제공하지 않습니다. 다만 정보주체의 별도 동의가 있거나 법률에 특별한 규정이 있는 등
            「개인정보 보호법」 제17조 및 제18조에 해당하는 경우에는 예외로 합니다.</p>

            <h2>7. 추가적인 이용·제공의 판단 기준</h2>
            <p>서비스는 「개인정보 보호법」 제15조제3항 및 제17조제4항에 따라 정보주체의 동의 없이 당초 수집 목적과 합리적으로 관련된 범위에서
            개인정보를 추가로 이용하거나 제공하지 않습니다.</p>

            <h2>8. 개인정보 처리업무의 위탁</h2>
            <p>서비스는 원활한 서비스 제공을 위해 다음과 같이 개인정보 처리업무를 위탁합니다.</p>
            <table>
            <tr><th>수탁자</th><td>위탁 업무</td></tr>
            <tr><th>Brevo SAS</th><td>구독 확인 메일과 새 청년정책 알림 메일의 발송</td></tr>
            <tr><th>Vercel Inc.</th><td>지방어때 웹사이트 운영, 구독 신청 요청을 서비스 서버로 전달</td></tr>
            <tr><th>Oracle Corporation</th><td>서비스 서버와 데이터베이스가 운영되는 클라우드 인프라 제공(구독 정보 보관)</td></tr>
            </table>
            <p>위탁 업무의 내용이나 수탁자가 바뀌면 이 처리방침을 통해 지체 없이 알립니다.</p>

            <h2>9. 개인정보의 국외 이전</h2>
            <p>위 처리위탁·보관 과정에서 개인정보가 국외로 이전됩니다. 이 이전은 정보주체와의 서비스 이용 계약을 이행하기 위한 처리위탁·보관으로서,
            「개인정보 보호법」 제28조의8제1항제3호가목에 따라 같은 조 제2항의 사항을 아래와 같이 이 처리방침에 공개하고 진행합니다.</p>
            <p><strong>① 메일 발송</strong></p>
            <table>
            <tr><th>이전받는 자</th><td>Brevo SAS (17 rue Salneuve, 75017 Paris, France)</td></tr>
            <tr><th>이전받는 자의 연락처</th><td>개인정보 보호 책임자(DPO) <a href="mailto:dpo@brevo.com">dpo@brevo.com</a></td></tr>
            <tr><th>이전되는 국가</th><td>프랑스. Brevo SAS 는 자사 처리방침에서 개인정보가 미국·인도 등 유럽경제지역(EEA) 밖으로 이전될 수 있으며, 이 경우 적절한 보호 조치를 적용한다고 밝히고 있습니다.</td></tr>
            <tr><th>이전되는 항목</th><td>이메일 주소, 메일 내용(관심 지역명, 정책 이름과 신청 링크, 구독 확정·수신 거부 링크)</td></tr>
            <tr><th>이전 시기와 방법</th><td>확인 메일이나 알림 메일을 보낼 때마다 정보통신망을 통해 전송</td></tr>
            <tr><th>이전받는 자의 이용 목적</th><td>메일 발송 대행</td></tr>
            <tr><th>보유·이용 기간</th><td>메일 발송 처리에 필요한 기간. 이후 보관은 수탁자의 데이터 처리 계약과 보관 정책에 따릅니다.</td></tr>
            <tr><th>이전을 거부하는 방법과 효과</th><td>구독을 신청하지 않거나, 받은 메일의 수신 거부 링크로 구독을 해지하면 이후 이전되지 않습니다.
            메일 발송에 꼭 필요한 이전이므로, 거부하면 알림 구독을 이용할 수 없습니다.</td></tr>
            </table>
            <p><strong>② 웹사이트 운영과 요청 전달</strong></p>
            <table>
            <tr><th>이전받는 자</th><td>Vercel Inc.</td></tr>
            <tr><th>이전받는 자의 연락처</th><td><a href="mailto:privacy@vercel.com">privacy@vercel.com</a></td></tr>
            <tr><th>이전되는 국가</th><td>미국. 요청은 이용자와 가까운 Vercel 네트워크 거점을 거쳐 처리될 수 있습니다.</td></tr>
            <tr><th>이전되는 항목</th><td>구독 신청 화면에 입력한 이메일 주소와 관심 지역(서비스 서버로 전달하는 과정), 접속 IP 주소 등 접속 기록</td></tr>
            <tr><th>이전 시기와 방법</th><td>구독 신청 화면을 이용할 때마다 정보통신망을 통해 전송</td></tr>
            <tr><th>이전받는 자의 이용 목적</th><td>웹사이트 운영과 서비스 서버로의 요청 전달</td></tr>
            <tr><th>보유·이용 기간</th><td>요청 전달에 필요한 기간. 접속 기록의 보관은 수탁자의 데이터 처리 계약과 보관 정책에 따릅니다.</td></tr>
            <tr><th>이전을 거부하는 방법과 효과</th><td>구독을 신청하지 않으면 이메일 주소와 관심 지역은 이전되지 않습니다.
            구독 신청은 이 웹사이트를 통해서만 받으므로, 거부하면 알림 구독을 신청할 수 없습니다.</td></tr>
            </table>
            <p><strong>③ 서버·데이터베이스 운영(보관)</strong></p>
            <table>
            <tr><th>이전받는 자</th><td>Oracle Corporation (Oracle Cloud Infrastructure)</td></tr>
            <tr><th>이전받는 자의 연락처</th><td>개인정보 보호 책임자(Global Data Protection Officer) 문의 양식:
            <a href="https://www.oracle.com/legal/privacy/">www.oracle.com/legal/privacy</a></td></tr>
            <tr><th>이전되는 국가</th><td>일본(Oracle Cloud Infrastructure 도쿄 리전). 서비스 서버와 데이터베이스가 이곳에 있습니다.</td></tr>
            <tr><th>이전되는 항목</th><td>이 방침 2.에 적은 개인정보 전부(이메일 주소, 관심 지역, 구독 신청·확정 일시, 메일 발송 기록, 신청 IP 해시값)</td></tr>
            <tr><th>이전 시기와 방법</th><td>구독을 신청할 때 정보통신망을 통해 전송되어 저장되며, 보유 기간 동안 보관</td></tr>
            <tr><th>이전받는 자의 이용 목적</th><td>서비스 서버와 데이터베이스를 운영하기 위한 클라우드 인프라 제공</td></tr>
            <tr><th>보유·이용 기간</th><td>이 방침 4.의 보유 기간과 같습니다(구독 해지 시 즉시 삭제, 확정 전 신청과 신청 IP 해시값은 24시간 후 삭제).</td></tr>
            <tr><th>이전을 거부하는 방법과 효과</th><td>구독을 신청하지 않으면 이전되지 않습니다. 서비스 서버가 이 지역에 있으므로,
            거부하면 알림 구독을 신청할 수 없습니다.</td></tr>
            </table>

            <h2>10. 개인정보의 안전성 확보 조치</h2>
            <p>서비스는 「개인정보 보호법」 제29조에 따라 다음과 같은 조치를 하고 있습니다.</p>
            <ul>
            <li><strong>최소 수집:</strong> 알림에 꼭 필요한 이메일 주소와 관심 지역만 받으며, 회원가입·비밀번호를 요구하지 않습니다.</li>
            <li><strong>전송 구간 암호화:</strong> 구독 신청 화면에서 서비스 서버까지 개인정보가 오가는 구간은 HTTPS 로 암호화합니다.</li>
            <li><strong>인증 정보 보호:</strong> 구독 확인 링크에 쓰이는 토큰은 원문 대신 변환(해시)한 값만 저장하고, 24시간이 지나면 쓸 수 없습니다.</li>
            <li><strong>위조 방지:</strong> 수신 거부 링크는 서명으로 위조를 막습니다.</li>
            <li><strong>접속 기록 최소화:</strong> 신청한 IP 주소는 원래 값을 저장하지 않고 변환한 값만 24시간 보관하며, 서버 기록(로그)에는 이메일 주소를 일부 가린 형태로만 남깁니다.</li>
            <li><strong>남용 방지:</strong> 한 접속 환경의 신청 횟수와 같은 주소로 보내는 확인 메일 횟수를 제한합니다.</li>
            <li><strong>안전한 확정 절차:</strong> 메일 속 링크를 여는 것만으로는 구독이 확정되거나 해지되지 않고, 화면의 버튼을 눌러야 처리됩니다.</li>
            </ul>

            <h2>11. 민감정보·가명정보의 처리</h2>
            <p>서비스는 민감정보와 고유식별정보를 처리하지 않으며, 가명정보를 처리하지 않습니다.</p>

            <h2>12. 자동 수집 장치의 설치·운영 및 거부</h2>
            <p>알림 구독의 신청·확정·수신 거부 과정과 이 처리방침 화면은 쿠키(cookie) 등 이용자의 정보를 저장하고 수시로 불러오는
            자동 수집 장치를 사용하지 않으며, 맞춤형 광고를 위한 행태정보를 수집하지 않습니다.</p>

            <h2>13. 정보주체와 법정대리인의 권리·의무 및 행사 방법</h2>
            <ol>
            <li>정보주체는 서비스에 대해 언제든지 개인정보 열람, 정정·삭제, 처리정지, 동의 철회를 요구할 수 있습니다.</li>
            <li><strong>가장 빠른 방법:</strong> 받은 모든 메일에 들어 있는 수신 거부 링크를 열고 버튼을 누르면 그 지역 구독이 즉시 해지되고 개인정보가 삭제됩니다.</li>
            <li>그 밖의 요구는 아래 개인정보 보호책임자에게 이메일로 보내 주시면 됩니다. 본인 확인을 위해 요청은 구독한 이메일 주소로 보내 주셔야 하며,
            서비스는 요구를 받은 날부터 10일 이내에 조치하고 결과를 알려 드립니다.</li>
            <li>권리 행사는 정보주체의 법정대리인이나 위임을 받은 사람 등 대리인을 통해서도 할 수 있습니다.
            이 경우 위임장을 함께 제출해야 합니다.</li>
            <li>다른 법령에서 그 개인정보가 수집 대상으로 명시되어 있는 경우 등에는 삭제를 요구할 수 없으며,
            「개인정보 보호법」 제35조제4항, 제37조제2항 등에 따라 요구가 제한될 수 있습니다.</li>
            <li>정보주체는 자신의 개인정보를 정확하게 입력해야 하며, 다른 사람의 이메일 주소로 구독을 신청해서는 안 됩니다.</li>
            </ol>

            <h2>14. 자동화된 결정</h2>
            <p>서비스는 정보주체의 권리 또는 의무에 중대한 영향을 미치는 완전히 자동화된 시스템으로 결정을 내리지 않습니다.
            알림 메일은 구독한 지역에 새 정책이 등록되었는지만으로 발송됩니다.</p>

            <h2>15. 개인정보 보호책임자 및 고충 처리</h2>
            <p>서비스는 개인정보 처리에 관한 업무를 총괄해서 책임지고, 개인정보 처리와 관련한 정보주체의 불만 처리와 피해 구제를 위해
            아래와 같이 개인정보 보호책임자를 지정하고 있습니다. 개인정보 열람 청구 접수와 처리도 같은 곳에서 합니다.</p>
            <table>
            <tr><th>이름</th><td>%1$s</td></tr>
            <tr><th>연락처</th><td>%2$s</td></tr>
            </table>
            <p>서비스는 국내에서 운영자가 직접 운영하므로 「개인정보 보호법」 제31조의2에 따른 국내대리인을 지정하지 않습니다.</p>

            <h2>16. 권익침해 구제 방법</h2>
            <p>정보주체는 개인정보 침해로 인한 구제를 받기 위해 아래 기관에 분쟁 해결이나 상담 등을 신청할 수 있습니다.
            이 밖의 개인정보 침해 신고나 상담은 아래 기관에 문의하시기 바랍니다.</p>
            <ul>
            <li>개인정보분쟁조정위원회: (국번 없이) 1833-6972, www.kopico.go.kr</li>
            <li>개인정보침해신고센터: (국번 없이) 118, privacy.kisa.or.kr</li>
            <li>대검찰청: (국번 없이) 1301, www.spo.go.kr</li>
            <li>경찰청: (국번 없이) 182, ecrm.police.go.kr</li>
            </ul>

            <h2>17. 영상정보처리기기 운영</h2>
            <p>서비스는 고정형·이동형 영상정보처리기기를 운영하지 않습니다.</p>

            <h2>18. 개인정보 처리방침의 변경</h2>
            <p>이 개인정보 처리방침은 %3$s부터 적용됩니다. 내용을 추가·삭제·수정하는 경우 시행일 7일 전부터 이 페이지에 알리며,
            정보주체의 권리에 중요한 변경이 있는 경우에는 시행일 30일 전부터 알립니다.</p>
            <ul>
            <li>%3$s: 제정</li>
            </ul>
            </main>
            </body>
            </html>
            """;
}
