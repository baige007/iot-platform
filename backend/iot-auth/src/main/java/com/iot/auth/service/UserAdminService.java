package com.iot.auth.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iot.auth.dto.AuthDto;
import com.iot.auth.entity.SysUser;
import com.iot.auth.mapper.SysUserMapper;
import com.iot.common.api.ResultCode;
import com.iot.common.crypto.Sm2Util;
import com.iot.common.crypto.Sm3Util;
import com.iot.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 用户管理（仅 ADMIN 调用）。
 *
 * <h3>为什么不把这两个方法加进 {@link AuthService}</h3>
 * {@code AuthService.login} 有一段很关键的注释：它<b>不能</b>加事务，
 * 否则登录失败时「失败次数 +1」会被一起回滚，暴力破解防护直接失效。
 * 而新增用户要同时写 {@code sys_user} 和 {@code sys_user_role} 两张表，
 * <b>必须</b>是一个事务。两种相反的约束放在同一个类里，迟早有人给类上加一个
 * {@code @Transactional} 把登录拖进事务。拆成独立 Bean，各自的事务边界一眼可见。
 *
 * <h3>新账号为什么默认 OPERATOR</h3>
 * 需求是「赋予一般的应该有的管理权限」：能看设备、能读告警、能处置告警，
 * 但不给删除设备、标记误报、复原告警、再建账号这类影响全局的动作。
 * 这正好是 {@code OPERATOR} 的权限集合。默认最小权限，需要更高权限由管理员
 * 显式选择角色，而不是新账号一建出来就是第二个超级管理员。
 *
 * @author iot-platform
 */
@Service
public class UserAdminService {

    private static final Logger log = LoggerFactory.getLogger(UserAdminService.class);

    /** 新账号默认角色 */
    public static final String DEFAULT_ROLE_CODE = "OPERATOR";

    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 64;

    private final SysUserMapper userMapper;

    private final Sm2Util.KeyPairHex sm2KeyPair;

    private final ObjectMapper objectMapper;

    public UserAdminService(SysUserMapper userMapper,
                            Sm2Util.KeyPairHex sm2KeyPair,
                            ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.sm2KeyPair = sm2KeyPair;
        this.objectMapper = objectMapper;
    }

    /**
     * 用户列表。角色编码在 SQL 里聚合成逗号串，这里拆成 List，
     * 前端不用为了显示「运维人员」再做一次映射。
     */
    public List<AuthDto.UserVO> listUsers() {
        List<AuthDto.UserVO> result = new ArrayList<>();
        for (SysUserMapper.UserRow row : userMapper.selectUserList()) {
            AuthDto.UserVO vo = new AuthDto.UserVO();
            vo.setId(row.getId());
            vo.setUsername(row.getUsername());
            vo.setRealName(row.getRealName());
            vo.setDeptName(row.getDeptName());
            vo.setStatus(row.getStatus());
            vo.setLastLoginAt(row.getLastLoginAt());
            vo.setCreateTime(row.getCreateTime());
            vo.setRoles(StringUtils.hasText(row.getRoleCodes())
                    ? Arrays.asList(row.getRoleCodes().split(","))
                    : List.of());
            result.add(vo);
        }
        return result;
    }

