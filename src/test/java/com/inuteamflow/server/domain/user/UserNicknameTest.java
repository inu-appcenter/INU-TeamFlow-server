package com.inuteamflow.server.domain.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inuteamflow.server.domain.user.dto.request.SignupRequest;
import com.inuteamflow.server.domain.user.dto.request.UserUpdateRequest;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.domain.user.service.AuthService;
import com.inuteamflow.server.domain.user.service.UserService;
import com.inuteamflow.server.global.exception.error.CustomErrorCode;
import com.inuteamflow.server.global.exception.error.RestApiException;
import com.inuteamflow.server.global.s3.S3Service;
import jakarta.validation.Validator;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * 닉네임(name)의 중복 방지, 앞뒤 공백 제거, 길이 제한과 중복 확인 API를 검증한다.
 * - 중복 확인 API는 로그인 없이 호출하므로 MockMvc로 인증 정보 없이 요청한다.
 * - 각 테스트는 테스트 트랜잭션 안에서 실행되며 종료 후 롤백된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UserNicknameTest {

    private static final String CHECK_NAME_URL = "/api/v1/auth/check-name";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserService userService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private Validator validator;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private S3Service s3Service; // 실제 AWS 호출 방지

    @Test
    @DisplayName("이미 사용 중인 닉네임으로 가입하면 USER_NAME_CONFLICT가 발생한다")
    void signUp_throwsWhenNameExists() {
        // given
        createUser("existing", "닉네임");

        // when
        RestApiException exception =
                assertThrows(RestApiException.class, () -> authService.signUp(signupRequest("newcomer", "닉네임")));

        // then
        assertThat(exception.getErrorCode()).isEqualTo(CustomErrorCode.USER_NAME_CONFLICT);
    }

    @Test
    @DisplayName("가입 시 닉네임의 앞뒤 공백을 제거해 저장한다")
    void signUp_stripsName() {
        // when
        authService.signUp(signupRequest("newcomer", "  닉네임  "));

        // then
        assertThat(userRepository.findByUsername("newcomer").orElseThrow().getName())
                .isEqualTo("닉네임");
    }

    @Test
    @DisplayName("다른 사용자가 쓰는 닉네임으로 수정하면 USER_NAME_CONFLICT가 발생한다")
    void updateMyInfo_throwsWhenNameUsedByOther() {
        // given
        createUser("other", "남의닉네임");
        User me = createUser("me", "내닉네임");

        // when
        RestApiException exception =
                assertThrows(RestApiException.class, () -> userService.updateMyInfo(me, updateRequest(me, "남의닉네임")));

        // then
        assertThat(exception.getErrorCode()).isEqualTo(CustomErrorCode.USER_NAME_CONFLICT);
    }

    @Test
    @DisplayName("내 닉네임을 그대로 두고 수정하면 중복으로 보지 않는다")
    void updateMyInfo_allowsOwnName() {
        // given
        User me = createUser("me", "내닉네임");

        // when
        userService.updateMyInfo(me, updateRequest(me, "내닉네임"));

        // then
        assertThat(userRepository.findById(me.getUserId()).orElseThrow().getName())
                .isEqualTo("내닉네임");
    }

    @Test
    @DisplayName("닉네임이 20자를 넘으면 요청 검증에 실패한다")
    void signupRequest_rejectsTooLongName() {
        assertThat(validator.validate(signupRequest("user", "가".repeat(20)))).isEmpty();
        assertThat(validator.validate(signupRequest("user", "가".repeat(21))))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("name");
    }

    @Test
    @DisplayName("아무도 쓰지 않는 닉네임이면 로그인 없이 available=true를 반환한다")
    void checkName_returnsTrueWhenUnused() throws Exception {
        mockMvc.perform(get(CHECK_NAME_URL).param("name", "새닉네임"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    @DisplayName("이미 사용 중인 닉네임이면 available=false를 반환한다")
    void checkName_returnsFalseWhenUsed() throws Exception {
        // given
        createUser("existing", "사용중닉네임");

        // when & then
        mockMvc.perform(get(CHECK_NAME_URL).param("name", "사용중닉네임"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    @DisplayName("중복 확인 시 앞뒤 공백을 제거한 뒤 확인한다")
    void checkName_stripsName() throws Exception {
        // given
        createUser("existing", "사용중닉네임");

        // when & then
        mockMvc.perform(get(CHECK_NAME_URL).param("name", "  사용중닉네임  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    @DisplayName("중복 확인할 닉네임이 없거나 비어 있거나 20자를 넘으면 400을 반환한다")
    void checkName_returnsBadRequestWhenInvalid() throws Exception {
        mockMvc.perform(get(CHECK_NAME_URL).param("name", "   ")).andExpect(status().isBadRequest());
        mockMvc.perform(get(CHECK_NAME_URL).param("name", "가".repeat(21))).andExpect(status().isBadRequest());
        mockMvc.perform(get(CHECK_NAME_URL)).andExpect(status().isBadRequest());
    }

    private User createUser(String username, String name) {
        return userRepository.saveAndFlush(User.builder()
                .username(username)
                .email(username + "@inu.ac.kr")
                .password("encoded-password")
                .name(name)
                .department(Department.COMPUTER_SCIENCE)
                .studentNumber(null)
                .isSchoolVerified(false)
                .role(Role.USER)
                .imageKey(null)
                .build());
    }

    private SignupRequest signupRequest(String username, String name) {
        return objectMapper.convertValue(
                Map.of(
                        "username",
                        username,
                        "password",
                        "password123!",
                        "email",
                        username + "@inu.ac.kr",
                        "name",
                        name,
                        "department",
                        Department.COMPUTER_SCIENCE.name()),
                SignupRequest.class);
    }

    private UserUpdateRequest updateRequest(User user, String name) {
        return objectMapper.convertValue(
                Map.of(
                        "email", user.getEmail(),
                        "name", name,
                        "department", user.getDepartment().name()),
                UserUpdateRequest.class);
    }
}
