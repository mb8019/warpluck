-- 다시 불러올 때는 저장된 기록에 닿으면 그 배너를 더 받지 않는다 (그보다 오래된 기록은 이미 저장돼 있다고 본다).
-- 젠레스는 한동안 배너마다 첫 몇 개만 받고 멈췄는데, 그때 UID로 저장한 계정은 저장된 기록이 최신 몇 개뿐이라
-- 다시 불러와도 그 몇 개에 닿자마자 멈춰서 빈 곳이 채워지지 않았다.
-- 이 표시가 있는 계정은 다음에 불러올 때 한 번 처음부터 끝까지 받아 빈 곳을 채우고, 다 받으면 표시를 지운다.
-- 저장된 기록은 지우지 않는다 (게임 서버 보관 기간보다 오래된 기록이 들어 있을 수 있다).
alter table player add column refetch_full boolean default false not null;
update player set refetch_full = true where game = 'zzz';
