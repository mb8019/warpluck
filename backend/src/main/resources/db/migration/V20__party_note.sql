-- 종합게임 파티(game = 'etc')에 적는 시간과 메모. 이 파티의 name은 파티 이름이 아니라 하려는 게임의 이름이다
alter table party add column play_time varchar(60);
alter table party add column memo varchar(200);
