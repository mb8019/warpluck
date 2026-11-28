-- 운 비교 목록: 저장한 UID를 목록에 올렸는지, 목록에서 UID 아래에 보여 줄 메모, 목록에서 그 계정을 가리키는 무작위 이름.
-- 목록에는 UID 전체를 내보내지 않고 가린 UID와 이 이름만 내보낸다 (이름으로는 UID를 알 수 없다).
-- 저장한 계정은 모두 목록에 올린다: 이 변경 전에 저장한 계정도 바로 나오고, 주인이 저장 칸에서 내릴 수 있다.
-- 무작위 이름은 DB마다 만드는 법이 달라서 여기서 채우지 않고, 서버가 목록을 낼 때 없는 계정에 붙인다
alter table player add column listed boolean not null default true;
alter table player add column memo varchar(64);
alter table player add column list_key varchar(32);
create unique index player_list_key on player (list_key);
