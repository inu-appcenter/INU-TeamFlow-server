package com.inuteamflow.server.global.exception.error;

import lombok.Getter;

@Getter
public class RestApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final String customMessage;
    private final Long retryAfterSeconds;

    public RestApiException(ErrorCode errorCode) {
        this.errorCode = errorCode;
        this.customMessage = null;
        this.retryAfterSeconds = null;
    }

    public RestApiException(ErrorCode errorCode, String customMessage) {
        this.errorCode = errorCode;
        this.customMessage = customMessage;
        this.retryAfterSeconds = null;
    }

    /**
     * 횟수 제한처럼 일정 시간이 지나야 다시 요청할 수 있는 예외를 만든다.
     *
     * @param retryAfterSeconds 다시 요청할 수 있을 때까지 남은 시간(초). 응답의 {@code Retry-After} 헤더로 내려간다.
     */
    public RestApiException(ErrorCode errorCode, String customMessage, long retryAfterSeconds) {
        this.errorCode = errorCode;
        this.customMessage = customMessage;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public String getMessage() {
        return customMessage != null ? customMessage : errorCode.getMessage();
    }
}
