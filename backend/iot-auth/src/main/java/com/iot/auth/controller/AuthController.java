package com.iot.auth.controller;

import com.iot.auth.dto.AuthDto;
import com.iot.auth.service.AuthService;
import com.iot.common.api.R;
import com.iot.common.api.ResultCode;
import com.iot.common.constant.AuthHeaders;
import com.iot.common.crypto.Sm2Util;
import com.iot.common.exception.BizException;
import com.iot.common.security.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 登录相关接口。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    private final Sm2Util.KeyPairHex sm2KeyPair;

    private final JwtUtil jwtUtil;

    public AuthController(AuthService authService, Sm2Util.KeyPairHex sm2KeyPair, JwtUtil jwtUtil) {
        this.authService = authService;
        this.sm2KeyPair = sm2KeyPair;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 下发 SM2 公钥，前端用它加密口令。
     *
     * <p>公钥本来就能公开，所以不需要鉴权；但要注意它每次服务重启都会变，
     * 前端应在登录页加载时实时拉取，不要硬编码。
     */
    @GetMapping("/public-key")
    public R<Map<String, String>> publicKey() {
        return R.ok(Map.of(
                "algorithm", "SM2",
                "publicKey", sm2KeyPair.publicKey()));
    }

    /**
     * 登录。
     */
    @PostMapping("/login")
    public R<AuthDto.LoginResponse> login(@Valid @RequestBody AuthDto.LoginRequest request) {
        return R.ok(authService.login(request), "登录成功");
    }

    /**
     * 当前登录用户信息。
     *
     * <p>用户主键来自网关注入的 {@code X-User-Id} 头，而不是从 token 里自己再解一遍：
     * 网关已经验过签、查过 Redis 白名单，下游重复解析等于把同一件事做两次。
     *
     * <p>该接口<b>不在网关白名单</b>里，因此到达这里时一定已经过了鉴权。
     * 若该头缺失（说明请求绕过了网关直连服务），直接拒绝——这是防绕过的一道闸。
     */
    @GetMapping("/me")
    public R<AuthDto.UserProfile> me(
            @RequestHeader(value = AuthHeaders.USER_ID, required = false) Long userId) {
        if (userId == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "请通过网关访问");
        }
        return R.ok(authService.currentUser(userId));
    }

    /**
     * 退出登录。
     *
     * <p>直接把 Authorization 头里的 token 解析出 jti 后从白名单删除，
     * 不需要前端额外传参，也避免前端伪造别人的 jti。
     */
    @PostMapping("/logout")
    public R<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        String token = stripBearer(authorization);
        Claims claims = jwtUtil.parseQuietly(token);
        if (claims != null) {
            authService.logout(claims.getId());
        }
        // 无论 token 是否有效都返回成功：退出登录是幂等操作，
        // 报错只会让前端卡在登录态里出不去
        return R.ok();
    }

    private String stripBearer(String authorization) {
        if (authorization == null) {
            return null;
        }
        return authorization.startsWith("Bearer ")
                ? authorization.substring(7).trim()
                : authorization.trim();
    }
}
