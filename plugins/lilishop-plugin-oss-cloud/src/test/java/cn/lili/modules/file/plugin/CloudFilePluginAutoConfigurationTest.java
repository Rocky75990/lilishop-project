package cn.lili.modules.file.plugin;

import cn.lili.common.properties.LocalFileProperties;
import cn.lili.modules.file.plugin.impl.AliFilePlugin;
import cn.lili.modules.system.entity.dto.OssSetting;
import cn.lili.modules.system.service.SettingService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 云对象存储模块装配单元测试。
 * 验证引入 {@code lilishop-plugin-oss-cloud} 后，四大云存储提供者通过普通 {@code @Configuration} 与
 * {@code @ComponentScan("cn.lili")} 注册进 {@link FilePluginFactory} 并与内置 LOCAL 提供者共存。
 *
 * @author Bulbasaur
 * @since 2026-12-05
 */
class CloudFilePluginAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    BuiltInFilePluginProviders.class,
                    CloudFilePluginAutoConfiguration.class,
                    FilePluginFactory.class
            )
            .withBean(SettingService.class, () -> mock(SettingService.class))
            .withBean(LocalFileProperties.class, LocalFileProperties::new);

    /**
     * 验证云对象存储配置注册了 LOCAL + 四大云存储策略，且支持通过 createForSetting 构造独立阿里云存储实例。
     */
    @Test
    void configurationShouldRegisterAllCloudFilePluginProviders() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(FilePluginFactory.class);
            FilePluginFactory factory = context.getBean(FilePluginFactory.class);
            assertThat(factory.registeredTypes())
                    .containsAll(List.of("LOCAL", "MINIO", "ALI_OSS", "HUAWEI_OBS", "TENCENT_COS"));

            OssSetting aliSetting = new OssSetting();
            aliSetting.setType("ALI_OSS");
            aliSetting.setAliyunOSSBucketName("im-bucket");
            aliSetting.setAliyunOSSEndPoint("oss-cn-beijing.aliyuncs.com");
            try (FilePlugin plugin = factory.createForSetting(aliSetting)) {
                assertThat(plugin).isInstanceOf(AliFilePlugin.class);
            }
        });
    }

    /**
     * 验证不依赖 AutoConfiguration.imports 时，模拟 @SpringBootApplication 组件扫描（含 AutoConfigurationExcludeFilter）
     * 仍可直接发现 CloudFilePluginAutoConfiguration 并注册全部四大云存储插件。
     */
    @Test
    void componentScanWithAutoConfigExcludeShouldDiscoverCloudProviders() {
        new ApplicationContextRunner()
                .withUserConfiguration(ComponentScanWithAutoConfigExclude.class)
                .withBean(SettingService.class, () -> mock(SettingService.class))
                .withBean(LocalFileProperties.class, LocalFileProperties::new)
                .run(context -> {
                    assertThat(context).hasSingleBean(FilePluginFactory.class);
                    FilePluginFactory factory = context.getBean(FilePluginFactory.class);
                    assertThat(factory.registeredTypes())
                            .containsAll(List.of("LOCAL", "MINIO", "ALI_OSS", "HUAWEI_OBS", "TENCENT_COS"));
                });
    }

    /**
     * 模拟 @SpringBootApplication 的组件扫描与 AutoConfigurationExcludeFilter 排除行为。
     *
     * @author Bulbasaur
     * @since 2026-12-19
     */
    @Configuration(proxyBeanMethods = false)
    @ComponentScan(
            basePackageClasses = FilePluginFactory.class,
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.CUSTOM,
                    classes = AutoConfigurationExcludeFilter.class
            )
    )
    static class ComponentScanWithAutoConfigExclude {
    }
}
