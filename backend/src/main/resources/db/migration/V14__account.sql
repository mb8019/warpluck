-- 디스코드로 로그인한 계정. 디스코드에서 받는 것은 계정 번호와 보이는 이름뿐이다 (이메일은 청하지 않는다. 디스코드의 토큰도 남기지 않는다).
-- id는 이 사이트 안에서만 쓰는 무작위 값이다
create table account (
    id            varchar(36) not null primary key,
    discord_id    varchar(24) not null,
    name          varchar(64) not null,
    created_at    timestamp with time zone not null,
    last_login_at timestamp with time zone not null
);
create unique index account_discord_id on account (discord_id);

-- 로그인한 브라우저. 쿠키의 값 자체는 두지 않고 그 해시(SHA-256)만 둔다: DB를 본 사람이 로그인을 훔치지 못한다
create table account_session (
    token_hash varchar(64) not null primary key,
    account_id varchar(36) not null,
    created_at timestamp with time zone not null,
    expires_at timestamp with time zone not null,
    foreign key (account_id) references account (id) on delete cascade
);
create index account_session_account on account_session (account_id);

-- 계정마다의 리딤코드·쿠폰 "사용완료" 표시 (로그인하지 않으면 브라우저에만 둔다)
create table account_used_code (
    account_id varchar(36) not null,
    game       varchar(20) not null,
    code       varchar(60) not null,
    used_at    timestamp with time zone not null,
    primary key (account_id, game, code),
    foreign key (account_id) references account (id) on delete cascade
);

-- 계정에 넣어 둔 UID. 기록 URL로 불러와 저장한 사람만 넣을 수 있다 (그 작업 id가 있어야 한다).
-- 저장한 기록을 지우면 같이 빠진다
create table account_player (
    account_id varchar(36) not null,
    game       varchar(16) not null,
    uid        varchar(20) not null,
    added_at   timestamp with time zone not null,
    primary key (account_id, game, uid),
    foreign key (account_id) references account (id) on delete cascade,
    foreign key (game, uid) references player (game, uid) on delete cascade
);
create index account_player_player on account_player (game, uid);
