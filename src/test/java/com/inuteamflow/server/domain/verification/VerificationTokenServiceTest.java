package com.inuteamflow.server.domain.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.domain.verification.dto.response.VerificationTokenResponse;
import com.inuteamflow.server.domain.verification.entity.VerificationToken;
import com.inuteamflow.server.domain.verification.repository.VerificationTokenRepository;
import com.inuteamflow.server.domain.verification.service.VerificationTokenService;
import com.inuteamflow.server.global.exception.error.CustomErrorCode;
import com.inuteamflow.server.global.exception.error.RestApiException;
import com.inuteamflow.server.global.s3.S3Service;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 인증 토큰의 발급, 검증, 폐기를 검증한다.
 * - 폐기와 롤백을 실제 커밋 기준으로 확인하기 위해 테스트 트랜잭션을 사용하지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
class VerificationTokenServiceTest {

    private static final String EMAIL = "verification@inu.ac.kr";

    @Autowired
    private VerificationTokenService verificationTokenService;

    @Autowired
    private VerificationTokenRepository verificationTokenRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private S3Service s3Service;

    private User user;

    @BeforeEach
    void setUp() {
        user = userRepository.save(User.builder()
                .username("verification-user")
                .email(EMAIL)
                .password("encoded")
                .name("verification-user")
                .department(Department.COMPUTER_SCIENCE)
                .isSchoolVerified(false)
                .role(Role.USER)
                .build());
    }

    @AfterEach
    void tearDown() {
        verificationTokenRepository.deleteAll();
        userRepository.delete(user);
    }

    @Test
    @DisplayName("회원가입 토큰은 30분 동안 유효하고, 사용하면 인증한 이메일을 반환한다")
    void signupToken_returnsVerifiedEmail() {
        // when
        LocalDateTime before = LocalDateTime.now();
        VerificationTokenResponse response = verificationTokenService.issueForSignup(EMAIL);

        // then
        assertThat(response.getExpiresInSeconds()).isEqualTo(1800);
        assertThat(response.getUsername()).isNull();
        assertThat(savedToken().getExpiresAt())
                .isBetween(
                        before.plusMinutes(30).minusSeconds(1),
                        LocalDateTime.now().plusMinutes(30).plusSeconds(1));
        assertThat(verificationTokenService.consumeForSignup(response.getVerificationToken()))
                .isEqualTo(EMAIL);
    }

    @Test
    @DisplayName("비밀번호 재설정 토큰은 아이디와 함께 발급되고, 사용하면 대상 계정을 반환한다")
    void passwordResetToken_returnsUserId() {
        // when
        VerificationTokenResponse response = verificationTokenService.issueForPasswordReset(user);

        // then
        assertThat(response.getUsername()).isEqualTo("verification-user");
        assertThat(verificationTokenService.consumeForPasswordReset(response.getVerificationToken()))
                .isEqualTo(user.getUserId());
    }

    @Test
    @DisplayName("DB에는 토큰 원문이 아닌 해시를 저장한다")
    void issue_storesHashOnly() {
        // when
        String token = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();

        // then
        assertThat(savedToken().getTokenHash()).hasSize(64).isNotEqualTo(token);
    }

    @Test
    @DisplayName("한 번 사용한 토큰은 다시 쓸 수 없다")
    void consume_usedToken_isGone() {
        // given
        String token = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();
        verificationTokenService.consumeForSignup(token);

        // when & then
        assertSignupTokenInvalid(() -> verificationTokenService.consumeForSignup(token));
    }

    @Test
    @DisplayName("토큰이 없거나 발급한 적 없는 값이면 사용할 수 없다")
    void consume_missingOrUnknownToken_isGone() {
        assertSignupTokenInvalid(() -> verificationTokenService.consumeForSignup(null));
        assertSignupTokenInvalid(() -> verificationTokenService.consumeForSignup("unknown"));
        assertPasswordResetTokenInvalid(() -> verificationTokenService.consumeForPasswordReset(null));
    }

