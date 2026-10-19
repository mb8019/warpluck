-- 저장해 둔 기록과 새로 불러온 기록이 겹치지 않으면, 그 사이 기록은 게임 서버 보관 기간이 지나 사라졌을 수 있다.
-- 그 경계 다음 첫 기록에 표시해 두고, 분석할 때 그 구간의 천장 횟수와 픽업 확정 여부를 모른다고 본다.
alter table gacha_record add column gap_before boolean default false not null;
