package com.inuteamflow.server.domain.verification.service;

import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.verification.dto.response.VerificationTokenResponse;
import com.inuteamflow.server.domain.verification.entity.VerificationToken;
import com.inuteamflow.server.domain.verification.enums.VerificationPurpose;
import com.inuteamflow.server.domain.verification.repository.VerificationTokenRepository;
import com.inuteamflow.server.global.exception.error.CustomErrorCode;
import com.inuteamflow.server.global.exception.error.RestApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HexFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본인 확인을 마친 사용자에게 주는 일회용 인증 토큰을 발급하고 사용 처리한다.
 *
 * <p>토큰 원문은 발급 응답으로만 내보내고 DB에는 해시만 저장한다.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class VerificationTokenService {

    private static final Duration VALID_TIME = Duration.ofMinutes(30);
    private static final int TOKEN_BYTES = 32;

    private final VerificationTokenRepository verificationTokenRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 회원가입에 쓸 인증 토큰을 발급한다.
     *
     * @param email 인증을 마친 이메일
     * @return 발급된 토큰 (아이디는 포함하지 않음)
     */
    public VerificationTokenResponse issueForSignup(String email) {
        String token = generateToken();
        save(VerificationToken.createForSignup(hash(token), email, expiresAt()));
        return VerificationTokenResponse.of(token, VALID_TIME.toSeconds(), null);
    }

    /**
     * 비밀번호 재설정에 쓸 인증 토큰을 발급한다.
     *
     * @param user 본인 확인을 마친 계정
     * @return 발급된 토큰과 계정의 아이디
     */
    public VerificationTokenResponse issueForPasswordReset(User user) {
        String token = generateToken();
        save(VerificationToken.createForPasswordReset(hash(token), user.getUserId(), expiresAt()));
        return VerificationTokenResponse.of(token, VALID_TIME.toSeconds(), user.getUsername());
    }

    /**
     * 회원가입용 토큰을 검증하고 폐기한다.
     *
     * <p>호출한 쪽의 트랜잭션에 참여하므로, 이후 가입에 실패해 롤백되면 토큰은 폐기되지 않고 다시 쓸 수 있다.</p>
     *
     * @param token 인증 토큰 원문
     * @return 토큰을 발급할 때 인증한 이메일
     * @throws RestApiException 토큰이 없거나 만료, 사용됨, 용도가 다른 경우
     */
    public String consumeForSignup(String token) {
        return consume(token, VerificationPurpose.SIGNUP, CustomErrorCode.VERIFICATION_SIGNUP_TOKEN_INVALID)
                .getEmail();
    }

    /**
     * 비밀번호 재설정용 토큰을 검증하고 폐기한다.
     *
     * <p>호출한 쪽의 트랜잭션에 참여하므로, 이후 재설정에 실패해 롤백되면 토큰은 폐기되지 않고 다시 쓸 수 있다.</p>
     *
     * @param token 인증 토큰 원문
     * @return 비밀번호를 재설정할 사용자 ID
     * @throws RestApiException 토큰이 없거나 만료, 사용됨, 용도가 다른 경우
     */
    public Long consumeForPasswordReset(String token) {
        return consume(
                        token,
                        VerificationPurpose.RESET_PASSWORD,
                        CustomErrorCode.VERIFICATION_RESET_PASSWORD_TOKEN_INVALID)
                .getUserId();
    }

    private void save(VerificationToken verificationToken) {
        // 사용하지 않고 만료된 토큰의 이메일이 계속 남지 않도록 발급할 때 함께 지운다.
        verificationTokenRepository.deleteExpired(LocalDateTime.now(ZoneId.systemDefault()));
        verificationTokenRepository.save(verificationToken);
    }

    private VerificationToken consume(String token, VerificationPurpose purpose, CustomErrorCode errorCode) {
        if (token == null) {
            throw new RestApiException(errorCode);
        }

        String tokenHash = hash(token);
        VerificationToken verificationToken = verificationTokenRepository
                .findByTokenHash(tokenHash)
                .filter(found -> found.isUsableFor(purpose, LocalDateTime.now(ZoneId.systemDefault())))
                .orElseThrow(() -> new RestApiException(errorCode));

        // 조회와 삭제 사이에 다른 요청이 먼저 사용한 경우
        if (verificationTokenRepository.deleteByTokenHash(tokenHash) == 0) {
            throw new RestApiException(errorCode);
        }
        return verificationToken;
    }

    private String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static LocalDateTime expiresAt() {
        return LocalDateTime.now(ZoneId.systemDefault()).plus(VALID_TIME);
    }

    private static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
