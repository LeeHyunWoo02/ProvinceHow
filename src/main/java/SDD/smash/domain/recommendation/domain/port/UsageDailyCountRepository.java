package SDD.smash.domain.recommendation.domain.port;

import SDD.smash.global.domain.model.SigunguCode;

import java.time.LocalDate;

/** 사용 행동의 일별 누적 건수 저장소. 호출 1회가 해당 날짜의 건수를 1 올린다. */
public interface UsageDailyCountRepository {

    void incrementDetailView(LocalDate date, SigunguCode sigunguCode);

    void incrementRecommendRun(LocalDate date);
}
