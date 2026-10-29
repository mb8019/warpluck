-- 디스코드로 알린 유튜브 영상과, 알림을 처음 켤 때 이미 올라와 있던 영상. 같은 영상은 서버를 다시 켜도 두 번 알리지 않는다
create table notified_video (
    channel varchar(40) not null,
    video_id varchar(20) not null,
    notified_at timestamp with time zone not null,
    primary key (channel, video_id)
);
