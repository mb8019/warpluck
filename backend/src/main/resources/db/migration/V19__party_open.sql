-- 파티는 로그인한 사람 모두에게 보이고 누구나 참가한다 (초대 링크는 쓰지 않는다. party.invite 칸은 예전 서버로 되돌려도 돌게 남겨 둔다).
-- 파티장이 내보낸 사람: 그 파티가 보이지 않고 다시 참가할 수 없다.
-- 계정을 지웠다가 다시 로그인해도 알아보게, 계정이 아니라 디스코드 계정 번호의 SHA-256을 적는다 (파티가 없어지면 같이 지워진다)
create table party_ban (
    party_id varchar(36) not null references party (id) on delete cascade,
    person   varchar(64) not null,
    primary key (party_id, person)
);
