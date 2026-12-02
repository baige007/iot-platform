package com.iot.common.crypto;

import org.bouncycastle.asn1.gm.GMNamedCurves;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.SM2Engine;
import org.bouncycastle.crypto.generators.ECKeyPairGenerator;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECKeyGenerationParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithID;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.signers.PlainDSAEncoding;
import org.bouncycastle.crypto.signers.SM2Signer;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.util.encoders.Hex;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * 国密 SM2 非对称算法工具（加解密 + 签名验签）。
 *
 * <p>SM2 基于椭圆曲线（推荐曲线 sm2p256v1），作用等同于 ECDSA / ECIES。
 * 在本系统中的落点：
 * <ol>
 *   <li><b>登录链路</b>：前端用服务端公钥加密口令与随机数，服务端私钥解密，避免口令明文过网；</li>
 *   <li><b>会话密钥协商</b>：登录成功后下发用 SM2 加密的 SM4 会话密钥，后续报文走 SM4；</li>
 *   <li><b>设备一机一密</b>：每台设备烧录独立密钥对，设备用私钥对上报报文签名，服务端用其公钥验签；</li>
 *   <li><b>关键操作签名</b>：设备删除、批量操作等敏感动作附带签名，防抵赖。</li>
 * </ol>
 *
 * <h3>两个必须记住的对接坑</h3>
 * <ol>
 *   <li><b>密文顺序必须是 C1C3C2</b>。BouncyCastle 的 {@link SM2Engine} 默认是 C1C2C3，
 *       而前端 sm-crypto、国密标准 GM/T 0009 普遍使用 C1C3C2。这里显式指定，
 *       否则前后端互解必失败，且报错信息极其误导（提示"密文损坏"）。</li>
 *   <li><b>签名格式是 R||S 定长 64 字节</b>（128 位十六进制），不是 DER。
 *       sm-crypto 的 {@code doSignature} 默认输出就是这个格式。这里用
 *       {@link PlainDSAEncoding} 显式指定，不要用默认的 DER 编码。</li>
 * </ol>
 *
 * <h3>密钥表示</h3>
 * 私钥：32 字节，64 位十六进制。<br>
 * 公钥：非压缩点 65 字节，130 位十六进制，以 {@code 04} 开头（04 || X || Y）。
 *
 * <p>实现说明：使用 BouncyCastle 轻量接口而非 JCE Provider，理由是
 * SM2 在 JCE 下需要拼装 EC 参数、KeyFactory 与 Signature，各 JDK 版本行为差异大；
 * 轻量接口只有一条确定的代码路径，便于单元测试与排障。
 *
 * @author iot-platform
 */
public final class Sm2Util {

    /** SM2 推荐曲线参数（sm2p256v1），全局复用，避免每次重复解析 OID */
    private static final X9ECParameters X9 = GMNamedCurves.getByName("sm2p256v1");
    private static final ECDomainParameters DOMAIN =
            new ECDomainParameters(X9.getCurve(), X9.getG(), X9.getN(), X9.getH());

    /** SM2 签名默认用户标识，前端 sm-crypto 与服务端必须使用同一个值 */
    private static final byte[] DEFAULT_USER_ID =
            "1234567812345678".getBytes(StandardCharsets.UTF_8);

    private static final SecureRandom RANDOM = new SecureRandom();

    private Sm2Util() {
        throw new UnsupportedOperationException("工具类不允许实例化");
    }

    /**
     * SM2 密钥对（十六进制表示）。
     *
     * @param privateKey 64 位十六进制私钥
     * @param publicKey  130 位十六进制公钥，04 开头
     */
    public record KeyPairHex(String privateKey, String publicKey) {
    }

    /**
     * 生成 SM2 密钥对。
     *
     * @return 十六进制密钥对
     */
    public static KeyPairHex generateKeyPair() {
        ECKeyPairGenerator generator = new ECKeyPairGenerator();
        generator.init(new ECKeyGenerationParameters(DOMAIN, RANDOM));
        AsymmetricCipherKeyPair pair = generator.generateKeyPair();
        ECPrivateKeyParameters priv = (ECPrivateKeyParameters) pair.getPrivate();
        ECPublicKeyParameters pub = (ECPublicKeyParameters) pair.getPublic();
        return new KeyPairHex(
                padLeft(priv.getD()),
                Hex.toHexString(pub.getQ().getEncoded(false)));
    }

