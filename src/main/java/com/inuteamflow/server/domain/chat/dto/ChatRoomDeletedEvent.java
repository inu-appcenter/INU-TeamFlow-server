package com.inuteamflow.server.domain.chat.dto;

/**
 * 채팅방이 삭제됐음을 알리는 이벤트. 팀 삭제로 팀의 채팅방이 함께 삭제될 때 발행한다.
 *
 * @param roomId 삭제된 채팅방 ID
 */
public record ChatRoomDeletedEvent(Long roomId) {}
