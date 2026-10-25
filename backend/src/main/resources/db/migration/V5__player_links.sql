-- 세 게임을 한 번에 불러와 같이 저장한 계정들을 한 묶음으로 잇는다. 게임마다 UID가 달라서, 묶여 있으면
-- 한 게임 UID만 넣어도 같은 묶음의 다른 게임 결과를 같이 불러온다.
-- 묶기는 그 기록을 받아 온 작업 id(기록 URL로 계정 주인임을 확인한 사람만 안다)로만 할 수 있어서 남의 UID는 엮을 수 없다.
alter table player add column link_id varchar(36);
create index player_link_id on player (link_id);
