package com.iot.device.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置。
 *
 * <p><b>分页插件必须显式注册</b>：不注册时 {@code selectPage} 不会报错，
 * 而是静默地返回全部数据（total 也等于当前页条数），
 * 上线前只用 10 条种子数据测是发现不了的，数据一多直接把库拖垮。
 *
 * @author iot-platform
 */
@Configuration
public class MyBatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // 单页上限兜底：前端传 pageSize=100000 时不至于把内存打爆
        pagination.setMaxLimit(200L);
        // 页码超过总页数时返回空列表而不是回到第一页，避免「翻到底又被弹回首屏」的迷惑行为
        pagination.setOverflow(false);
        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
