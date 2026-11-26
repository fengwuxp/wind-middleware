package com.wind.server.configcenter;

import com.wind.common.enums.WindInfrastructureProvider;
import com.wind.common.enums.WindMiddlewareType;
import com.wind.common.util.WindClassUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 基础设施提供方的依赖和环境识别测试。
 */
class WindInfrastructureDetectorTests {

    @Test
    void testDetectAlibabaCloudWithSdk() {
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.aliyuncs.IAcsClient")).thenReturn(true);

            Set<WindInfrastructureProvider> providers = WindInfrastructureDetector.detectInfrastructureProviders();

            Assertions.assertEquals(Set.of(WindInfrastructureProvider.ALIBABA_CLOUD), providers);
            Assertions.assertThrows(UnsupportedOperationException.class, () -> providers.add(WindInfrastructureProvider.DEFAULT));
        }
    }

    /**
     * 独立进程只设置角色标识，验证自动识别不依赖完整 OIDC 配置或当前测试进程的环境。
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "arn:acs:ram::123456789:role/test-role"})
    void testProviderDetectionWithProcessEnvironment(String roleArn, @TempDir Path directory) throws Exception {
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path mockitoAgent = Path.of(Mockito.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Path outputFile = directory.resolve("provider-detection.log");
        ProcessBuilder builder = new ProcessBuilder(java.toString(), "-javaagent:" + mockitoAgent,
                "-cp", classpath, EnvironmentProbe.class.getName());
        builder.environment().remove("ALIBABA_CLOUD_ROLE_ARN");
        builder.environment().remove("ALIBABA_CLOUD_OIDC_PROVIDER_ARN");
        builder.environment().remove("ALIBABA_CLOUD_OIDC_TOKEN_FILE");
        if (roleArn != null) {
            builder.environment().put("ALIBABA_CLOUD_ROLE_ARN", roleArn);
        }
        builder.redirectErrorStream(true).redirectOutput(outputFile.toFile());

        Process process = builder.start();
        try {
            Assertions.assertTrue(process.waitFor(30, TimeUnit.SECONDS), "提供方探测子进程超时");
            String output = Files.readString(outputFile);
            Assertions.assertEquals(0, process.exitValue(), output);
            String expected = StringUtils.hasText(roleArn) ? "providers=[ALIBABA_CLOUD]" : "providers=[]";
            Assertions.assertTrue(output.contains(expected), output);
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void testMiddlewareDetectionReturnsCurrentClasspathSnapshot() {
        try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
            classes.when(() -> WindClassUtils.isPresent("com.mysql.cj.jdbc.Driver")).thenReturn(true);

            Set<WindMiddlewareType> first = WindInfrastructureDetector.getDependenciesMiddlewareTypes();

            Assertions.assertEquals(List.of(WindMiddlewareType.WIND, WindMiddlewareType.MYSQL), List.copyOf(first));
            classes.when(() -> WindClassUtils.isPresent("com.mysql.cj.jdbc.Driver")).thenReturn(false);
            classes.when(() -> WindClassUtils.isPresent("org.springframework.data.redis.core.Cursor")).thenReturn(true);

            Set<WindMiddlewareType> second = WindInfrastructureDetector.getDependenciesMiddlewareTypes();

            Assertions.assertEquals(List.of(WindMiddlewareType.WIND, WindMiddlewareType.REDIS), List.copyOf(second));
            Assertions.assertEquals(List.of(WindMiddlewareType.WIND, WindMiddlewareType.MYSQL), List.copyOf(first));
            Assertions.assertThrows(UnsupportedOperationException.class, () -> first.add(WindMiddlewareType.OSS));
            Assertions.assertThrows(UnsupportedOperationException.class, () -> second.add(WindMiddlewareType.OSS));
        }
    }

    /**
     * 在受控子进程中排除 SDK 类路径信号，只观察真实环境变量的探测结果。
     */
    public static class EnvironmentProbe {
        public static void main(String[] args) {
            try (MockedStatic<WindClassUtils> classes = Mockito.mockStatic(WindClassUtils.class)) {
                System.out.println("providers=" + WindInfrastructureDetector.detectInfrastructureProviders());
            }
        }
    }

}