    /**
     * 新增用户：解密口令 → 校验强度 → SM3 加盐摘要 → 写用户 → 绑角色。
     *
     * <p>两张表的写入放在同一个事务里：只插了 sys_user 却没插 sys_user_role 时，
     * 这个账号能过口令校验却拿不到任何角色，登录响应里 roles 为空，
     * 前端会把它当成「什么都不能看的异常账号」——半条记录比失败更难排查。
     *
     * @param request    新增请求（password 为 SM2 密文）
     * @param operatorId 操作人 id，仅用于审计日志
     */
    @Transactional(rollbackFor = Exception.class)
    public AuthDto.CreateUserResult createUser(AuthDto.CreateUserRequest request, Long operatorId) {
        String username = request.getUsername().trim();

        // 1. 账号唯一：查重口径包含逻辑删除记录，理由见 SysUserMapper.countByUsernameAny
        if (userMapper.countByUsernameAny(username) > 0) {
            throw new BizException(ResultCode.DATA_DUPLICATED, "账号「" + username + "」已存在");
        }

        // 2. 角色：默认 OPERATOR，按编码查库而不是写死 role_id
        String roleCode = StringUtils.hasText(request.getRoleCode())
                ? request.getRoleCode().trim().toUpperCase(Locale.ROOT)
                : DEFAULT_ROLE_CODE;
        SysUserMapper.RoleRow role = userMapper.selectRoleByCode(roleCode);
        if (role == null) {
            throw new BizException(ResultCode.PARAM_INVALID, "角色「" + roleCode + "」不存在");
        }

        // 3. SM2 解密。与登录用同一把私钥，前端必须先调 /auth/public-key 取当前公钥
        String rawPassword;
        try {
            rawPassword = Sm2Util.decrypt(request.getPassword(), sm2KeyPair.privateKey());
        } catch (RuntimeException e) {
            log.warn("新增用户口令解密失败 username={}，可能公钥已轮换", username);
            throw new BizException(ResultCode.SM_DECRYPT_FAILED, "口令解析失败，请刷新页面重试");
        }
        validatePassword(rawPassword);

        // 4. 摘要与盐：与 sql/02-data.sql 种子账号完全同一口径，
        //    否则新账号写进去了却永远登不上
        String salt = Sm3Util.randomSalt();
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setSalt(salt);
        user.setPassword(Sm3Util.hashPassword(rawPassword, salt));
        user.setRealName(request.getRealName().trim());
        user.setDeptName(trimToNull(request.getDeptName()));
        user.setStatus(1);
        user.setFailCount(0);
        user.setDelFlag(0);
        // create_time / update_time 不赋值：MyBatis-Plus 的 NOT_NULL 策略会跳过 null 列，
        // 交给数据库的 DEFAULT CURRENT_TIMESTAMP / ON UPDATE 生效
        userMapper.insert(user);

        // 5. 绑定角色。insert 后 MyBatis-Plus 已回填自增主键
        userMapper.insertUserRole(user.getId(), role.getId());

        if ("ADMIN".equals(roleCode)) {
            log.warn("新增管理员账号 username={} 操作人={}", username, operatorId);
        } else {
            log.info("新增用户 username={} 角色={} 操作人={}", username, roleCode, operatorId);
        }

        return new AuthDto.CreateUserResult(user.getId(), username, user.getRealName(),
                roleCode, role.getRoleName(), parsePermissions(role.getPermissions()));
    }

    /**
     * 口令强度：8~64 位且同时包含字母与数字。
     *
     * <p>放在服务端而不是只靠前端校验——绕过页面直接调接口是常见操作。
     * 不限制特殊字符，避免把「必须含大写 + 符号」这类反人性的规则搬进来。
     * 明文只在内存里短暂存在，不写日志、不回显。
     */
    private void validatePassword(String raw) {
        if (raw == null || raw.length() < MIN_PASSWORD_LENGTH || raw.length() > MAX_PASSWORD_LENGTH) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    "口令长度需为 " + MIN_PASSWORD_LENGTH + "~" + MAX_PASSWORD_LENGTH + " 位");
        }
        boolean hasLetter = raw.chars().anyMatch(Character::isLetter);
        boolean hasDigit = raw.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new BizException(ResultCode.PARAM_INVALID, "口令需同时包含字母和数字");
        }
    }

    /** 解析角色权限 JSON；脏数据不让创建流程失败，最坏是回显一个空列表 */
    private List<String> parsePermissions(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception e) {
            log.warn("角色权限 JSON 解析失败，已忽略：{}", json);
            return List.of();
        }
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }
}
