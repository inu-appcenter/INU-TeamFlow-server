-- 사용자 이름(name)을 닉네임으로 사용하므로 중복을 막는다.
-- 적용 전 중복 데이터가 있으면 실패하므로 먼저 확인할 것:
-- SELECT name, COUNT(*) FROM users GROUP BY name HAVING COUNT(*) > 1;
ALTER TABLE users ADD CONSTRAINT uk_users_name UNIQUE (name);