    /**
     * 加密：公钥加密，密文为 C1C3C2 顺序的十六进制。
     *
     * @param plainText 明文
     * @param publicKeyHex 130 位十六进制公钥
     * @return 十六进制密文（04 || X || Y || C3 || C2）
     */
    public static String encrypt(String plainText, String publicKeyHex) {
        if (plainText == null) {
            throw new IllegalArgumentException("SM2 明文不能为 null");
        }
        ECPublicKeyParameters pub = toPublicKey(publicKeyHex);
        SM2Engine engine = new SM2Engine(SM2Engine.Mode.C1C3C2);
        engine.init(true, new ParametersWithRandom(pub, RANDOM));
        byte[] plain = plainText.getBytes(StandardCharsets.UTF_8);
        try {
            return Hex.toHexString(engine.processBlock(plain, 0, plain.length));
        } catch (InvalidCipherTextException e) {
            throw new IllegalStateException("SM2 加密失败", e);
        }
    }

    /**
     * 解密：私钥解密 C1C3C2 顺序的十六进制密文。
     *
     * <h3>关于 C1 的 04 前缀（踩过的坑，务必看）</h3>
     * 标准格式是 {@code 04 || X || Y || C3 || C2}，但前端 sm-crypto 的
     * {@code doEncrypt} 输出的 C1 <b>不含 04 前缀</b>，直接送来会比标准少 2 个十六进制字符
     * （8 字节口令：标准 210 位，sm-crypto 208 位）。
     * BouncyCastle 会报 {@code Invalid point encoding 0xf4} 这类看不懂的错误，
     * 而 {@code 0xf4} 其实是 X 坐标的首字节——它把 X 当成了点编码标志。
     *
     * <p>处理方式：先按标准格式解；失败则补上 04 再试一次。
     * 之所以敢「猜」，是因为 SM2 解密最后会用 C3 做 SM3 摘要校验，
     * 补错前缀必然校验不过，不存在「解出错误明文却不报错」的可能。
     * 前端 {@code utils/sm2.js} 已统一补齐 04，这里的兜底是给第三方/设备端留的余量。
     *
     * @param cipherHex 十六进制密文
     * @param privateKeyHex 64 位十六进制私钥
     * @return 明文
     */
    public static String decrypt(String cipherHex, String privateKeyHex) {
        if (cipherHex == null || cipherHex.isEmpty()) {
            throw new IllegalArgumentException("SM2 密文不能为空");
        }
        ECPrivateKeyParameters priv = toPrivateKey(privateKeyHex);
        byte[] cipher = Hex.decode(cipherHex);
        try {
            return decryptBlock(cipher, priv);
        } catch (RuntimeException first) {
            // 两个必须记住的细节：
            // 1) 缺 04 前缀时 BouncyCastle 抛的是 IllegalArgumentException（decodePoint 阶段就失败），
            //    不是 InvalidCipherTextException，所以这里 catch RuntimeException；
            // 2) 不能「看首字节是不是合法点编码」来决定补不补：C1 的 X 坐标首字节
            //    恰好是 0x02 / 0x03 的概率约 1.2%，此时会被误判成合法的压缩点编码而跳过兜底，
            //    实测就撞上过一次（报 "Incorrect length for compressed encoding"）。
            //    因此无条件补一次 04 重试；错补必然过不了 C3 摘要校验，不存在解出错误明文的风险。
            if (cipher.length >= 96) {
                byte[] withPrefix = new byte[cipher.length + 1];
                withPrefix[0] = 0x04;
                System.arraycopy(cipher, 0, withPrefix, 1, cipher.length);
                try {
                    return decryptBlock(withPrefix, priv);
                } catch (RuntimeException ignored) {
                    // 补了 04 还是解不开，说明确实是密文或私钥的问题
                }
            }
            throw new IllegalArgumentException("SM2 解密失败：私钥不匹配或密文已损坏", first);
        }
    }