    @Test
    @DisplayName("만료된 토큰은 사용할 수 없다")
    void consume_expiredToken_isGone() {
        // given
        String token = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();
        jdbcTemplate.update(
                "UPDATE verification_token SET expires_at = ?",
                LocalDateTime.now().minus(Duration.ofSeconds(1)));

        // when & then
        assertSignupTokenInvalid(() -> verificationTokenService.consumeForSignup(token));
    }

    @Test
    @DisplayName("새 토큰을 발급하면 만료된 토큰만 삭제한다")
    void issue_deletesExpiredTokensOnly() {
        // given
        verificationTokenService.issueForSignup("expired@inu.ac.kr");
        jdbcTemplate.update(
                "UPDATE verification_token SET expires_at = ?",
                LocalDateTime.now().minus(Duration.ofSeconds(1)));
        String validToken = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();

        // when
        verificationTokenService.issueForPasswordReset(user);

        // then
        assertThat(verificationTokenRepository.findAll())
                .extracting(VerificationToken::getEmail)
                .containsExactlyInAnyOrder(EMAIL, null);
        assertThat(verificationTokenService.consumeForSignup(validToken)).isEqualTo(EMAIL);
    }

    @Test
    @DisplayName("용도가 다르면 사용할 수 없고, 원래 용도로는 계속 쓸 수 있다")
    void consume_differentPurpose_isGoneAndKeepsToken() {
        // given
        String signupToken = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();
        String resetToken = verificationTokenService.issueForPasswordReset(user).getVerificationToken();

        // when & then
        assertPasswordResetTokenInvalid(() -> verificationTokenService.consumeForPasswordReset(signupToken));
        assertSignupTokenInvalid(() -> verificationTokenService.consumeForSignup(resetToken));
        assertThat(verificationTokenService.consumeForSignup(signupToken)).isEqualTo(EMAIL);
        assertThat(verificationTokenService.consumeForPasswordReset(resetToken)).isEqualTo(user.getUserId());
    }

    @Test
    @DisplayName("토큰을 사용한 트랜잭션이 롤백되면 토큰을 다시 쓸 수 있다")
    void consume_rolledBack_keepsToken() {
        // given
        String token = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();

        // when
        transactionTemplate.executeWithoutResult(status -> {
            verificationTokenService.consumeForSignup(token);
            status.setRollbackOnly();
        });

        // then
        assertThat(verificationTokenService.consumeForSignup(token)).isEqualTo(EMAIL);
    }

    @Test
    @DisplayName("같은 토큰으로 동시에 요청하면 한 요청만 성공한다")
    void consume_concurrently_succeedsOnce() throws Exception {
        // given
        String token = verificationTokenService.issueForSignup(EMAIL).getVerificationToken();
        int requests = 8;
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);

        // when
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    try {
                        verificationTokenService.consumeForSignup(token);
                        return true;
                    } catch (RestApiException e) {
                        return false;
                    }
                }));
            }
            start.countDown();

            // then
            int succeeded = 0;
            for (Future<Boolean> result : results) {
                if (result.get(10, TimeUnit.SECONDS)) {
                    succeeded++;
                }
            }
            assertThat(succeeded).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    private VerificationToken savedToken() {
        return verificationTokenRepository.findAll().get(0);
    }

    private static void assertSignupTokenInvalid(ThrowingCallable callable) {
        assertErrorCode(callable, CustomErrorCode.VERIFICATION_SIGNUP_TOKEN_INVALID);
    }

    private static void assertPasswordResetTokenInvalid(ThrowingCallable callable) {
        assertErrorCode(callable, CustomErrorCode.VERIFICATION_RESET_PASSWORD_TOKEN_INVALID);
    }

    private static void assertErrorCode(ThrowingCallable callable, CustomErrorCode errorCode) {
        assertThatThrownBy(callable)
                .isInstanceOf(RestApiException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }
}
