package com.iot.common.config;

import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 全局 JSON 序列化约定。
 *
 * <h3>为什么需要这个类</h3>
 * 各服务的 application.yml 里都写了 {@code spring.jackson.date-format: yyyy-MM-dd HH:mm:ss}，
 * 但<b>这个配置只对 {@code java.util.Date} 生效</b>，对 JSR-310 的
 * {@code LocalDateTime} 无效——实测接口返回的是 {@code "2026-11-30T08:05:00"}，
 * 带着 ISO 的 {@code T}，直接铺到表格里很难看，前端还得各自格式化一遍。
 *
 * <h3>只改序列化，不改反序列化</h3>
 * 这里只注册 {@code Serializer}。反序列化保持 Jackson 默认（既能解析 ISO，
 * 也能解析 {@code yyyy-MM-dd HH:mm:ss}），因为入参格式一旦收紧，
 * 老前端传 ISO 就会直接 400——出参格式是给人看的，入参格式是给机器用的，
 * 后者应该尽量宽容。
 *
 * <h3>为什么放在 common</h3>
 * 放在各服务里要写 4 遍，改一次忘一处就会出现「设备页正常、告警页还是 T」这种
 * 说不清是前端还是后端的问题。common 被所有服务依赖，且都 {@code scanBasePackages="com.iot"}，
 * 一处生效。
 *
 * @author iot-platform
 */
@Configuration
public class JacksonConfig {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer iotJacksonCustomizer() {
        return builder ->
                builder.serializerByType(LocalDateTime.class, new LocalDateTimeSerializer(DATE_TIME));
    }
}
