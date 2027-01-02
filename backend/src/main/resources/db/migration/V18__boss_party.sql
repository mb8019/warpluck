-- 같이 잡을 보스·레이드를 정하는 파티 (game: 화면이 쓰는 게임 이름). 디스코드로 로그인한 사람이 만들고, 초대 링크(invite)를 받은 사람이 들어온다.
-- 파티장은 따로 적지 않는다: 가장 먼저 들어온 사람이다 (나가거나 계정을 지우면 다음 사람이 된다)
create table party (
    id         varchar(36) not null primary key,
    game       varchar(20) not null,
    name       varchar(40) not null,
    invite     varchar(20) not null,
    created_at timestamp with time zone not null
);
create unique index party_invite on party (invite);

-- id는 이 파티 안에서만 쓰는 무작위 값이다
create table party_member (
    id         varchar(36) not null primary key,
    party_id   varchar(36) not null references party (id) on delete cascade,
    account_id varchar(36) not null references account (id) on delete cascade,
    joined_at  timestamp with time zone not null
);
create unique index party_member_once on party_member (party_id, account_id);
create index party_member_account on party_member (account_id);

-- cleared_on: 잡았다고 적은 주(또는 달)의 첫날. 지금 주의 첫날과 다르면 아직 안 잡은 것이다 (초기화 때 지울 것이 없다)
create table party_boss (
    id         varchar(36) not null primary key,
    party_id   varchar(36) not null references party (id) on delete cascade,
    name       varchar(60) not null,
    period     varchar(5) not null,
    cleared_on date,
    added_at   timestamp with time zone not null
);
create unique index party_boss_once on party_boss (party_id, name);

-- 갈게요 체크. cycle은 체크한 주(또는 달)의 첫날이고, 지금 주의 것만 본다
create table party_check (
    boss_id   varchar(36) not null references party_boss (id) on delete cascade,
    member_id varchar(36) not null references party_member (id) on delete cascade,
    cycle     date not null,
    primary key (boss_id, member_id)
);
create index party_check_member on party_check (member_id);

-- 파티원이 누구인지 알아볼 수 있게 보여 주는 디스코드 아이디와 프로필 사진의 이름 (로그인할 때마다 새로 적는다)
alter table account add column username varchar(64);
alter table account add column avatar varchar(40);
