package com.inuteamflow.server.domain.chat.dto;

import java.util.Collection;

/**
 * 채팅방 멤버십이 제거됐음을 알리는 이벤트. 채팅방 탈퇴, 팀 탈퇴/방출로 채팅방에서 빠진 경우에 발행한다.
 *
 * @param roomId 멤버십이 제거된 채팅방 ID
 * @param usernames 채팅방에서 빠진 사용자들의 로그인 아이디
 */
public record ChatRoomMemberRemovedEvent(Long roomId, Collection<String> usernames) {}
