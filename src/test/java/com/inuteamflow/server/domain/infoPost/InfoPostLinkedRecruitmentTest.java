package com.inuteamflow.server.domain.infoPost;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.inuteamflow.server.domain.infoPost.entity.InfoPost;
import com.inuteamflow.server.domain.infoPost.enums.InfoPostCategory;
import com.inuteamflow.server.domain.infoPost.repository.InfoPostRepository;
import com.inuteamflow.server.domain.recruitment.entity.Recruitment;
import com.inuteamflow.server.domain.recruitment.repository.RecruitmentRepository;
import com.inuteamflow.server.domain.team.entity.Team;
import com.inuteamflow.server.domain.team.repository.TeamRepository;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.entity.UserDetailsImpl;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.global.enums.Category;
import java.time.LocalDateTime;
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
 * 정보글에 연결된 모집글 목록 API를 검증한다.
 * - 로그인 필요(학교 인증은 불필요), 최신순 고정, 마감 모집글 포함, 페이징, 상세의 연결 개수와 일치 여부를 MockMvc로 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class InfoPostLinkedRecruitmentTest {

    private static final String LIST_URL = "/api/v1/info-posts/{infoPostId}/recruitments";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private InfoPostRepository infoPostRepository;

    @Autowired
    private RecruitmentRepository recruitmentRepository;

    private User writer;
    private InfoPost infoPost;

    @BeforeEach
    void setUp() {
        String id = UUID.randomUUID().toString().substring(0, 8);
        writer = userRepository.save(User.builder()
                .username("linked-" + id)
                .email(id + "@test.local")
                .password("password")
                .name("사용자" + id)
                .department(Department.MATHEMATICS)
                .isSchoolVerified(true)
                .role(Role.USER)
                .build());

        // 작성자 감사(auditing) 값을 채우기 위해 저장하는 동안만 인증 정보를 둔다.
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(new UserDetailsImpl(writer), ""));
        infoPost = infoPostRepository.save(InfoPost.create(InfoPostCategory.CONTEST, "공모전 안내", "내용"));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("마감 글을 포함해 최신순으로 9개씩 내려준다")
    void getsPagedRecruitmentsNewestFirst() throws Exception {
        Team team = saveTeam();
        Recruitment oldest = saveRecruitment(team, "모집 1");
        oldest.close();
        for (int i = 2; i <= 11; i++) {
            saveRecruitment(team, "모집 " + i);
        }
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId()).with(loginAs(writer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(9)))
                .andExpect(jsonPath("$.content[0].title").value("모집 11"))
                .andExpect(jsonPath("$.content[0]", aMapWithSize(6)))
                .andExpect(jsonPath("$.content[0].isOpened").value(true))
                .andExpect(jsonPath("$.content[0].category").value("CONTEST"))
                .andExpect(jsonPath("$.content[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$.content[0].endAt").isNotEmpty())
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.number").value(0))
                .andExpect(jsonPath("$.size").value(9));

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId())
                        .with(loginAs(writer))
                        .param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[1].title").value("모집 1"))
                .andExpect(jsonPath("$.content[1].isOpened").value(false));
    }

    @Test
    @DisplayName("정렬 파라미터를 보내도 최신순을 유지한다")
    void sortParameterIsIgnored() throws Exception {
        Team team = saveTeam();
        saveRecruitment(team, "가장 먼저");
        saveRecruitment(team, "나중");
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId())
                        .with(loginAs(writer))
                        .param("sort", "createdAt,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("나중"));
    }

    @Test
    @DisplayName("목록의 전체 개수는 정보글 상세의 연결된 모집글 수와 같다")
    void totalElementsMatchesDetailCount() throws Exception {
        Team team = saveTeam();
        saveRecruitment(team, "연결 1").close();
        saveRecruitment(team, "연결 2");
        InfoPost other = infoPostRepository.save(InfoPost.create(InfoPostCategory.CLUB, "다른 글", "내용"));
        recruitmentRepository.save(recruitment(team, other, "다른 글의 모집"));
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId()).with(loginAs(writer)))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/v1/info-posts/{infoPostId}", infoPost.getInfoPostId())
                        .with(loginAs(writer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recruitmentCount").value(2));
    }

    @Test
    @DisplayName("없는 정보글이면 404를 반환한다")
    void unknownInfoPostReturnsNotFound() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, 999_999L).with(loginAs(writer))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("정보글 상세 조회는 여전히 로그인이 필요하다")
    void detailStillRequiresLogin() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/v1/info-posts/{infoPostId}", infoPost.getInfoPostId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("학교 인증을 하지 않은 사용자도 조회할 수 있다")
    void unverifiedUserCanRead() throws Exception {
        saveRecruitment(saveTeam(), "모집");
        User unverified = userRepository.save(User.builder()
                .username("unverified")
                .email("unverified@test.local")
                .password("password")
                .name("미인증")
                .department(Department.MATHEMATICS)
                .isSchoolVerified(false)
                .role(Role.USER)
                .build());
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId()).with(loginAs(unverified)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/v1/info-posts/{infoPostId}", infoPost.getInfoPostId())
                        .with(loginAs(unverified)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("로그인하지 않으면 조회할 수 없다")
    void listRequiresLogin() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get(LIST_URL, infoPost.getInfoPostId())).andExpect(status().isUnauthorized());
    }

    private RequestPostProcessor loginAs(User user) {
        return authentication(new UsernamePasswordAuthenticationToken(new UserDetailsImpl(user), "", null));
    }

    private Team saveTeam() {
        return teamRepository.save(Team.builder()
                .name("테스트 팀")
                .description("테스트 팀 설명")
                .category(Category.PROJECT)
                .build());
    }

    private Recruitment saveRecruitment(Team team, String title) {
        return recruitmentRepository.saveAndFlush(recruitment(team, infoPost, title));
    }

    private Recruitment recruitment(Team team, InfoPost linked, String title) {
        return Recruitment.builder()
                .title(title)
                .description("설명")
                .category(Category.CONTEST)
                .targetMemberCount(3)
                .endAt(LocalDateTime.now().plusDays(7))
                .team(team)
                .recruiter(writer)
                .infoPost(linked)
                .build();
    }
}