    private static String decryptBlock(byte[] cipher, ECPrivateKeyParameters priv) {
        SM2Engine engine = new SM2Engine(SM2Engine.Mode.C1C3C2);
        engine.init(false, priv);
        try {
            return new String(engine.processBlock(cipher, 0, cipher.length), StandardCharsets.UTF_8);
        } catch (InvalidCipherTextException e) {
            throw new IllegalArgumentException("SM2 密文校验未通过", e);
        }
    }

    /**
     * 签名，输出 R||S 定长 128 位十六进制，可直接与前端 sm-crypto 对接。
     *
     * @param data          待签数据（UTF-8）
     * @param privateKeyHex 64 位十六进制私钥
     * @return 128 位十六进制签名
     */
    public static String sign(String data, String privateKeyHex) {
        if (data == null) {
            throw new IllegalArgumentException("待签数据不能为 null");
        }
        return Hex.toHexString(sign(data.getBytes(StandardCharsets.UTF_8), privateKeyHex));
    }

    /**
     * 签名（字节入参）。
     *
     * @param data          待签字节
     * @param privateKeyHex 私钥
     * @return 64 字节签名
     */
    public static byte[] sign(byte[] data, String privateKeyHex) {
        ECPrivateKeyParameters priv = toPrivateKey(privateKeyHex);
        SM2Signer signer = new SM2Signer(PlainDSAEncoding.INSTANCE);
        signer.init(true, new ParametersWithID(priv, DEFAULT_USER_ID));
        signer.update(data, 0, data.length);
        try {
            return signer.generateSignature();
        } catch (org.bouncycastle.crypto.CryptoException e) {
            throw new IllegalStateException("SM2 签名失败", e);
        }
    }

    /**
     * 验签。任何异常一律视为验签失败，不向上抛业务错误。
     *
     * @param data          原始数据（UTF-8）
     * @param signatureHex  128 位十六进制签名
     * @param publicKeyHex  130 位十六进制公钥
     * @return 是否通过
     */
    public static boolean verify(String data, String signatureHex, String publicKeyHex) {
        if (data == null || signatureHex == null || publicKeyHex == null) {
            return false;
        }
        try {
            ECPublicKeyParameters pub = toPublicKey(publicKeyHex);
            SM2Signer signer = new SM2Signer(PlainDSAEncoding.INSTANCE);
            signer.init(false, new ParametersWithID(pub, DEFAULT_USER_ID));
            byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
            signer.update(bytes, 0, bytes.length);
            return signer.verifySignature(Hex.decode(signatureHex));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 由私钥推导公钥，用于设备注册时只下发私钥、服务端自算公钥的场景。
     *
     * @param privateKeyHex 私钥
     * @return 公钥十六进制
     */
    public static String publicKeyFromPrivate(String privateKeyHex) {
        ECPrivateKeyParameters priv = toPrivateKey(privateKeyHex);
        ECPoint q = DOMAIN.getG().multiply(priv.getD()).normalize();
        return Hex.toHexString(q.getEncoded(false));
    }

    private static ECPublicKeyParameters toPublicKey(String publicKeyHex) {
        if (publicKeyHex == null || publicKeyHex.isEmpty()) {
            throw new IllegalArgumentException("SM2 公钥不能为空");
        }
        byte[] encoded = Hex.decode(publicKeyHex);
        if (encoded.length != 65 || encoded[0] != 0x04) {
            throw new IllegalArgumentException("SM2 公钥必须是 65 字节非压缩点（04 开头，130 位十六进制）");
        }
        return new ECPublicKeyParameters(X9.getCurve().decodePoint(encoded), DOMAIN);
    }

    private static ECPrivateKeyParameters toPrivateKey(String privateKeyHex) {
        if (privateKeyHex == null || privateKeyHex.isEmpty()) {
            throw new IllegalArgumentException("SM2 私钥不能为空");
        }
        byte[] d = Hex.decode(privateKeyHex);
        if (d.length != 32) {
            throw new IllegalArgumentException("SM2 私钥必须是 32 字节（64 位十六进制）");
        }
        return new ECPrivateKeyParameters(new BigInteger(1, d), DOMAIN);
    }

    /**
     * 把 BigInteger 转成左侧补零的 64 位十六进制。
     */
    private static String padLeft(BigInteger value) {
        String hex = value.toString(16);
        if (hex.length() >= 64) {
            return hex.substring(hex.length() - 64);
        }
        return "0".repeat(64 - hex.length()) + hex;
    }
}
