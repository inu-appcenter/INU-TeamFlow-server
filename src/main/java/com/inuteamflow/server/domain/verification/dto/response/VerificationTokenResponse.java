package com.inuteamflow.server.domain.verification.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "인증 토큰 발급 응답 DTO")
public class VerificationTokenResponse {

    @Schema(description = "인증 토큰 (한 번만 사용 가능)", example = "q3Jx0mZ1...")
    private String verificationToken;

    @Schema(description = "인증 토큰 유효 시간(초)", example = "1800")
    private long expiresInSeconds;

    @Schema(description = "로그인 아이디 (RESET_PASSWORD일 때만 포함)", example = "appcenter123")
    private String username;

    public static VerificationTokenResponse of(String verificationToken, long expiresInSeconds, String username) {
        return new VerificationTokenResponse(verificationToken, expiresInSeconds, username);
    }
}
