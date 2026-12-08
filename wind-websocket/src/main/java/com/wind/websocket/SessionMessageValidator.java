package com.wind.websocket;

import com.wind.websocket.command.ImmutableSessionStatusChangedCommand;
import com.wind.websocket.core.WindSessionMessage;
import com.wind.websocket.core.WindSessionMessageActor;
import org.springframework.util.Assert;

/**
 * 校验会话消息的公共信封结构，不承担正文处理、身份认证或业务授权。
 *
 * @author wuxp
 * @since 2026-12-07
 */
public final class SessionMessageValidator {

    private SessionMessageValidator() {
        throw new AssertionError();
    }

    /**
     * 校验公共标识、发送者及时间；状态通知还必须具有状态值和系统发送者类型。
     * 系统类型声明本身不是身份凭据，调用入口仍须验证可信来源和会话权限。
     * 消息序号可由服务端稍后分配，不在本方法中断言。
     *
     * @param message 待检查消息，不允许为 null
     * @throws IllegalArgumentException 信封字段缺失、标识包含控制字符或状态通知结构非法
     */
    public static void validate(WindSessionMessage message) {
        Assert.notNull(message, "消息不能为空");
        validateIdentifier(message.getId(), "消息标识");
        validateIdentifier(message.getSessionId(), "会话标识");
        WindSessionMessageActor sender = message.getSender();
        Assert.notNull(sender, "消息发送者不能为空");
        validateIdentifier(sender.id(), "发送者标识");
        Assert.notNull(sender.type(), "消息发送者类型不能为空");
        Assert.notNull(message.getGmtCreate(), "消息时间不能为空");
        if (message instanceof ImmutableSessionStatusChangedCommand command) {
            Assert.notNull(command.getStatus(), "会话状态不能为空");
            Assert.isTrue(sender.isSystem(), "会话状态通知必须由系统发送");
        }
    }

    private static void validateIdentifier(String value, String fieldName) {
        Assert.hasText(value, fieldName + "不能为空");
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                throw new IllegalArgumentException(fieldName + "不能包含控制字符");
            }
        }
    }
}
