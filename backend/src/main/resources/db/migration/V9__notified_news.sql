-- 디스코드로 알린 소식 (예: 발푸르기스의 밤 회차). 같은 소식은 서버를 다시 켜도 두 번 알리지 않는다
create table notified_news (
    source varchar(40) not null,
    item_id varchar(40) not null,
    notified_at timestamp with time zone not null,
    primary key (source, item_id)
);
