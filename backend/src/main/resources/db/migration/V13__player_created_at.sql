-- 계정을 처음 저장한(등록한) 때. 운 비교 목록에서 언제 등록한 계정인지 보여 준다.
-- 이 변경 전에 저장한 계정은 등록한 때를 적어 둔 적이 없어서 비워 둔다 (updated_at은 마지막으로 저장한 때라서 대신 쓸 수 없다)
alter table player add column created_at timestamp with time zone;
