package com.inuteamflow.server.domain.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Schema(description = "사용 가능 여부 응답 DTO (닉네임·아이디 중복 확인 공용)")
public class AvailabilityResponse {

    @Schema(description = "사용 가능 여부 (true면 사용 가능, false면 이미 사용 중)", example = "true")
    private boolean available;

    public static AvailabilityResponse of(boolean available) {
        return new AvailabilityResponse(available);
    }
}
