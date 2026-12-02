package com.iot.common.crypto;

import org.bouncycastle.crypto.digests.SM3Digest;
import org.bouncycastle.util.encoders.Hex;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * 国密 SM3 摘要工具。
 *
 * <p>SM3 是密码杂凑算法，输出 256 bit（32 字节 / 64 位十六进制），作用等同于 SHA-256。
 * 在本系统中的三个落点：
 * <ol>
 *   <li>用户口令存储：{@code SM3(明文 + 盐)}，盐随用户随机生成，防彩虹表；</li>
 *   <li>设备报文完整性校验：设备端对报文体算 SM3，随报文上报，服务端重算比对；</li>
 *   <li>接口防篡改签名：{@code SM3(参数排序拼接 + 时间戳 + 密钥)}。</li>
 * </ol>
 *
 * <p>实现说明：直接使用 BouncyCastle 的 {@link SM3Digest} 轻量接口，
 * 不依赖 JCE Provider 注册，避免不同容器 / JDK 下 provider 顺序差异导致的行为不一致。
 *
 * <p>注意：SM3 是<b>单向</b>摘要，不能用于需要还原明文的场景（那是 SM4 的职责）。
 *
 * @author iot-platform
 */
public final class Sm3Util {

    /** 盐字符集：十六进制，与 sys_user.salt 的 CHAR(16) 长度一致 */
    private static final char[] SALT_CHARS = "0123456789abcdef".toCharArray();

    /** 盐长度，对应 sys_user.salt 字段 */
    public static final int SALT_LENGTH = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    private Sm3Util() {
        throw new UnsupportedOperationException("工具类不允许实例化");
    }

    /**
     * 计算 SM3 摘要。
     *
     * @param data 原始字节
     * @return 32 字节摘要
     */
    public static byte[] hash(byte[] data) {
        if (data == null) {
            throw new IllegalArgumentException("SM3 输入不能为 null");
        }
        SM3Digest digest = new SM3Digest();
        digest.update(data, 0, data.length);
        byte[] out = new byte[digest.getDigestSize()];
        digest.doFinal(out, 0);
        return out;
    }

    /**
     * 计算 SM3 摘要并转小写十六进制。
     *
     * @param text UTF-8 文本
     * @return 64 位十六进制字符串
     */
    public static String hashHex(String text) {
        if (text == null) {
            throw new IllegalArgumentException("SM3 输入不能为 null");
        }
        return Hex.toHexString(hash(text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * 生成随机盐。
     *
     * @return 16 位十六进制字符串
     */
    public static String randomSalt() {
        char[] salt = new char[SALT_LENGTH];
        for (int i = 0; i < SALT_LENGTH; i++) {
            salt[i] = SALT_CHARS[RANDOM.nextInt(SALT_CHARS.length)];
        }
        return new String(salt);
    }

    /**
     * 计算口令摘要：{@code SM3(明文 + 盐)}。
     *
     * <p>与 sql/02-data.sql 中种子数据的口径完全一致，认证服务必须调用本方法，
     * 不要在别处手写拼接逻辑，否则种子账号会登录失败。
     *
     * @param rawPassword 明文口令
     * @param salt        用户盐
     * @return 64 位十六进制摘要
     */
    public static String hashPassword(String rawPassword, String salt) {
        if (rawPassword == null || salt == null) {
            throw new IllegalArgumentException("口令与盐都不能为 null");
        }
        return hashHex(rawPassword + salt);
    }

    /**
     * 校验口令。使用常量时间比较，避免通过响应时间侧信道猜解。
     *
     * @param rawPassword 用户输入的明文口令
     * @param salt        数据库中的盐
     * @param storedHex   数据库中的摘要
     * @return 是否匹配
     */
    public static boolean verifyPassword(String rawPassword, String salt, String storedHex) {
        if (rawPassword == null || salt == null || storedHex == null) {
            return false;
        }
        return constantTimeEquals(hashPassword(rawPassword, salt), storedHex);
    }

    /**
     * 常量时间字符串比较。
     *
     * <p>普通的 {@code equals} 在首个不同字符处即返回，理论上可被计时攻击利用；
     * 摘要比对属于安全敏感操作，统一走 MessageDigest.isEqual。
     */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8));
    }
}
