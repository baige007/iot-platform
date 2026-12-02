package com.iot.common.constant;

/**
 * 网关向下游服务传递身份信息时使用的请求头。
 *
 * <h3>为什么用请求头而不是让每个服务自己解 token</h3>
 * 网关已经完成验签与白名单校验，把结论通过请求头传下去，下游服务无需重复解析，
 * 也无需各自持有 JWT 密钥——密钥泄露面越小越好。
 *
 * <h3>安全前提（答辩会被问）</h3>
 * 这套机制成立的前提是<b>下游服务不直接对外暴露</b>，只能经网关访问。
 * 否则攻击者绕过网关，直接给服务发 {@code X-User-Id: 1} 就能冒充管理员。
 * 生产环境的加固手段有两种：
 * <ul>
 *   <li>网络层：服务只监听内网地址，安全组禁止外部访问服务端口；</li>
 *   <li>应用层：网关对身份头做 HMAC 签名（带时间戳防重放），下游验签通过才采信。</li>
 * </ul>
 * 本系统采用第一种（Docker 网络内部通信，只暴露网关 8080）。
 *
 * @author iot-platform
 */
public final class AuthHeaders {

    /** 用户主键 */
    public static final String USER_ID = "X-User-Id";

    /** 用户名 */
    public static final String USERNAME = "X-Username";

    /** 角色码，多个用英文逗号分隔 */
    public static final String ROLES = "X-User-Roles";

    /** JWT ID，退出登录与踢人时按它定位 Redis 白名单记录 */
    public static final String JTI = "X-Jti";

    /**
     * 客户端可能伪造的全部身份头，网关转发前必须一律清除。
     */
    public static final String[] ALL = {USER_ID, USERNAME, ROLES, JTI};

    private AuthHeaders() {
    }
}
