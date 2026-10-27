-- 만료 하루 전 알림을 보낸 시각 (보내지 않았으면 null). 같은 코드에 마감 알림을 두 번 보내지 않게 한다
alter table notified_code add column reminded_at timestamp with time zone;
