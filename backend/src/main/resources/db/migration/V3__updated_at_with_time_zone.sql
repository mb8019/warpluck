-- 시각을 시간대 없이 저장하면 서버(JVM) 시간대가 바뀔 때 마지막 업데이트 시각이 그만큼 어긋난다
alter table player alter column updated_at set data type timestamp with time zone;
