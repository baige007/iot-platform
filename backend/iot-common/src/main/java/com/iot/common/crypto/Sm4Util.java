package com.iot.common.crypto;

import org.bouncycastle.crypto.BufferedBlockCipher;
import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.SM4Engine;
import org.bouncycastle.crypto.modes.CBCBlockCipher;
import org.bouncycastle.crypto.paddings.PKCS7Padding;
import org.bouncycastle.crypto.paddings.PaddedBufferedBlockCipher;
import org.bouncycastle.crypto.params.KeyParameter;
import org.bouncycastle.crypto.params.ParametersWithIV;
import org.bouncycastle.util.encoders.Hex;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * 国密 SM4 对称加密工具。
 *
 * <p>SM4 是分组密码，分组长度与密钥长度均为 128 bit（16 字节），作用等同于 AES-128。
 * 在本系统中的落点：
 * <ol>
 *   <li>设备遥测报文载荷加密：设备用会话密钥 SM4 加密 JSON 报文，服务端解包；</li>
 *   <li>敏感字段落库加密：手机号（sys_user.phone）、设备密钥（dev_device.secret_key）；</li>
 *   <li>配置文件中的数据库口令等敏感项。</li>
 * </ol>
 *
 * <h3>为什么用 CBC 而不是 ECB</h3>
 * ECB 对相同明文块产生相同密文块，会泄露数据模式（经典例子：加密图片后仍能看出轮廓）。
 * 本实现统一采用 <b>CBC + 随机 IV + PKCS7 填充</b>，并把 IV 明文拼接在密文头部，
 * 解密时自动切出，调用方不需要自己管 IV。
 *
 * <h3>密文格式</h3>
 * {@code Base64( IV[16字节] || CipherText )}。跨语言对接（前端 sm-crypto、设备端 C 实现）
 * 必须遵守这个格式，否则解不出来。
 *
 * @author iot-platform
 */
public final class Sm4Util {

    /** 密钥长度（字节），SM4 只支持 128 bit 密钥 */
    public static final int KEY_LENGTH = 16;

    /** IV 长度（字节），等于分组长度 */
    public static final int IV_LENGTH = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    private Sm4Util() {
        throw new UnsupportedOperationException("工具类不允许实例化");
    }

    /**
     * 生成随机 SM4 密钥。
     *
     * @return 16 字节密钥
     */
    public static byte[] randomKey() {
        byte[] key = new byte[KEY_LENGTH];
        RANDOM.nextBytes(key);
        return key;
    }

    /**
     * 生成随机 SM4 密钥，十六进制表示（便于放配置中心）。
     *
     * @return 32 位十六进制字符串
     */
    public static String randomKeyHex() {
        return Hex.toHexString(randomKey());
    }

    /**
     * 把 32 位十六进制串还原为 16 字节密钥。
     *
     * @param keyHex 32 位十六进制
     * @return 16 字节密钥
     */
    public static byte[] keyFromHex(String keyHex) {
        if (keyHex == null || keyHex.length() != KEY_LENGTH * 2) {
            throw new IllegalArgumentException("SM4 密钥必须是 32 位十六进制（16 字节）");
        }
        byte[] key = Hex.decode(keyHex);
        if (key.length != KEY_LENGTH) {
            throw new IllegalArgumentException("SM4 密钥长度必须为 16 字节");
        }
        return key;
    }

    /**
     * 加密并返回 Base64 文本：{@code Base64(IV || Cipher)}。
     *
     * @param plainText 明文，UTF-8
     * @param key       16 字节密钥
     * @return Base64 密文
     */
    public static String encrypt(String plainText, byte[] key) {
        if (plainText == null) {
            throw new IllegalArgumentException("SM4 明文不能为 null");
        }
        checkKey(key);
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        byte[] cipherBytes = doCipher(true, plainText.getBytes(StandardCharsets.UTF_8), key, iv);

        byte[] out = new byte[IV_LENGTH + cipherBytes.length];
        System.arraycopy(iv, 0, out, 0, IV_LENGTH);
        System.arraycopy(cipherBytes, 0, out, IV_LENGTH, cipherBytes.length);
        return Base64.getEncoder().encodeToString(out);
    }

