package SDD.smash.domain.recommendation.domain.port;

import SDD.smash.global.domain.model.SigunguCode;

/** 사용 행동의 실시간 카운터. 재시작하면 0 으로 돌아가는 관측용 값이다. */
public interface UsageCounter {

    void countDetailView(SigunguCode sigunguCode);

    void countRecommendRun();
}
