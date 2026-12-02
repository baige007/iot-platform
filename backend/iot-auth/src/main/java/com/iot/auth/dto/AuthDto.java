package com.iot.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;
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

    /* ==================== 用户管理（ADMIN 专属） ==================== */

    /**
     * 新增用户请求。
     *
     * <p>{@code password} 与登录接口一样是<b>前端用 SM2 公钥加密后的密文</b>，不是明文：
     * 新建账号时口令要过一次网络，如果这里图省事直接收明文，就成了整条链路里
     * 唯一的明文口令入口，把登录做的加密保护抵消掉。服务端解密后只用于算 SM3 摘要，
     * 不落日志、不回显。
     *
     * <p>{@code roleCode} 留空默认 {@code OPERATOR}（运维人员）：
     * 新账号应该拿到「能看、能处置告警」的一般管理权限，而不是直接给全部权限。
     */
    @Data
    public static class CreateUserRequest {

        @NotBlank(message = "登录账号不能为空")
        @Size(min = 3, max = 32, message = "登录账号长度需为 3~32 位")
        @Pattern(regexp = "^[A-Za-z0-9_.-]+$", message = "账号只能包含字母、数字、下划线、点和连字符")
        private String username;

        /** SM2 密文口令（十六进制），服务端解密后校验强度并生成 SM3 摘要 */
        @NotBlank(message = "口令不能为空")
        private String password;

        @NotBlank(message = "姓名不能为空")
        @Size(max = 64, message = "姓名不能超过 64 字")
        private String realName;

        @Size(max = 128, message = "所属单位不能超过 128 字")
        private String deptName;

        /** 角色编码；为空默认 OPERATOR。必须是 sys_role 里已存在的编码 */
        @Size(max = 64, message = "角色编码过长")
        private String roleCode;
    }

    /** 新增用户结果：回显账号与它实际拿到的角色、权限，便于管理员核对 */
    public record CreateUserResult(
            Long userId,
            String username,
            String realName,
            String roleCode,
            String roleName,
            List<String> permissions) {
    }

    /**
     * 用户列表行。
     *
     * <p>刻意不含 password / salt / phone：这三列一个都不该出现在管理界面里，
     * 也不该出现在接口响应中——列表接口最容易被忽略，却是泄漏面最大的地方。
     */
    @Data
    public static class UserVO {

        private Long id;

        private String username;

        private String realName;

        private String deptName;

        /** 1 启用 0 停用 */
        private Integer status;

        private List<String> roles;

        private LocalDateTime lastLoginAt;

        private LocalDateTime createTime;
    }
}
