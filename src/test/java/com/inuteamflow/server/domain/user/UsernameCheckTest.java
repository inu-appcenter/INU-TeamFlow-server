package com.inuteamflow.server.domain.user;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.global.s3.S3Service;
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
 * 아이디(username) 중복 확인 API를 검증한다.
 * - 중복 확인 API는 로그인 없이 호출하므로 MockMvc로 인증 정보 없이 요청한다.
 * - 각 테스트는 테스트 트랜잭션 안에서 실행되며 종료 후 롤백된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class UsernameCheckTest {

    private static final String CHECK_USERNAME_URL = "/api/v1/auth/check-username";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private S3Service s3Service; // 실제 AWS 호출 방지

    @Test
    @DisplayName("아무도 쓰지 않는 아이디면 로그인 없이 available=true를 반환한다")
    void checkUsername_returnsTrueWhenUnused() throws Exception {
        mockMvc.perform(get(CHECK_USERNAME_URL).param("username", "newcomer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }

    @Test
    @DisplayName("이미 사용 중인 아이디면 available=false를 반환한다")
    void checkUsername_returnsFalseWhenUsed() throws Exception {
        // given
        createUser("existing");

        // when & then
        mockMvc.perform(get(CHECK_USERNAME_URL).param("username", "existing"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }

    @Test
    @DisplayName("중복 확인할 아이디가 없거나 비어 있으면 400을 반환한다")
    void checkUsername_returnsBadRequestWhenInvalid() throws Exception {
        mockMvc.perform(get(CHECK_USERNAME_URL).param("username", "   ")).andExpect(status().isBadRequest());
        mockMvc.perform(get(CHECK_USERNAME_URL)).andExpect(status().isBadRequest());
    }

    private User createUser(String username) {
        return userRepository.saveAndFlush(User.builder()
                .username(username)
                .email(username + "@inu.ac.kr")
                .password("encoded-password")
                .name(username + "닉네임")
                .department(Department.COMPUTER_SCIENCE)
                .studentNumber(null)
                .isSchoolVerified(false)
                .role(Role.USER)
                .imageKey(null)
                .build());
    }
}
