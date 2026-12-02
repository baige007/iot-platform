package com.iot.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iot.common.constant.RedisKeys;
import com.iot.auth.dto.AuthDto;
import com.iot.auth.entity.SysUser;
import com.iot.auth.mapper.SysUserMapper;
import com.iot.common.api.ResultCode;
import com.iot.common.crypto.Sm2Util;
import com.iot.common.crypto.Sm3Util;
import com.iot.common.exception.BizException;
import com.iot.common.security.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 登录核心逻辑。
 *
 * <p>整条链路串起来看就是国密在本系统最典型的一次应用：
 * <pre>
 *   前端：SM2 公钥加密口令  ──►  服务端：SM2 私钥解密
 *                                     │
 *                                     ▼
 *                           SM3(明文+盐) 与库中摘要比对
 *                                     │
 *                                     ▼
 *                          签发 JWT，jti 写入 Redis 白名单
 * </pre>
 *
 * <p>几个刻意的处理：
 * <ul>
 *   <li><b>不区分「用户不存在」与「口令错误」</b>：都返回「用户名或口令错误」。
 *       如果分开提示，攻击者可以用它枚举系统里有哪些账号。</li>
 *   <li><b>失败计数写库而不是写 Redis</b>：Redis 重启/被清空会让人瞬间获得无限次重试机会，
 *       暴力破解防线不能建立在缓存上。</li>
 *   <li><b>登录成功清空失败计数</b>：否则偶尔敲错几次的合法用户会被慢慢推向锁定。</li>
 * </ul>
 *
 * @author iot-platform
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 连续失败多少次锁定 */
    private static final int MAX_FAIL_COUNT = 5;

    /** 锁定时长（分钟） */
    private static final int LOCK_MINUTES = 15;

    private final SysUserMapper userMapper;

    private final StringRedisTemplate redis;

    private final CaptchaService captchaService;

    private final Sm2Util.KeyPairHex sm2KeyPair;

    private final JwtUtil jwtUtil;

    private final ObjectMapper objectMapper;

    public AuthService(SysUserMapper userMapper,
                       StringRedisTemplate redis,
                       CaptchaService captchaService,
                       Sm2Util.KeyPairHex sm2KeyPair,
                       JwtUtil jwtUtil,
                       ObjectMapper objectMapper) {
        this.userMapper = userMapper;
        this.redis = redis;
        this.captchaService = captchaService;
        this.sm2KeyPair = sm2KeyPair;
        this.jwtUtil = jwtUtil;
        this.objectMapper = objectMapper;
    }

    /**
     * 登录。
     *
     * <p><b>这里刻意不加 {@code @Transactional}</b>，原因很关键：
     * 登录失败时会抛业务异常，如果整个方法在一个事务里，
     * 「失败次数 +1」这条 UPDATE 会被一起回滚，暴力破解防护直接失效——
     * 每次失败都干干净净地回滚，攻击者可以无限尝试。
     * 这两条写操作各自是单行 UPDATE，本身即为原子，不需要再加事务包裹。
     *
     * <p>若将来登录链路里出现「多表写入必须整体成功」的需求，
     * 正确做法是把「累加失败次数」抽到另一个 Bean 上并标注
     * {@code @Transactional(propagation = REQUIRES_NEW)}，而不是给整个方法加事务。
     *
     * @param request 含用户名、SM2 密文口令、滑块 ticket
     * @return token 与用户信息
     */
    public AuthDto.LoginResponse login(AuthDto.LoginRequest request) {
        // 1. 滑块凭据一次性消费。放在最前面，避免任何无效请求消耗后面的 CPU（SM2 解密不便宜）
        if (!captchaService.consumeTicket(request.getCaptchaTicket())) {
            throw new BizException(ResultCode.CAPTCHA_INVALID, "滑块验证已失效，请重新验证");
        }

        // 2. SM2 解密口令。解密失败说明密文被篡改或公钥已轮换
        String rawPassword;
        try {
            rawPassword = Sm2Util.decrypt(request.getPassword(), sm2KeyPair.privateKey());
        } catch (RuntimeException e) {
            log.warn("口令解密失败，可能公钥已轮换或密文被篡改，username={}", request.getUsername());
            throw new BizException(ResultCode.SM_DECRYPT_FAILED, "登录信息解析失败，请刷新页面重试");
        }

        // 3. 查用户（逻辑删除已由 MyBatis-Plus 自动过滤）
        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, request.getUsername())
                .last("LIMIT 1"));

        // 4. 统一错误文案，不暴露账号是否存在
        if (user == null) {
            log.warn("登录失败：账号不存在 username={}", request.getUsername());
            throw new BizException(ResultCode.LOGIN_FAILED);
        }

        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(ResultCode.ACCOUNT_DISABLED);
        }

        if (user.getLockUntil() != null && user.getLockUntil().isAfter(LocalDateTime.now())) {
            throw new BizException(ResultCode.ACCOUNT_LOCKED,
                    "账号已锁定，请于 " + user.getLockUntil().withNano(0) + " 后重试");
        }

        // 5. SM3 校验
        if (!Sm3Util.verifyPassword(rawPassword, user.getSalt(), user.getPassword())) {
            onLoginFailed(user);
            throw new BizException(ResultCode.LOGIN_FAILED);
        }

        // 6. 校验通过：清失败计数、解除锁定、记录登录时间
        //    必须用 UpdateWrapper 显式 set，不能 new 一个实体设 null 后 updateById：
        //    MyBatis-Plus 默认的字段策略是 NOT_NULL，null 字段会被直接忽略，
        //    结果就是 lock_until 永远清不掉，账号在库里一直挂着上一次的锁定时间。
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getFailCount, 0)
                .set(SysUser::getLockUntil, null)
                .set(SysUser::getLastLoginAt, LocalDateTime.now()));

        // 7. 先算角色与权限，再签发 token：角色要作为 claims 写进 token，
        //    这样网关转发请求时能直接带上角色，下游不必为每次请求回查权限表
        List<String> roles = new ArrayList<>();
        Set<String> permissions = new LinkedHashSet<>();
        for (SysUserMapper.RolePermission rp : userMapper.selectRolePermissions(user.getId())) {
            roles.add(rp.getRoleCode());
            permissions.addAll(parsePermissions(rp.getPermissions()));
        }

        // 8. 签发 token 并写入白名单
        JwtUtil.IssuedToken issued = jwtUtil.issue(user.getId(), user.getUsername(), roles);
        redis.opsForValue().set(RedisKeys.token(issued.jti()), String.valueOf(user.getId()),
                issued.expiresIn(), TimeUnit.SECONDS);

        // 9. 组装响应
        AuthDto.LoginResponse resp = new AuthDto.LoginResponse();
        resp.setToken(issued.token());
        resp.setExpiresIn(issued.expiresIn());
        resp.setUserId(user.getId());
        resp.setUsername(user.getUsername());
        resp.setRealName(user.getRealName());
        resp.setDeptName(user.getDeptName());
        resp.setAvatar(user.getAvatar());
        resp.setRoles(roles);
        resp.setPermissions(new ArrayList<>(permissions));

        log.info("登录成功 username={} userId={} jti={}", user.getUsername(), user.getId(), issued.jti());
        return resp;
    }

    /**
     * 查询当前登录用户的完整信息。
     *
     * <p>用途：前端刷新页面后 token 还在 localStorage 里，但内存中的用户信息丢了，
     * 需要凭 token 恢复会话（否则用户一刷新就要重新登录，体验很差）。
     *
     * <p>这里刻意<b>回查数据库</b>而不是只信 token 里的 claims：
     * token 里的 realName、角色都是签发那一刻的快照，管理员改了名字或撤了角色，
     * token 没到期前仍然是旧值。回查一次保证前端看到的是当前真实状态。
     * 代价是每个用户每次刷新页面多一条 SQL，量级可忽略。
     *
     * @param userId 网关从 token 解析后通过请求头传来的用户主键
     * @return 用户信息（不含 token）
     */
    public AuthDto.UserProfile currentUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            // 用户被删除后，旧 token 在有效期内仍能过网关，这里兜住
            throw new BizException(ResultCode.TOKEN_INVALID, "账号不存在或已被删除");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(ResultCode.ACCOUNT_DISABLED);
        }

        List<String> roles = new ArrayList<>();
        Set<String> permissions = new LinkedHashSet<>();
        for (SysUserMapper.RolePermission rp : userMapper.selectRolePermissions(userId)) {
            roles.add(rp.getRoleCode());
            permissions.addAll(parsePermissions(rp.getPermissions()));
        }
        return new AuthDto.UserProfile(user.getId(), user.getUsername(), user.getRealName(),
                user.getDeptName(), user.getAvatar(), roles, new ArrayList<>(permissions));
    }

    /**
     * 退出登录：删掉 jti 白名单记录，token 立即失效。
     *
     * @param jti JWT ID
     */
    public void logout(String jti) {
        if (jti != null && !jti.isBlank()) {
            redis.delete(RedisKeys.token(jti));
        }
    }

    /**
     * 累加失败次数，达到阈值则锁定。
     */
    private void onLoginFailed(SysUser user) {
        int failCount = (user.getFailCount() == null ? 0 : user.getFailCount()) + 1;

        if (failCount >= MAX_FAIL_COUNT) {
            userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getFailCount, 0)
                    .set(SysUser::getLockUntil, LocalDateTime.now().plusMinutes(LOCK_MINUTES)));
            log.warn("账号 {} 连续失败 {} 次，锁定 {} 分钟", user.getUsername(), failCount, LOCK_MINUTES);
        } else {
            userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getFailCount, failCount));
            log.warn("账号 {} 口令错误，累计失败 {}/{}", user.getUsername(), failCount, MAX_FAIL_COUNT);
        }
    }

    /**
     * 解析角色里的权限 JSON 数组。
     *
     * <p>解析失败不抛异常：一条脏数据不应该让整个登录流程挂掉，
     * 最坏情况是这个角色暂时没有任何权限，日志里有记录可查。
     */
    private List<String> parsePermissions(String json) {
        if (json == null || json.isBlank()) {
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
}
