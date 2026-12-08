package com.wind.server.web.restful;

import com.wind.common.exception.BaseException;
import com.wind.common.i18n.SpringI18nMessageUtils;
import com.wind.server.web.supports.ApiResp;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.AbstractMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.util.StringUtils;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.Objects;

/**
 * @author wuxp
 * @date 2024-09-23 10:07
 **/
class RestfulApiRespFactoryTests {

    private static final String TEST_MESSAGE = "测试";

    @BeforeEach
    void setup() {
        SpringI18nMessageUtils.setI18nKeyMatcher(StringUtils::hasText);
        SpringI18nMessageUtils.setMessageSource(new AbstractMessageSource() {
            @Override
            protected MessageFormat resolveCode(@NonNull String code, @NonNull Locale locale) {
                return new MessageFormat(Objects.equals(locale, Locale.CHINA) ? TEST_MESSAGE : "test");
            }
        });
        RestfulApiRespFactory.configureFriendlyExceptionMessageConverter(FriendlyExceptionMessageConverter.i18n());
    }

    @Test
    void testWithThrowable() {
        ApiResp<Object> resp = RestfulApiRespFactory.withThrowable(BaseException.common(TEST_MESSAGE));
        Assertions.assertEquals("测试", resp.getErrorMessage());
        SpringI18nMessageUtils.setLocaleSupplier(() -> Locale.US);
        resp = RestfulApiRespFactory.withThrowable(BaseException.common(TEST_MESSAGE));
        Assertions.assertEquals("test", resp.getErrorMessage());
    }

    @Test
    void testAccessDeniedReturnsForbidden() {
        ApiResp<Object> response = RestfulApiRespFactory.withThrowable(new AccessDeniedException(TEST_MESSAGE));
        Assertions.assertEquals(HttpStatus.FORBIDDEN, response.getHttpStatus());
        Assertions.assertEquals("403", response.getErrorCode());
        Assertions.assertFalse(response.isSuccess());
        Assertions.assertNull(response.getData());
    }

    @Test
    void testMethodAuthorizationDeniedReturnsForbidden() {
        ApiResp<Object> response = RestfulApiRespFactory.withThrowable(new AuthorizationDeniedException(TEST_MESSAGE));
        Assertions.assertEquals(HttpStatus.FORBIDDEN, response.getHttpStatus());
        Assertions.assertEquals("403", response.getErrorCode());
        Assertions.assertFalse(response.isSuccess());
        Assertions.assertNull(response.getData());
    }

    @Test
    void testAuthenticationFailureRemainsUnauthorized() {
        ApiResp<Object> response = RestfulApiRespFactory.withThrowable(new BadCredentialsException(TEST_MESSAGE));
        Assertions.assertEquals(HttpStatus.UNAUTHORIZED, response.getHttpStatus());
        Assertions.assertEquals("401", response.getErrorCode());
    }

    @Test
    void testBusinessForbiddenRetainsItsStatus() {
        ApiResp<Object> response = RestfulApiRespFactory.withThrowable(BaseException.forbidden(TEST_MESSAGE));
        Assertions.assertEquals(HttpStatus.FORBIDDEN, response.getHttpStatus());
        Assertions.assertEquals("403", response.getErrorCode());
    }

    @Test
    void testUnknownAndWrappedFailuresRemainServerErrors() {
        for (Throwable failure : new Throwable[]{new IllegalStateException(TEST_MESSAGE),
                new IllegalStateException(TEST_MESSAGE, new AccessDeniedException(TEST_MESSAGE))}) {
            ApiResp<Object> response = RestfulApiRespFactory.withThrowable(failure);
            Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getHttpStatus());
            Assertions.assertEquals("500", response.getErrorCode());
        }
    }

}
