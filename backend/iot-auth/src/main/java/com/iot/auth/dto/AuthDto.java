package com.iot.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 认证相关 DTO 集中定义。
 *
 * <p>放一个文件里是因为它们都只服务登录这一条链路，字段加起来不到 30 个；
 * 拆成 5 个文件反而不好对照「请求长什么样 / 响应长什么样」。
 * 等接口多了（设备、告警各自成套）再按业务拆包。
 *
 * @author iot-platform
 */
public final class AuthDto {

    private AuthDto() {
    }

    /**
     * 登录请求。
     *
     * <p>{@code password} 不是明文，是前端用服务端 SM2 公钥加密后的十六进制密文
     * （C1C3C2 顺序）。这样即使被中间人抓到，拿到的也是密文。
     */
    @Data
    public static class LoginRequest {

        @NotBlank(message = "用户名不能为空")
        @Size(max = 64, message = "用户名过长")
        private String username;

        @NotBlank(message = "口令不能为空")
        private String password;

        /** 滑块验证通过后拿到的凭据，一次性使用 */
        @NotBlank(message = "请先完成滑块验证")
        private String captchaTicket;
    }

    /**
     * 登录响应。
     *
     * <p>故意不回传 password / salt / phone，这几个字段前端一个都不需要。
     */
    @Data
    public static class LoginResponse {

        private String token;

        private String tokenType = "Bearer";

        /** 有效期（秒） */
        private long expiresIn;

        private Long userId;

        private String username;

        private String realName;

        private String deptName;

        private String avatar;

        private List<String> roles;

        /** 扁平化后的权限码，前端路由守卫直接用它判可见性 */
        private List<String> permissions;
    }

    /**
     * 当前登录用户信息，用于前端刷新页面后恢复会话。
     *
     * <p>与 {@link LoginResponse} 的区别：不含 token 与有效期，
     * 因为调用它的时候前端手里已经有 token 了。
     */
    public record UserProfile(
            Long userId,
            String username,
            String realName,
            String deptName,
            String avatar,
            List<String> roles,
            List<String> permissions) {
    }

    /**
     * 滑块验证码响应。
     *
     * <p>返回两张图：带缺口的背景图 + 可拖动的拼图块。两者都是 data URI，前端直接塞进 img.src。
     */
    public record CaptchaResponse(
            String captchaId,
            String backgroundImage,
            String pieceImage,
            int pieceWidth,
            int pieceHeight,
            int canvasWidth,
            int canvasHeight) {
    }

    /**
     * 滑块提交。
     *
     * @param captchaId 验证码 id
     * @param x         用户拖动后拼图块的水平落点（相对画布左边）
     */
    @Data
    public static class CaptchaVerifyRequest {

        @NotBlank(message = "captchaId 不能为空")
        private String captchaId;

        private int x;

        /** 拖动耗时（毫秒），用于识别机器拖动，可选 */
        private long duration;
    }

    /**
     * 滑块校验通过后返回的一次性凭据。
     */
    public record CaptchaTicket(String ticket, long expiresIn) {
    }
}
