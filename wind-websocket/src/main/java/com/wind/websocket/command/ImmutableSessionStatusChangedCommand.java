package com.wind.websocket.command;

import com.wind.websocket.core.WindSessionMessage;
import com.wind.websocket.core.WindSessionMessageActor;
import com.wind.websocket.core.WindSocketSessionStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 服务端完成会话状态更新后广播的状态通知。
 * 保留 Command 类型名以兼容已有消息协议，不作为客户端状态操作入口。
 *
 * @author wuxp
 * @date 2025-12-17 16:34
 **/
@AllArgsConstructor
@Getter
public class ImmutableSessionStatusChangedCommand implements WindSessionMessage {

    private final String id;

    private final String sessionId;

    private final WindSessionMessageActor sender;

    private final WindSocketSessionStatus status;

    private final LocalDateTime gmtCreate;

    public static ImmutableSessionStatusChangedCommand active(String sessionId) {
        return of(sessionId, WindSocketSessionStatus.ACTIVE);
    }

    public static ImmutableSessionStatusChangedCommand suspended(String sessionId) {
        return of(sessionId, WindSocketSessionStatus.SUSPENDED);
    }

    public static ImmutableSessionStatusChangedCommand of(String sessionId, WindSocketSessionStatus status) {
        return new ImmutableSessionStatusChangedCommand(UUID.randomUUID().toString(), sessionId, WindSessionMessageActor.ofSystem("system"),
                status, LocalDateTime.now());
    }
}
