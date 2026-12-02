package com.iot.common.constant;

/**
 * Redis key 命名规范。
 *
 * <p>统一格式：{@code iot:{模块}:{用途}:{标识}}，用冒号分层。
 * 好处是 {@code SCAN iot:auth:*} 能一次清出某个模块的全部缓存，
 * {@code DBSIZE} 也便于观察各模块占用，不会互相污染。
 *
 * <p>不要用短名（如 {@code token:xxx}），微服务一多必然撞车。
 *
 * <h3>为什么放在 common 而不是各自服务里</h3>
 * 认证服务用 {@link #token(String)} <b>写</b>白名单，网关用同一个方法 <b>读</b>白名单。
 * 如果两个模块各写一份字符串拼接，某天有人在其中一边把前缀从 {@code iot:auth:token:}
 * 改成 {@code iot:token:}，表现就是「登录能成功、下一秒所有接口都 401」，
 * 而且日志里看不出任何异常——这类问题排查成本极高。共享一份常量即可根除。
 *
 * @author iot-platform
 */
public final class RedisKeys {

    /** 前缀，集中管理便于换命名空间 */
    private static final String PREFIX = "iot:";

    private RedisKeys() {
    }

    /**
     * 滑块验证码的正确答案（缺口 x 坐标）。
     *
     * @param captchaId 验证码 id
     */
    public static String captcha(String captchaId) {
        return PREFIX + "auth:captcha:" + captchaId;
    }

    /**
     * 滑块通过后发放的一次性凭据。
     *
     * @param ticket 凭据
     */
    public static String captchaTicket(String ticket) {
        return PREFIX + "auth:ticket:" + ticket;
    }

    /**
     * 登录令牌白名单。value 存 userId，便于按用户批量踢下线。
     *
     * @param jti JWT ID
     */
    public static String token(String jti) {
        return PREFIX + "auth:token:" + jti;
    }

    /**
     * 用户维度的令牌索引，用于「把这人的所有会话踢掉」。
     *
     * @param userId 用户主键
     */
    public static String userTokens(Long userId) {
        return PREFIX + "auth:user-token:" + userId;
    }

    /**
     * 设备在线状态，由接入服务在收到心跳时写入，供设备地图与概览统计读取。
     *
     * @param deviceId 设备主键
     */
    public static String deviceOnline(Long deviceId) {
        return PREFIX + "device:online:" + deviceId;
    }

    /**
     * 设备最近一次上报的指标快照（JSON），设备列表与地图气泡直接读它，避免回查时序表。
     *
     * @param deviceId 设备主键
     */
    public static String deviceSnapshot(Long deviceId) {
        return PREFIX + "device:snapshot:" + deviceId;
    }

    /**
     * 设备首页统计卡缓存。
     *
     * <p>8 个聚合值要扫全表，而概览页每次进入、每次刷新都会请求一次；
     * 30 秒的短 TTL 能把重复查询挡掉，又不会让数据看起来「不刷新」。
     * 任何写操作（增删改、替换）都要主动删掉这个 key，否则用户改完设备看不到数字变化。
     */
    public static String deviceStats() {
        return PREFIX + "device:stats";
    }

    /**
     * 规则「持续超阈值」的起始时间（epoch 秒）。
     *
     * <p>规则的 {@code duration_seconds} 要求「连续超阈值 N 秒才告警」。
     * 第一次越界时记下时间，之后每次上报比对；值回到正常区间就删掉。
     * 这个状态必须放在共享存储而不是服务内存里——接入服务多实例部署时，
     * 两条消息可能落在不同实例上，内存态会导致「永远凑不满时长」。
     *
     * @param deviceId 设备主键
     * @param ruleId   规则主键
     */
    public static String alarmBreach(Long deviceId, Long ruleId) {
        return PREFIX + "alarm:breach:" + deviceId + ":" + ruleId;
    }

    /**
     * 告警静默期。存在即表示「这条规则在这台设备上刚报过，先别重复报」。
     *
     * <p>用 TTL 实现而不是记时间戳再比较：过期由 Redis 负责，
     * 服务重启、多实例都不受影响，也不会留下一堆要清理的僵尸 key。
     *
     * @param deviceId 设备主键
     * @param ruleId   规则主键
     */
    public static String alarmSilence(Long deviceId, Long ruleId) {
        return PREFIX + "alarm:silence:" + deviceId + ":" + ruleId;
    }
}
