-- 받아 오지 못하고 있는 목록 (리딤코드, 특별방송, 미래시 등). 언제부터 못 받았는지와 디스코드로 알린 때를 적어 둔다.
-- 서버를 다시 켜도(배포할 때마다 켜진다) 이어서 세고, 같은 장애를 두 번 알리지 않는다
create table feed_outage (
    feed_id varchar(40) primary key,
    since timestamp with time zone not null,
    alerted_at timestamp with time zone
);
