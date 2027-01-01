-- 실버 팰리스 공식 유튜브 게시물의 보상 가운데 기한이 적힌 것. 유튜브 페이지에는 최근 글 열 개쯤만 있어서,
-- 글이 페이지에서 밀려난 뒤 서버를 다시 켜도 기한까지 보여 주고 마감 전에 알리려고 둔다. 기한이 지나면 지운다
create table silverpalace_reward (
    post_id varchar(40) not null primary key,
    body    varchar(8000) not null,
    ends_at timestamp with time zone not null
);
