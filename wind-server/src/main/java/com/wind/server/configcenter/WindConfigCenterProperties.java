package com.wind.server.configcenter;

import com.wind.common.enums.ConfigFileType;
import lombok.Data;

import java.util.Collections;
import java.util.List;

/**
 * 配置中心加载设置及应用配置引用。
 * 共享配置按约定分组引用，导入配置由应用指定来源和读取方式。
 *
 * @author wuxp
 * @date 2023-10-16 08:57
 **/
@Data
public class WindConfigCenterProperties {

    /**
     * 是否启用
     */
    private boolean enabled = true;

    /**
     * 应用引用的共享配置名称，按约定从 APP_SHARE 分组读取。
     * {@link com.wind.common.WindConstants#APP_SHARE_CONFIG_GROUP}
     */
    private List<String> sharedConfigs = Collections.emptyList();

    /**
     * 应用导入的配置，支持指定名称、分组、文件格式和刷新方式。
     */
    private List<SimpleConfigDescriptor> imports = Collections.emptyList();

    /**
     * 配置文件类型
     */
    private ConfigFileType configFileType = ConfigFileType.PROPERTIES;

}
