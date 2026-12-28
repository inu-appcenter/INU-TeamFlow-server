package com.inuteamflow.server.global.websocket;

import com.inuteamflow.server.domain.chat.dto.ChatRoomDeletedEvent;
import com.inuteamflow.server.domain.chat.dto.ChatRoomMemberRemovedEvent;
import java.util.Set;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;

/**
 * 채팅방에서 빠진 사용자의 STOMP 구독을 서버에서 해제한다.
 *
 * <p>구독 권한은 SUBSCRIBE 시점에만 검사하므로, 멤버십이 사라져도 이미 맺어진 구독은 남아 메시지를 계속 받게 된다.
 * SimpleBroker에는 서버가 구독을 해제하는 API가 없어서, 클라이언트가 보낸 것처럼 UNSUBSCRIBE 메시지를 인바운드 채널에 넣는다.</p>
 */
@Slf4j
@Component
public class StompSubscriptionManager {

    private final SimpUserRegistry simpUserRegistry;
    private final MessageChannel clientInboundChannel;
    private final ApplicationEventPublisher eventPublisher;

    public StompSubscriptionManager(
            SimpUserRegistry simpUserRegistry,
            @Qualifier("clientInboundChannel") MessageChannel clientInboundChannel,
            ApplicationEventPublisher eventPublisher) {
        this.simpUserRegistry = simpUserRegistry;
        this.clientInboundChannel = clientInboundChannel;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 멤버십 제거가 커밋된 뒤 해당 사용자들의 채팅방 구독(메시지, 읽음)을 해제한다.
     *
     * @param event 채팅방 멤버 제거 이벤트
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleChatRoomMemberRemoved(ChatRoomMemberRemovedEvent event) {
        Set<String> usernames = Set.copyOf(event.usernames());
        unsubscribeRoom(
                event.roomId(),
                subscription ->
                        usernames.contains(subscription.getSession().getUser().getName()));
    }

    /**
     * 채팅방 삭제가 커밋된 뒤 그 방을 구독 중인 모든 사용자의 구독(메시지, 읽음)을 해제한다.
     *
     * @param event 채팅방 삭제 이벤트
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleChatRoomDeleted(ChatRoomDeletedEvent event) {
        unsubscribeRoom(event.roomId(), subscription -> true);
    }

    private void unsubscribeRoom(Long roomId, Predicate<SimpSubscription> target) {
        Set<String> destinations = Set.of("/sub/chat-rooms/" + roomId, "/sub/chat-rooms/" + roomId + "/read");

        simpUserRegistry
                .findSubscriptions(subscription ->
                        destinations.contains(subscription.getDestination()) && target.test(subscription))
                .forEach(this::unsubscribe);
    }

    private void unsubscribe(SimpSubscription subscription) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.UNSUBSCRIBE);
        accessor.setSessionId(subscription.getSession().getId());
        accessor.setSubscriptionId(subscription.getId());
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        clientInboundChannel.send(message);
        // 브로커와 별개로 SimpUserRegistry도 구독 목록을 갖고 있고, 채팅 푸시 여부 판단에 쓰이므로 함께 갱신한다.
        eventPublisher.publishEvent(new SessionUnsubscribeEvent(this, message, null));
        log.info(
                "[WS] 채팅방 구독 해제 - sessionId: {}, destination: {}",
                subscription.getSession().getId(),
                subscription.getDestination());
    }
}
