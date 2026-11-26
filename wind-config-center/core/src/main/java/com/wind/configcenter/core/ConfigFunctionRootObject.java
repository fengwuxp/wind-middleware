package com.wind.configcenter.core;

import com.wind.common.WindConstants;
import com.wind.common.jul.WindJulLogFactory;
import com.wind.common.util.ServiceInfoUtils;
import com.wind.core.WindCredentialsProvider;
import com.wind.jackson.WindJson;
import com.wind.security.crypto.symmetric.AesTextEncryptor;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;

import java.util.Map;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 用于配置执行的 spring expression root object
 *
 * @author wuxp
 * @date 2025-03-11 10:44
 **/
record ConfigFunctionRootObject(TextEncryptor encryptor, WindCredentialsProvider windCredentialsProvider) {

    private static final Logger LOGGER = WindJulLogFactory.getLogger(ConfigFunctionRootObject.class);

    @Deprecated(forRemoval = true)
    private static final String SECRET_KEY = "WIND_SAE_KEY";

    private static final String WIND_CONFIG_SECRET_KEY_NAME = "WIND_CONFIG_SECRET_KEY";

    public ConfigFunctionRootObject() {
        this(getDefaultEncryptor(), getCredentialsProvider());
    }

    /**
     * 配置解密
     *
     * @param content 待解密内容
     * @return 解密结果
     */
    public String DEC(String content) {
        try {
            return encryptor.decrypt(content);
        } catch (Exception exception) {
            // 解密输入和异常消息可能包含敏感值，不写入启动日志。
            LOGGER.log(Level.WARNING, "配置解密失败 errorType = {0}", exception.getClass().getSimpleName());
            return content;
        }
    }

    /**
     * 获取凭据的函数
     *
     * @param name 凭据名称
     * @return 凭据内容
     */
    public String CRE(String name) {
        return CRE(name, null);
    }

    /**
     * 获取凭据的函数
     *
     * @param name 凭据名称
     * @param key  凭据 key
     * @return 凭据内容
     */
    public String CRE(String name, @Nullable String key) {
        String credentials = windCredentialsProvider.getCredentials(name);
        if (StringUtils.hasText(key)) {
            // 有配置 key 则认为是 json
            Map<String, Object> values = WindJson.parseObject(credentials, new TypeReference<>() {
            });
            return (String) values.get(key);
        }
        return credentials;
    }

    private static TextEncryptor getDefaultEncryptor() {
        String secret = ServiceInfoUtils.getSystemProperty(WIND_CONFIG_SECRET_KEY_NAME);
        if (!StringUtils.hasText(secret)) {
            secret = ServiceInfoUtils.getSystemProperty(SECRET_KEY);
        }
        if (StringUtils.hasText(secret)) {
            return new AesTextEncryptor(secret, WindConstants.WIND);
        }
        return new TextEncryptor() {
            @Override
            @NonNull
            public String encrypt(@NonNull String text) {
                return text;
            }

            @Override
            @NonNull
            public String decrypt(@NonNull String encryptedText) {
                return encryptedText;
            }
        };
    }

    @NotNull
    private static WindCredentialsProvider getCredentialsProvider() {
        ServiceLoader<WindCredentialsProvider> services = ServiceLoader.load(WindCredentialsProvider.class);
        return services.findFirst().orElseThrow(() -> new UnsupportedOperationException("No Found WindCredentialsProvider"));
    }
}
