package com.iot.common.crypto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 国密工具类单元测试。
 *
 * <p>这几个用例是整套安全体系的地基，改动 {@code crypto} 包后必须跑通再提交：
 * 一旦 SM3 的口径变了，库里所有口令立即失效，且现象是「所有人都登不上」。
 *
 * @author iot-platform
 */
@DisplayName("国密工具：SM2 / SM3 / SM4")
class SmCryptoTest {

    /* ==================== SM3 ==================== */

    @Test
    @DisplayName("SM3 与国标测试向量一致")
    void sm3MatchesStandardVector() {
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
                Sm3Util.hashHex("abc"));
    }

    @Test
    @DisplayName("SM3 口令摘要与种子数据口径一致")
    void passwordHashMatchesSeedData() {
        // 与 sql/02-data.sql 中的 admin 行保持一致，改这里等于改数据库
        assertEquals("56d78413bc8d0bb57c766e3c26f7a1648b0a162949598b4514ca8d964ea86e13",
                Sm3Util.hashPassword("admin123", "a1b2c3d4e5f60718"));
    }

    @Test
    @DisplayName("口令校验：正确通过、错误拒绝、加盐生效")
    void passwordVerify() {
        String salt = Sm3Util.randomSalt();
        String stored = Sm3Util.hashPassword("P@ssw0rd", salt);

        assertEquals(16, salt.length());
        assertTrue(Sm3Util.verifyPassword("P@ssw0rd", salt, stored));
        assertFalse(Sm3Util.verifyPassword("P@ssw0rD", salt, stored));
        assertFalse(Sm3Util.verifyPassword("P@ssw0rd", salt, null));

        String anotherSalt = Sm3Util.randomSalt();
        assertNotEquals(Sm3Util.hashPassword("P@ssw0rd", anotherSalt),
                Sm3Util.hashPassword("P@ssw0rd", salt));
    }

    /* ==================== SM4 ==================== */

    @Test
    @DisplayName("SM4 加解密往返（含中文与 JSON）")
    void sm4RoundTrip() {
        byte[] key = Sm4Util.randomKey();
        String plain = "{\"deviceNo\":\"SAE_00676_CH1\",\"pressure\":0.42,\"备注\":\"压力正常\"}";

        assertEquals(plain, Sm4Util.decrypt(Sm4Util.encrypt(plain, key), key));
        assertEquals(plain, Sm4Util.decryptHex(Sm4Util.encryptHex(plain, key), key));
    }

    @Test
    @DisplayName("SM4 随机 IV：同明文两次密文不同，但都能解开")
    void sm4RandomIv() {
        byte[] key = Sm4Util.randomKey();
        String plain = "same-plain-text";

        String c1 = Sm4Util.encrypt(plain, key);
        String c2 = Sm4Util.encrypt(plain, key);

        assertNotEquals(c1, c2, "随机 IV 失效会导致相同明文产生相同密文");
        assertEquals(plain, Sm4Util.decrypt(c1, key));
        assertEquals(plain, Sm4Util.decrypt(c2, key));
    }

    @Test
    @DisplayName("SM4 错误密钥与密文篡改都抛出异常")
    void sm4RejectsBadInput() {
        byte[] key = Sm4Util.randomKey();
        String cipher = Sm4Util.encrypt("sensitive-data", key);

        assertThrows(IllegalArgumentException.class,
                () -> Sm4Util.decrypt(cipher, Sm4Util.randomKey()));

        byte[] raw = Base64.getDecoder().decode(cipher);
        raw[raw.length - 1] ^= 0x01;
        String tampered = Base64.getEncoder().encodeToString(raw);
        assertThrows(IllegalArgumentException.class, () -> Sm4Util.decrypt(tampered, key));
    }

    /* ==================== SM2 ==================== */

    @Test
    @DisplayName("SM2 密钥对格式：私钥 64 位、公钥 130 位且 04 开头")
    void sm2KeyPairFormat() {
        Sm2Util.KeyPairHex kp = Sm2Util.generateKeyPair();

        assertEquals(64, kp.privateKey().length());
        assertEquals(130, kp.publicKey().length());
        assertTrue(kp.publicKey().startsWith("04"));
        assertEquals(kp.publicKey(), Sm2Util.publicKeyFromPrivate(kp.privateKey()));
    }

    @Test
    @DisplayName("SM2 加解密往返，密文 C1C3C2 顺序")
    void sm2EncryptDecrypt() {
        Sm2Util.KeyPairHex kp = Sm2Util.generateKeyPair();
        String plain = "admin123|1764489600000|nonce-8f3a";

        String cipher = Sm2Util.encrypt(plain, kp.publicKey());

        assertTrue(cipher.startsWith("04"));
        assertEquals(plain, Sm2Util.decrypt(cipher, kp.privateKey()));

        Sm2Util.KeyPairHex other = Sm2Util.generateKeyPair();
        assertThrows(IllegalArgumentException.class,
                () -> Sm2Util.decrypt(cipher, other.privateKey()));
    }

    @Test
    @DisplayName("SM2 签名验签：R||S 定长，改数据 / 改签名 / 换公钥都失败")
    void sm2SignVerify() {
        Sm2Util.KeyPairHex kp = Sm2Util.generateKeyPair();
        String data = "deviceNo=SAE_00676_CH1&ts=1764489600000";

        String signature = Sm2Util.sign(data, kp.privateKey());

        assertEquals(128, signature.length());
        assertTrue(Sm2Util.verify(data, signature, kp.publicKey()));
        assertFalse(Sm2Util.verify(data + "&x=1", signature, kp.publicKey()));
        assertFalse(Sm2Util.verify(data, tamper(signature), kp.publicKey()));
        assertFalse(Sm2Util.verify(data, signature, Sm2Util.generateKeyPair().publicKey()));
        assertFalse(Sm2Util.verify(data, "not-a-signature", kp.publicKey()));
    }

    @Test
    @DisplayName("SM2 签名使用随机数，两次结果不同")
    void sm2SignatureIsRandomized() {
        Sm2Util.KeyPairHex kp = Sm2Util.generateKeyPair();
        String data = "same-data";

        assertNotEquals(Sm2Util.sign(data, kp.privateKey()), Sm2Util.sign(data, kp.privateKey()));
    }

    private static String tamper(String signature) {
        char last = signature.charAt(signature.length() - 1);
        return signature.substring(0, signature.length() - 1) + (last == '0' ? '1' : '0');
    }
}
