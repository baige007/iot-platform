/**
 * SM2 加密封装。
 *
 * <h3>三个必须对齐的参数（错一个就解密失败，而且报错信息极具误导性）</h3>
 * <ol>
 *   <li><b>密文顺序 C1C3C2</b>：sm-crypto 的第三个参数 1 即 C1C3C2；
 *       若用默认值（0 = C1C2C3），后端 BouncyCastle 只会报「密文损坏」。</li>
 *   <li><b>公钥格式</b>：后端下发的是 04 开头的非压缩公钥（130 位十六进制），
 *       sm-crypto 直接接受，不要自己去掉 04。</li>
 *   <li><b>输出编码</b>：字符串输入默认返回十六进制字符串，后端按 hex 解析。</li>
 * </ol>
 *
 * <p>只加密口令，不加密整个请求体：SM2 是椭圆曲线加密，速度远低于对称算法，
 * 每次加密几十字节的口令是合理用法，拿它加密几 KB 的报文会明显卡顿。
 */
// sm-crypto 是纯 CommonJS 包，没有 ESM 具名导出。
// 用默认导入再解构是最稳的写法：无论 Vite 预构建怎么处理互操作都不会拿到 undefined。
import smCrypto from 'sm-crypto'

const { sm2 } = smCrypto

/** C1C3C2 模式，必须与后端 SM2Engine.Mode 一致 */
const CIPHER_MODE_C1C3C2 = 1

/**
 * 用服务端公钥加密明文。
 *
 * <h3>为什么要在结果前面补 "04"</h3>
 * sm-crypto 的 {@code doEncrypt} 返回的是 {@code C1(无前缀) || C3 || C2}，
 * 而国密标准与 BouncyCastle 期望的是 {@code 04 || C1 || C3 || C2}。
 * 少了这 2 个十六进制字符，后端会报
 * {@code Invalid point encoding 0xf4}——0xf4 其实是 X 坐标首字节被当成了点编码标志，
 * 报错信息完全指不到真正原因。这个坑实测踩过：8 字节口令，
 * 不补 04 是 208 位，补齐后 210 位。
 *
 * @param {string} plainText 明文（这里是登录口令）
 * @param {string} publicKey 服务端下发的公钥（04 开头的 130 位十六进制）
 * @returns {string} 十六进制密文（04 开头）
 */
export function encrypt(plainText, publicKey) {
  if (!plainText) {
    throw new Error('待加密内容为空')
  }
  if (!publicKey || publicKey.length < 128) {
    throw new Error('SM2 公钥无效，请刷新页面重试')
  }
  const cipher = sm2.doEncrypt(plainText, publicKey, CIPHER_MODE_C1C3C2)

  // 精确判断是否需要补齐，而不是靠「长度大于 210」这种粗规则：
  //   C1 = 64 字节 = 128 hex，C3 = 32 字节 = 64 hex，C2 = 明文字节数 × 2 hex
  //   无前缀 192 + 2n，有前缀 194 + 2n
  // 这样即使将来说明文字段变长、或 sm-crypto 升级后自己带上了 04，也不会误判重复补齐。
  const msgBytes = new TextEncoder().encode(plainText).length
  const withoutPrefix = 192 + msgBytes * 2
  const withPrefix = 194 + msgBytes * 2

  if (cipher.length === withPrefix) {
    return cipher
  }
  if (cipher.length === withoutPrefix) {
    return `04${cipher}`
  }
  // 长度与预期都不符，说明密文格式已变，宁可报错也不要发一个后端必然解不开的串
  throw new Error('SM2 密文格式异常，请刷新页面重试')
}
