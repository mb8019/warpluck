-- 트릭컬 리바이브 공식 유튜브 게시물에서 읽은 쿠폰. 유튜브 페이지에는 최근 글 열 개쯤만 있어서,
-- 글이 페이지에서 밀려난 뒤 서버를 다시 켜도 기한까지 보여 주려고 둔다. 기한이 지나면 지운다
create table trickcal_coupon (
    code    varchar(40) not null primary key,
    body    varchar(8000) not null,
    ends_at timestamp with time zone not null,
    -- 마지막으로 확인한 때 (서버를 켠 뒤 유튜브를 못 받는 동안 "예전에 받아 둔 목록"으로 보여 준다)
    checked_at timestamp with time zone not null
);
