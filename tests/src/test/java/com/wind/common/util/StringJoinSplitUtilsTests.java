package com.wind.common.util;

import com.wind.common.enums.ConfigFileType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Set;

/**
 * @author wuxp
 * @date 2024-12-15 18:08
 **/
class StringJoinSplitUtilsTests {

    @Test
    void testJoin() {
        String result = StringJoinSplitUtils.join("12", "34");
        Assertions.assertEquals("12,34", result);
    }

    @Test
    void testSplit() {
        Set<String> result = StringJoinSplitUtils.split("GLOBAL,TRADE,APP,GLOBAL");
        Assertions.assertEquals(List.of("GLOBAL", "TRADE", "APP"), List.copyOf(result));
    }

    @Test
    void testSplitAsLong() {
        Set<Long> result = StringJoinSplitUtils.splitAsLong("3,1,2,3");
        Assertions.assertEquals(List.of(3L, 1L, 2L), List.copyOf(result));
    }

    @Test
    void testSplitAsEnums() {
        Set<ConfigFileType> result = StringJoinSplitUtils.splitAsEnums("JSON,PROPERTIES,YAML,JSON", ConfigFileType.class);
        Assertions.assertEquals(List.of(ConfigFileType.JSON, ConfigFileType.PROPERTIES, ConfigFileType.YAML), List.copyOf(result));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void testSplitAsLongWithEmptyInput(String text) {
        Set<Long> result = StringJoinSplitUtils.splitAsLong(text);
        Assertions.assertTrue(result.isEmpty());
        result.addAll(List.of(3L, 1L, 2L));
        Assertions.assertEquals(List.of(3L, 1L, 2L), List.copyOf(result));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void testSplitAsEnumsWithEmptyInput(String text) {
        Set<ConfigFileType> result = StringJoinSplitUtils.splitAsEnums(text, ConfigFileType.class);
        Assertions.assertTrue(result.isEmpty());
        result.addAll(List.of(ConfigFileType.JSON, ConfigFileType.PROPERTIES, ConfigFileType.YAML));
        Assertions.assertEquals(List.of(ConfigFileType.JSON, ConfigFileType.PROPERTIES, ConfigFileType.YAML), List.copyOf(result));
    }
}
