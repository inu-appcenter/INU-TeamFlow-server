package com.inuteamflow.server.domain.verification.entity;

import com.inuteamflow.server.domain.verification.enums.VerificationPurpose;
import com.inuteamflow.server.global.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Entity
@Table(name = "verification_token")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VerificationToken extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "verification_token_id")
    private Long verificationTokenId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "purpose", nullable = false, length = 20)
    private VerificationPurpose purpose;

    // SIGNUP 토큰에만 있는 값 (인증한 이메일)
    @Column(name = "email")
    private String email;

    // RESET_PASSWORD 토큰에만 있는 값 (비밀번호를 재설정할 계정)
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Builder(access = AccessLevel.PRIVATE)
    private VerificationToken(
            String tokenHash, VerificationPurpose purpose, String email, Long userId, LocalDateTime expiresAt) {
        this.tokenHash = tokenHash;
        this.purpose = purpose;
        this.email = email;
        this.userId = userId;
        this.expiresAt = expiresAt;
    }

    public static VerificationToken createForSignup(String tokenHash, String email, LocalDateTime expiresAt) {
        return VerificationToken.builder()
                .tokenHash(tokenHash)
                .purpose(VerificationPurpose.SIGNUP)
                .email(email)
                .expiresAt(expiresAt)
                .build();
    }

    public static VerificationToken createForPasswordReset(String tokenHash, Long userId, LocalDateTime expiresAt) {
        return VerificationToken.builder()
                .tokenHash(tokenHash)
                .purpose(VerificationPurpose.RESET_PASSWORD)
                .userId(userId)
                .expiresAt(expiresAt)
                .build();
    }

    public boolean isUsableFor(VerificationPurpose purpose, LocalDateTime now) {
        return this.purpose == purpose && now.isBefore(expiresAt);
    }
}
