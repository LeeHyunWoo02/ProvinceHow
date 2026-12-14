package SDD.smash.domain.subscription.presentation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PrivacyPolicyPageTest {

    @Test
    @DisplayName("처리방침은 실제 동작과 맞는 항목·보유 기간·아동·쿠키 내용을 담는다")
    void describesCurrentBehavior() {
        String html = PrivacyPolicyPage.render("홍길동", "privacy@example.com");

        assertThat(html)
                .contains("개인정보 처리방침")
                .contains("시행일 " + PrivacyPolicyPage.EFFECTIVE_DATE)
                .contains("<tr><th>처리 항목</th><td>이메일 주소, 관심 지역(시·군·구)</td></tr>")
                .contains("확인 메일의 링크 유효 시간(24시간)이 지나도록 구독을 확정하지 않으면 지체 없이 삭제")
                .contains("수신 거부(구독 해지)할 때까지 보관하며, 해지하면 즉시 삭제")
                .contains("만 14세 미만 아동의 구독 신청을 받지 않으며")
                .contains("별도 백업 사본을 두지 않으므로 삭제한 개인정보는 복구되지 않습니다")
                .contains("개인정보를 제3자에게 제공하지 않습니다")
                .contains("자동 수집 장치를 사용하지 않으며")
                .contains("완전히 자동화된 시스템으로 결정을 내리지 않습니다");
    }

    @Test
    @DisplayName("국외 이전은 법이 정한 공개 항목(이전받는 자·연락처·국가·항목·시기와 방법·목적과 기간·거부 방법)을 모두 담는다")
    void disclosesOverseasTransferItems() {
        String html = PrivacyPolicyPage.render("홍길동", "privacy@example.com");

        assertThat(html)
                .contains("제28조의8제1항제3호가목")
                .contains("<tr><th>이전받는 자</th><td>Brevo SAS (17 rue Salneuve, 75017 Paris, France)</td></tr>")
                .contains("<a href=\"mailto:dpo@brevo.com\">dpo@brevo.com</a>")
                .contains("<tr><th>이전되는 국가</th><td>프랑스.")
                .contains("<tr><th>이전되는 항목</th>")
                .contains("<tr><th>이전 시기와 방법</th>")
                .contains("<tr><th>이전받는 자의 이용 목적</th>")
                .contains("<tr><th>보유·이용 기간</th>")
                .contains("<tr><th>이전을 거부하는 방법과 효과</th>")
                // 프론트 호스팅이 구독 신청 요청을 전달하므로 함께 공개한다
                .contains("<tr><th>이전받는 자</th><td>Vercel Inc.</td></tr>")
                .contains("<a href=\"mailto:privacy@vercel.com\">privacy@vercel.com</a>")
                .contains("<tr><th>Vercel Inc.</th><td>지방어때 웹사이트 운영, 구독 신청 요청을 서비스 서버로 전달</td></tr>")
                // 서버·DB 가 Oracle Cloud 도쿄 리전에 있으므로 보관도 국외 이전으로 공개한다
                .contains("<tr><th>이전받는 자</th><td>Oracle Corporation (Oracle Cloud Infrastructure)</td></tr>")
                .contains("<tr><th>이전되는 국가</th><td>일본(Oracle Cloud Infrastructure 도쿄 리전).")
                .contains("<a href=\"https://www.oracle.com/legal/privacy/\">www.oracle.com/legal/privacy</a>")
                .contains("서버·데이터베이스 운영: Oracle(일본)");
    }

    @Test
    @DisplayName("설정한 보호책임자 이름과 연락처를 보여 주고, 바깥 값은 이스케이프한다")
    void showsEscapedOfficerContact() {
        String html = PrivacyPolicyPage.render(" <b>홍길동</b> ", " privacy@example.com ");

        assertThat(html)
                .contains("<td>&lt;b&gt;홍길동&lt;/b&gt;</td>")
                .doesNotContain("<b>홍길동</b>")
                .contains("<a href=\"mailto:privacy@example.com\">privacy@example.com</a>");
    }

    @Test
    @DisplayName("보호책임자 설정이 비어 있으면 '(등록 예정)'으로 보여 준다")
    void marksMissingOfficerContact() {
        String html = PrivacyPolicyPage.render("", null);

        assertThat(html)
                .contains("<tr><th>이름</th><td>(등록 예정)</td></tr>")
                .contains("<tr><th>연락처</th><td>(등록 예정)</td></tr>")
                .contains("<tr><th>문의</th><td>개인정보 보호책임자 (등록 예정)</td></tr>")
                .doesNotContain("mailto:null")
                .doesNotContain("href=\"mailto:\"");
    }
}
