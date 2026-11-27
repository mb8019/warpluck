-- 특별방송으로 고른 공식 유튜브 영상 (출처별). 채널이 영상을 많이 올리면 방송 영상이 RSS(최근 15편)에서 밀려나는데,
-- 여기 적어 두어서 서버를 다시 켜도 지난 방송이 화면에 남는다. starts_at은 영상 페이지에서 읽은 방송 시작 시각
create table broadcast_video (
    source varchar(40) not null,
    video_id varchar(20) not null,
    title varchar(400) not null,
    published timestamp with time zone not null,
    starts_at timestamp with time zone,
    seen_at timestamp with time zone not null,
    primary key (source, video_id)
);
