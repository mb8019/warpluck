-- 디스코드로 알린 리딤코드·쿠폰. 같은 코드는 서버를 다시 켜도 두 번 알리지 않는다
create table notified_code (
    game varchar(20) not null,
    code varchar(40) not null,
    notified_at timestamp with time zone not null,
    primary key (game, code)
);