    /**
     * 解密 Base64 密文：{@code Base64(IV || Cipher)}。
     *
     * @param cipherBase64 Base64 密文
     * @param key          16 字节密钥
     * @return 明文
     */
    public static String decrypt(String cipherBase64, byte[] key) {
        if (cipherBase64 == null || cipherBase64.isEmpty()) {
            throw new IllegalArgumentException("SM4 密文不能为空");
        }
        checkKey(key);
        byte[] all;
        try {
            all = Base64.getDecoder().decode(cipherBase64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("SM4 密文不是合法的 Base64", e);
        }
        if (all.length <= IV_LENGTH) {
            throw new IllegalArgumentException("SM4 密文长度不足，缺少 IV");
        }
        byte[] iv = Arrays.copyOfRange(all, 0, IV_LENGTH);
        byte[] cipherBytes = Arrays.copyOfRange(all, IV_LENGTH, all.length);
        byte[] plain = doCipher(false, cipherBytes, key, iv);
        return new String(plain, StandardCharsets.UTF_8);
    }

    /**
     * 加密为十六进制文本（设备端协议常用十六进制而非 Base64）。
     *
     * @param plainText 明文
     * @param key       16 字节密钥
     * @return 十六进制密文
     */
    public static String encryptHex(String plainText, byte[] key) {
        byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        byte[] cipherBytes = doCipher(true, plainText.getBytes(StandardCharsets.UTF_8), key, iv);
        byte[] out = new byte[IV_LENGTH + cipherBytes.length];
        System.arraycopy(iv, 0, out, 0, IV_LENGTH);
        System.arraycopy(cipherBytes, 0, out, IV_LENGTH, cipherBytes.length);
        return Hex.toHexString(out);
    }

    /**
     * 解密十六进制密文。
     *
     * @param cipherHex 十六进制密文
     * @param key       16 字节密钥
     * @return 明文
     */
    public static String decryptHex(String cipherHex, byte[] key) {
        if (cipherHex == null || cipherHex.isEmpty()) {
            throw new IllegalArgumentException("SM4 密文不能为空");
        }
        checkKey(key);
        byte[] all = Hex.decode(cipherHex);
        if (all.length <= IV_LENGTH) {
            throw new IllegalArgumentException("SM4 密文长度不足，缺少 IV");
        }
        byte[] iv = Arrays.copyOfRange(all, 0, IV_LENGTH);
        byte[] cipherBytes = Arrays.copyOfRange(all, IV_LENGTH, all.length);
        return new String(doCipher(false, cipherBytes, key, iv), StandardCharsets.UTF_8);
    }

    /**
     * 执行 CBC 加解密。
     *
     * @param forEncryption true 加密 / false 解密
     * @param input         输入字节
     * @param key           密钥
     * @param iv            初始向量
     * @return 输出字节
     */
    private static byte[] doCipher(boolean forEncryption, byte[] input, byte[] key, byte[] iv) {
        BufferedBlockCipher cipher = new PaddedBufferedBlockCipher(
                CBCBlockCipher.newInstance(new SM4Engine()), new PKCS7Padding());
        cipher.init(forEncryption, new ParametersWithIV(new KeyParameter(key), iv));
        byte[] buffer = new byte[cipher.getOutputSize(input.length)];
        try {
            int len = cipher.processBytes(input, 0, input.length, buffer, 0);
            len += cipher.doFinal(buffer, len);
            return Arrays.copyOf(buffer, len);
        } catch (InvalidCipherTextException e) {
            // 密钥错误或密文被篡改时，PKCS7 去填充会失败
            throw new IllegalArgumentException("SM4 解密失败：密钥不匹配或密文已损坏", e);
        }
    }

    private static void checkKey(byte[] key) {
        if (key == null || key.length != KEY_LENGTH) {
            throw new IllegalArgumentException("SM4 密钥长度必须为 16 字节");
        }
    }
}
