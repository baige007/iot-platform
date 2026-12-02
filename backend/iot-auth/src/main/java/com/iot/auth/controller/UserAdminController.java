package com.iot.auth.controller;

import com.iot.auth.dto.AuthDto;
import com.iot.auth.service.UserAdminService;
import com.iot.common.api.R;
import com.iot.common.api.ResultCode;
import com.iot.common.constant.AuthHeaders;
import com.iot.common.exception.BizException;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口，<b>仅系统管理员（ADMIN）可用</b>。
 *
 * <p>路径落在 {@code /api/v1/auth/**} 下，网关已有路由且<b>不在白名单</b>，
 * 因此请求到达这里时必然已经过 JWT 验签与 Redis 白名单校验；
 * 剩下的只有「是不是 ADMIN」这一步授权。
 *
 * <p>授权规则与设备模块的 {@code RoleGuard}、告警模块的 {@code OperatorSupport}
 * 各留一份，没有抽成公共类：这三条链路将来会各自演进（例如告警以后可能允许
 * 值班组长标记误报），共享一个全局 Guard 反而会把某个模块的规则改动扩散到全系统。
 *
 * @author iot-platform
 */
@RestController
@RequestMapping("/api/v1/auth/users")
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    /** 用户列表：不返回 password / salt / phone，见 AuthDto.UserVO 注释 */
    @GetMapping
    public R<List<AuthDto.UserVO>> list(
            @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles) {
        requireAdmin(roles, "查看用户列表");
        return R.ok(userAdminService.listUsers());
    }

    /**
     * 新增用户。
     *
     * <p>口令在前端用 SM2 公钥加密后传输，服务端解密、生成随机盐、
     * 算 SM3 摘要后写入 {@code sys_user}，并在同一事务里写 {@code sys_user_role}。
     * 角色不传默认 OPERATOR（一般运维权限）。
     *
     * <p>顺序仍是「{@code @Valid} 参数校验 → 角色校验」，与设备模块一致：
     * 非管理员提交非法字段时拿到 400 而不是 403。这是已知边界，见 README 第十八节。
     */
    @PostMapping
    public R<AuthDto.CreateUserResult> create(
            @Valid @RequestBody AuthDto.CreateUserRequest request,
            @RequestHeader(value = AuthHeaders.ROLES, required = false) String roles,
            @RequestHeader(value = AuthHeaders.USER_ID, required = false) Long operatorId) {
        requireAdmin(roles, "新增用户");
        if (operatorId == null) {
            throw new BizException(ResultCode.UNAUTHORIZED, "无法识别当前操作人，请通过网关访问");
        }
        return R.ok(userAdminService.createUser(request, operatorId), "用户创建成功");
    }

    /** 角色头由网关注入，多个角色逗号分隔；取不到一律按非管理员处理 */
    private void requireAdmin(String roles, String action) {
        boolean admin = false;
        if (roles != null && !roles.isBlank()) {
            for (String role : roles.split(",")) {
                if ("ADMIN".equalsIgnoreCase(role.trim())) {
                    admin = true;
                    break;
                }
            }
        }
        if (!admin) {
            throw new BizException(ResultCode.FORBIDDEN, "没有权限执行「" + action + "」，请联系管理员");
        }
    }
}
