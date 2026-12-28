package com.inuteamflow.server.domain.recruitment.dto.response;

import com.inuteamflow.server.domain.recruitment.entity.Recruitment;
import com.inuteamflow.server.global.enums.Category;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class LinkedRecruitmentResponse {

    private Long recruitmentId;
    private String title;
    private Boolean isOpened;
    private Category category;
    private LocalDateTime createdAt;
    private LocalDateTime endAt;

    public static LinkedRecruitmentResponse from(Recruitment recruitment) {
        return new LinkedRecruitmentResponse(
                recruitment.getRecruitmentId(),
                recruitment.getTitle(),
                recruitment.getIsOpened(),
                recruitment.getCategory(),
                recruitment.getCreatedAt(),
                recruitment.getEndAt());
    }
}
