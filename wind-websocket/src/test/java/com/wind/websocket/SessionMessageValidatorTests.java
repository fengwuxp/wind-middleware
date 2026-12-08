package com.wind.websocket;

import com.wind.websocket.chat.ChatMessageContent;
import com.wind.websocket.chat.ImmutableChatMessage;
import com.wind.websocket.command.ImmutableMessageRevokeCommand;
import com.wind.websocket.command.ImmutableSessionStatusChangedCommand;
import com.wind.websocket.core.DefaultSessionMessageActorType;
import com.wind.websocket.core.WindSessionMessageActor;
import com.wind.websocket.core.WindSocketSessionStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SessionMessageValidatorTests {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 12, 7, 10, 0);

    @Test
    void testValidateAcceptsChatEnvelopeWithoutSequence() {
        ImmutableChatMessage message = chat("message-1", "session-1", WindSessionMessageActor.ofUser("user-1"), CREATED);
        assertDoesNotThrow(() -> SessionMessageValidator.validate(message));
    }

    @Test
    void testValidateAcceptsUserActorWithOptionalDisplayName() {
        assertDoesNotThrow(() -> SessionMessageValidator.validate(chat("message-1", "session-1",
                WindSessionMessageActor.ofUser("user-1", null), CREATED)));
        assertDoesNotThrow(() -> SessionMessageValidator.validate(chat("message-1", "session-1",
                WindSessionMessageActor.ofUser("user-1", "用户昵称"), CREATED)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "id\nother", "id\r\nother", "id\u0000other", "id\u0085other"})
    void testValidateRejectsMalformedIdentifiers(String invalid) {
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(
                chat(invalid, "session-1", WindSessionMessageActor.ofUser("user-1"), CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(
                chat("message-1", invalid, WindSessionMessageActor.ofUser("user-1"), CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(
                chat("message-1", "session-1", WindSessionMessageActor.ofUser(invalid), CREATED)));
    }

    @Test
    void testValidateRejectsIncompleteEnvelope() {
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(null));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(chat("message-1", "session-1", null, CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(chat("message-1", "session-1",
                new WindSessionMessageActor("user-1", "昵称", null), CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(chat("message-1", "session-1",
                WindSessionMessageActor.ofUser("user-1"), null)));
    }

    @Test
    void testValidateChecksRevokeCommandEnvelope() {
        assertDoesNotThrow(() -> SessionMessageValidator.validate(new ImmutableMessageRevokeCommand(
                "message-1", "session-1", "user-1", CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(new ImmutableMessageRevokeCommand(
                "message-1", "session-1", "", CREATED)));
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(new ImmutableMessageRevokeCommand(
                "message-1", "session-1", "user-1", null)));
    }

    @Test
    void testValidateAcceptsServerStatusNotification() {
        assertDoesNotThrow(() -> SessionMessageValidator.validate(ImmutableSessionStatusChangedCommand.active("session-1")));
    }

    @Test
    void testValidateRejectsMissingStatusAndNonSystemActor() {
        assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(new ImmutableSessionStatusChangedCommand(
                "event-1", "session-1", WindSessionMessageActor.ofSystem("system"), null, CREATED)));
        for (DefaultSessionMessageActorType type : List.of(DefaultSessionMessageActorType.USER, DefaultSessionMessageActorType.ROBOT)) {
            assertThrows(IllegalArgumentException.class, () -> SessionMessageValidator.validate(new ImmutableSessionStatusChangedCommand(
                    "event-1", "session-1", new WindSessionMessageActor("actor-1", null, type), WindSocketSessionStatus.ACTIVE, CREATED)));
        }
    }

    private static ImmutableChatMessage chat(String id, String sessionId, WindSessionMessageActor sender, LocalDateTime created) {
        return ImmutableChatMessage.builder().id(id).sessionId(sessionId).sender(sender).gmtCreate(created)
                .body(List.of(ChatMessageContent.text("a<b，List<String>"))).build();
    }
}
