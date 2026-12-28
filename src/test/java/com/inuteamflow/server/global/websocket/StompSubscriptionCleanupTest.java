package com.inuteamflow.server.global.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import com.inuteamflow.server.domain.chat.dto.ChatRoomMemberRemovedEvent;
import com.inuteamflow.server.domain.chat.entity.ChatRoom;
import com.inuteamflow.server.domain.chat.entity.ChatRoomMember;
import com.inuteamflow.server.domain.chat.repository.ChatRoomMemberRepository;
import com.inuteamflow.server.domain.chat.repository.ChatRoomRepository;
import com.inuteamflow.server.domain.chat.service.ChatRoomService;
import com.inuteamflow.server.domain.team.entity.Team;
import com.inuteamflow.server.domain.team.entity.TeamMember;
import com.inuteamflow.server.domain.team.enums.TeamRole;
import com.inuteamflow.server.domain.team.repository.TeamMemberRepository;
import com.inuteamflow.server.domain.team.repository.TeamRepository;
import com.inuteamflow.server.domain.user.entity.User;
import com.inuteamflow.server.domain.user.entity.UserDetailsImpl;
import com.inuteamflow.server.domain.user.enums.Department;
import com.inuteamflow.server.domain.user.enums.Role;
import com.inuteamflow.server.domain.user.repository.UserRepository;
import com.inuteamflow.server.global.enums.Category;
import com.inuteamflow.server.global.enums.ClientType;
import com.inuteamflow.server.global.jwt.JwtTokenProvider;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 채팅방에서 빠진 사용자의 STOMP 구독 해제를 검증한다.
 * - 랜덤 포트로 서버를 띄우고 H2에 데이터를 넣은 뒤, 실제 WebSocket으로 STOMP 프레임을 주고받는다.
 * - 그룹 채팅방 탈퇴, 팀 탈퇴/방출(팀 채팅방과 그룹 채팅방), 팀 삭제 시 기존 구독이 끊겨 이후 메시지를 받지 않는지 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StompSubscriptionCleanupTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private TeamMemberRepository teamMemberRepository;

    @Autowired
    private ChatRoomRepository chatRoomRepository;

    @Autowired
    private ChatRoomMemberRepository chatRoomMemberRepository;

    @Autowired
    private ChatRoomService chatRoomService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private SimpUserRegistry simpUserRegistry;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private User leaver;
    private User stayer;
    private Team team;
    private ChatRoom teamRoom;
    private ChatRoom groupRoom;

    @BeforeEach
    void setUp() {
        leaver = saveUser();
        stayer = saveUser();

        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(new UserDetailsImpl(leaver), ""));
        team = teamRepository.save(Team.builder()
                .name("테스트 팀")
                .description("테스트 팀 설명")
                .category(Category.PROJECT)
                .build());
        teamMemberRepository.save(TeamMember.create(team, leaver, TeamRole.MEMBER));
        teamMemberRepository.save(TeamMember.create(team, stayer, TeamRole.MEMBER));

        teamRoom = chatRoomRepository.save(ChatRoom.createTeamRoom(team));
        groupRoom = chatRoomRepository.save(ChatRoom.createGroupRoom(team, "그룹방", null));
        for (ChatRoom room : List.of(teamRoom, groupRoom)) {
            chatRoomMemberRepository.save(ChatRoomMember.create(room, leaver));
            chatRoomMemberRepository.save(ChatRoomMember.create(room, stayer));
        }
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("그룹 채팅방을 탈퇴하면 구독이 해제되어 이후 메시지를 받지 않는다")
    void leavingGroupRoomUnsubscribes() throws Exception {
        String topic = topic(groupRoom);
        String readTopic = topic + "/read";
        try (Client leaverClient = connect(leaver);
                Client stayerClient = connect(stayer)) {
            subscribeAll(leaverClient, leaver, topic, readTopic);
            subscribeAll(stayerClient, stayer, topic, readTopic);

            chatRoomService.leaveGroupChatRoom(leaver, groupRoom.getChatRoomId());

            awaitUnsubscribed(leaver, topic, readTopic);
            leaverClient.drain(); // 탈퇴 시스템 메시지는 구독이 끊기기 전에 도착할 수 있다.
            stayerClient.drain();

            messagingTemplate.convertAndSend(topic, "after-leave");
            messagingTemplate.convertAndSend(readTopic, "after-leave-read");

            // 브로커는 서로 다른 메시지의 도착 순서를 보장하지 않으므로 순서와 무관하게 확인한다.
            assertThat(Arrays.asList(stayerClient.next(), stayerClient.next()))
                    .anySatisfy(frame -> assertThat(frame).contains("destination:" + topic + "\n"))
                    .anySatisfy(frame -> assertThat(frame).contains("destination:" + readTopic + "\n"));
            assertThat(leaverClient.next()).isNull();
        }
    }

    @Test
    @DisplayName("탈퇴한 채팅방의 구독만 해제하고 다른 채팅방 구독은 유지한다")
    void leavingOneRoomKeepsOtherSubscriptions() throws Exception {
        String leftTopic = topic(groupRoom);
        String keptTopic = topic(teamRoom);
        try (Client client = connect(leaver)) {
            subscribeAll(client, leaver, leftTopic, keptTopic);

            chatRoomService.leaveGroupChatRoom(leaver, groupRoom.getChatRoomId());

            awaitUnsubscribed(leaver, leftTopic);
            client.drain();

            messagingTemplate.convertAndSend(leftTopic, "left-room");
            messagingTemplate.convertAndSend(keptTopic, "kept-room");

            assertThat(client.next()).startsWith("MESSAGE").contains("kept-room");
            assertThat(client.next()).isNull();
        }
    }

    @Test
    @DisplayName("팀에서 탈퇴하거나 방출되면 팀 채팅방과 그룹 채팅방 구독이 모두 해제된다")
    void removedFromTeamUnsubscribesAllTeamRooms() throws Exception {
        String teamTopic = topic(teamRoom);
        String groupTopic = topic(groupRoom);
        try (Client client = connect(leaver)) {
            subscribeAll(client, leaver, teamTopic, groupTopic);

            chatRoomService.removeTeamChatRoomMember(team, leaver);

            awaitUnsubscribed(leaver, teamTopic, groupTopic);
            client.drain();

            messagingTemplate.convertAndSend(teamTopic, "after-removed");
            messagingTemplate.convertAndSend(groupTopic, "after-removed");

            assertThat(client.next()).isNull();
        }
    }

    @Test
    @DisplayName("팀이 삭제되면 팀의 모든 채팅방 구독이 해제된다")
    void deletingTeamUnsubscribesEveryone() throws Exception {
        String teamTopic = topic(teamRoom);
        try (Client leaverClient = connect(leaver);
                Client stayerClient = connect(stayer)) {
            subscribeAll(leaverClient, leaver, teamTopic);
            subscribeAll(stayerClient, stayer, teamTopic);

            chatRoomService.deleteAllChatRoomsForTeam(team);

            awaitUnsubscribed(leaver, teamTopic);
            awaitUnsubscribed(stayer, teamTopic);

            messagingTemplate.convertAndSend(teamTopic, "after-delete");

            assertThat(leaverClient.next()).isNull();
            assertThat(stayerClient.next()).isNull();
        }
    }

    @Test
    @DisplayName("멤버십 제거가 롤백되면 구독을 유지한다")
    void rolledBackRemovalKeepsSubscription() throws Exception {
        String topic = topic(groupRoom);
        try (Client client = connect(leaver)) {
            subscribeAll(client, leaver, topic);

            transactionTemplate.executeWithoutResult(status -> {
                eventPublisher.publishEvent(
                        new ChatRoomMemberRemovedEvent(groupRoom.getChatRoomId(), List.of(leaver.getUsername())));
                status.setRollbackOnly();
            });

            messagingTemplate.convertAndSend(topic, "still-member");

            assertThat(client.next()).startsWith("MESSAGE").contains("still-member");
        }
    }

    private String topic(ChatRoom room) {
        return "/sub/chat-rooms/" + room.getChatRoomId();
    }

    private User saveUser() {
        String id = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder()
                .username("cleanup-" + id)
                .email(id + "@test.local")
                .password("password")
                .name("사용자" + id)
                .department(Department.MATHEMATICS)
                .isSchoolVerified(true)
                .role(Role.USER)
                .build());
    }

    private Client connect(User user) throws Exception {
        String token = jwtTokenProvider
                .generateTokenByUsername(user.getUsername(), ClientType.WEB)
                .getAccessToken();
        Client client = new Client();
        client.raw("CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer " + token + "\n\n\0");
        assertThat(client.next()).startsWith("CONNECTED");
        return client;
    }

    private void subscribeAll(Client client, User user, String... destinations) throws Exception {
        for (String destination : destinations) {
            client.subscribe(destination);
            awaitSubscription(user, destination);
        }
    }

    // SimpleBroker는 RECEIPT를 보내지 않으므로, 구독이 등록될 때까지 레지스트리를 확인한다.
    private void awaitSubscription(User user, String destination) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (isSubscribed(user, destination)) {
                Thread.sleep(100); // 레지스트리 등록과 브로커 등록은 별도로 처리됨
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("구독이 등록되지 않았습니다: " + destination);
    }

    private void awaitUnsubscribed(User user, String... destinations) throws InterruptedException {
        for (String destination : destinations) {
            for (int i = 0; i < 100 && isSubscribed(user, destination); i++) {
                Thread.sleep(20);
            }
            assertThat(isSubscribed(user, destination))
                    .as("구독이 해제되어야 합니다: " + destination)
                    .isFalse();
        }
        Thread.sleep(100); // 브로커의 구독 해제 처리 대기
    }

    private boolean isSubscribed(User user, String destination) {
        return !simpUserRegistry
                .findSubscriptions(subscription -> subscription.getDestination().equals(destination)
                        && subscription.getSession().getUser().getName().equals(user.getUsername()))
                .isEmpty();
    }

    private class Client implements WebSocket.Listener, AutoCloseable {

        private final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        private final StringBuilder buffer = new StringBuilder();
        private final HttpClient httpClient = HttpClient.newHttpClient();
        private final WebSocket socket;
        private int subscriptionSequence = 0;

        Client() throws Exception {
            socket = httpClient
                    .newWebSocketBuilder()
                    .buildAsync(URI.create("ws://localhost:" + port + "/ws-chat"), this)
                    .get(5, TimeUnit.SECONDS);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                if (!buffer.toString().isBlank()) { // 하트비트 제외
                    frames.add(buffer.toString());
                }
                buffer.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        void raw(String frame) throws Exception {
            socket.sendText(frame, true).get(5, TimeUnit.SECONDS);
        }

        void subscribe(String destination) throws Exception {
            raw("SUBSCRIBE\nid:sub-" + subscriptionSequence++ + "\ndestination:" + destination + "\n\n\0");
        }

        String next() throws InterruptedException {
            return frames.poll(2, TimeUnit.SECONDS);
        }

        void drain() throws InterruptedException {
            Thread.sleep(300);
            frames.clear();
        }

        @Override
        public void close() {
            socket.abort();
        }
    }
}
