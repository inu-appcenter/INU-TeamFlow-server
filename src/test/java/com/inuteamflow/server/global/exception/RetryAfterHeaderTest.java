package com.inuteamflow.server.global.exception;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.inuteamflow.server.global.exception.error.CustomErrorCode;
import com.inuteamflow.server.global.exception.error.RestApiException;
import com.inuteamflow.server.global.exception.handler.GlobalExceptionHandler;
import com.inuteamflow.server.global.s3.S3Service;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 재시도 대기 시간이 있는 예외의 {@code Retry-After} 헤더와 CORS 노출 설정을 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RetryAfterHeaderTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private S3Service s3Service;

    private final MockMvc throwingMockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    @DisplayName("재시도 대기 시간을 넣은 예외는 Retry-After 헤더로 응답한다")
    void exceptionWithRetryAfter_addsHeader() throws Exception {
        throwingMockMvc
                .perform(get("/with-retry-after").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "42"))
                .andExpect(jsonPath("$.message").value("42초 뒤에 다시 시도해 주세요"));
    }

    @Test
    @DisplayName("재시도 대기 시간이 없는 예외에는 Retry-After 헤더가 없다")
    void exceptionWithoutRetryAfter_hasNoHeader() throws Exception {
        throwingMockMvc
                .perform(get("/without-retry-after"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("다른 도메인의 웹 프론트가 Retry-After 헤더를 읽을 수 있도록 노출한다")
    void cors_exposesRetryAfter() throws Exception {
        mockMvc.perform(get("/api/v1/auth/check-name")
                        .param("name", "닉네임")
                        .header(HttpHeaders.ORIGIN, "https://front.example.com"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                                HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString(HttpHeaders.RETRY_AFTER)));
    }

    @RestController
    static class ThrowingController {

        @GetMapping("/with-retry-after")
        void withRetryAfter() {
            throw new RestApiException(CustomErrorCode.COMMON_INVALID_REQUEST, "42초 뒤에 다시 시도해 주세요", 42);
        }

        @GetMapping("/without-retry-after")
        void withoutRetryAfter() {
            throw new RestApiException(CustomErrorCode.COMMON_INVALID_REQUEST);
        }
    }
}
