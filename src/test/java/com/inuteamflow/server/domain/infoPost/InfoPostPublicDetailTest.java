package com.inuteamflow.server.domain.infoPost;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.inuteamflow.server.domain.infoPost.entity.InfoPost;
import com.inuteamflow.server.domain.infoPost.entity.InfoPostScrap;
import com.inuteamflow.server.domain.infoPost.enums.InfoPostCategory;
import com.inuteamflow.server.domain.infoPost.repository.InfoPostRepository;
import com.inuteamflow.server.domain.infoPost.repository.InfoPostScrapRepository;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.entity.UserDetailsImpl;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * 정보글 상세의 비로그인 조회를 검증한다.
 * - 상세 조회만 열리고 /me, /scraps, 쓰기 요청은 계속 인증이 필요한지 MockMvc로 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class InfoPostPublicDetailTest {

    private static final String DETAIL_URL = "/api/v1/info-posts/{infoPostId}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private InfoPostRepository infoPostRepository;

    @Autowired
    private InfoPostScrapRepository infoPostScrapRepository;

    private User writer;
    private InfoPost infoPost;

    @BeforeEach
    void setUp() {
        String id = UUID.randomUUID().toString().substring(0, 8);
        writer = userRepository.save(User.builder()
                .username("public-" + id)
                .email(id + "@test.local")
                .password("password")
                .name("사용자" + id)
                .department(Department.MATHEMATICS)
                .isSchoolVerified(true)
                .role(Role.USER)
                .build());

        // 작성자 감사(auditing) 값을 채우기 위해 저장하는 동안만 인증 정보를 둔다.
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(new UserDetailsImpl(writer), "", null));
        infoPost = infoPostRepository.save(InfoPost.create(InfoPostCategory.CONTEST, "공모전 안내", "내용"));
        infoPostScrapRepository.save(InfoPostScrap.create(infoPost, writer));
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("로그인 없이 상세를 조회하면 작성자/스크랩 여부는 false다")
    void anonymousGetsDetail() throws Exception {
        mockMvc.perform(get(DETAIL_URL, infoPost.getInfoPostId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("공모전 안내"))
                .andExpect(jsonPath("$.author.name").value(writer.getName()))
                .andExpect(jsonPath("$.isAuthor").value(false))
                .andExpect(jsonPath("$.isScrap").value(false))
                .andExpect(jsonPath("$.recruitmentCount").value(0));
    }

    @Test
    @DisplayName("로그인한 작성자에게는 작성자/스크랩 여부가 그대로 내려간다")
    void loggedInAuthorKeepsFlags() throws Exception {
        mockMvc.perform(get(DETAIL_URL, infoPost.getInfoPostId()).with(loginAs(writer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isAuthor").value(true))
                .andExpect(jsonPath("$.isScrap").value(true));
    }

    @Test
    @DisplayName("없는 정보글은 비로그인이어도 404다")
    void unknownInfoPostReturnsNotFound() throws Exception {
        mockMvc.perform(get(DETAIL_URL, 999_999L)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("내 글, 내 스크랩, 쓰기 요청은 계속 로그인이 필요하다")
    void otherRequestsStillRequireLogin() throws Exception {
        mockMvc.perform(get("/api/v1/info-posts/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/info-posts/scraps")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete(DETAIL_URL, infoPost.getInfoPostId())).andExpect(status().isUnauthorized());
        mockMvc.perform(post(DETAIL_URL + "/scraps", infoPost.getInfoPostId())).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("잘못된 토큰을 보내면 401이다")
    void invalidTokenIsRejected() throws Exception {
        mockMvc.perform(get(DETAIL_URL, infoPost.getInfoPostId()).header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
    }

    private RequestPostProcessor loginAs(User user) {
        return authentication(new UsernamePasswordAuthenticationToken(new UserDetailsImpl(user), "", null));
    }
}
