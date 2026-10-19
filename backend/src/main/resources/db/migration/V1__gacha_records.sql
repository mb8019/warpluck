-- UID로 다시 볼 수 있게 저장한 계정. 워프 기록 URL(authkey)로 서버가 직접 받아온 기록만 저장한다.
create table player (
    game         varchar(16) not null,
    uid          varchar(20) not null,
    full_history boolean     not null,
    updated_at   timestamp   not null,
    primary key (game, uid)
);

-- 게임 서버는 최근 6개월치만 주므로, 불러올 때마다 새 기록만 추가해서 6개월보다 긴 기록을 쌓는다
create table gacha_record (
    game       varchar(16)  not null,
    uid        varchar(20)  not null,
    id         varchar(32)  not null,
    gacha_type varchar(8)   not null,
    gacha_id   varchar(32),
    item_id    varchar(32),
    name       varchar(128),
    item_type  varchar(64),
    rank_type  smallint     not null,
    pulled_at  varchar(32),
    primary key (game, uid, id),
    foreign key (game, uid) references player (game, uid) on delete cascade
);
