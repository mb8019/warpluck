-- 계정마다 이 브라우저 저 브라우저가 같이 보는 화면 자료 (일퀘 체크, 버전 재화에서 고른 것, 직접 적는 계획·기록).
-- 화면이 브라우저에 저장하는 값(JSON 글)을 이름마다 통째로 둔다. rev는 고칠 때마다 1씩 늘어서,
-- 다른 기기가 먼저 고친 것을 모르고 덮어쓰지 않게 한다 (화면이 알던 rev와 다르면 저장하지 않는다)
create table account_setting (
    account_id varchar(36) not null,
    name       varchar(40) not null,
    body       varchar(60000) not null,
    rev        bigint not null,
    updated_at timestamp with time zone not null,
    primary key (account_id, name),
    foreign key (account_id) references account (id) on delete cascade
);
