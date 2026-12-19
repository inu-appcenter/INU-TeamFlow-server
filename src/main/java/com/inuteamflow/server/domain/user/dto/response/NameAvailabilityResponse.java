package com.inuteamflow.server.domain.user.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Schema(description = "닉네임 사용 가능 여부 응답 DTO")
public class NameAvailabilityResponse {

    @Schema(description = "사용 가능 여부 (true면 사용 가능, false면 이미 사용 중)", example = "true")
    private boolean available;

    public static NameAvailabilityResponse of(boolean available) {
        return new NameAvailabilityResponse(available);
    }
}
