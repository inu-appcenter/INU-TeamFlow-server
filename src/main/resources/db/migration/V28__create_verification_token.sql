-- 본인 확인(이메일 코드, 포털 인증)을 마친 사용자에게 발급하는 일회용 토큰. 원문 대신 SHA-256 해시만 저장한다.
-- SIGNUP은 인증한 email을, RESET_PASSWORD는 대상 계정의 user_id를 가진다.
CREATE TABLE verification_token (
    verification_token_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    purpose VARCHAR(20) NOT NULL,
    email VARCHAR(255),
    user_id BIGINT REFERENCES users(user_id) ON DELETE CASCADE,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT verification_token_purpose_check CHECK (purpose IN ('SIGNUP', 'RESET_PASSWORD'))
);
