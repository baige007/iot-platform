package com.iot.gateway.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关鉴权相关的可配置项。
 *
 * <p>白名单写进配置文件而不是硬编码在过滤器里，原因有两个：
 * <ul>
 *   <li>新增一个开放接口（比如短信回调、健康探针）不需要改代码重新发版；</li>
 *   <li>答辩/评审时，白名单一眼可见，能直接回答「哪些接口不需要登录」。</li>
 * </ul>
 *
 * @author iot-platform
 */
@ConfigurationProperties(prefix = "iot.gateway.auth")
public class GatewayAuthProperties {

    /**
     * 免鉴权路径，支持 Ant 风格通配符（{@code /actuator/**}）。
     *
     * <p><b>只放真正必须公开的接口。</b>任何登录后才能用的接口都不要往这里加——
     * 白名单是最容易被写滥的地方，一次图方便就可能把一个管理接口暴露成匿名可访问。
     */
    private List<String> whitelist = new ArrayList<>();

    /**
     * 是否把 token 里的 jti 通过请求头传给下游。默认开启，退出登录要靠它。
     */
    private boolean forwardJti = true;

    public List<String> getWhitelist() {
        return whitelist;
    }

    public void setWhitelist(List<String> whitelist) {
        this.whitelist = whitelist;
    }

    public boolean isForwardJti() {
        return forwardJti;
    }

    public void setForwardJti(boolean forwardJti) {
        this.forwardJti = forwardJti;
    }
}
