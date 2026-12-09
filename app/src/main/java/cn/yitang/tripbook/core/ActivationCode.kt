package cn.yitang.tripbook.core

import java.security.MessageDigest
import java.util.Locale

/**
 * 启动校验的两条计算规则，抽成纯函数，只为一件事：能写单测。
 *
 * 构建期（`app/build.gradle.kts`）和运行期（这里）必须算出同一个哈希。
 * 两边只要差一个字符（编码、大小写、换行），正确的验证码也会被判成错的，
 * 而用户看到的只有「激活码不对」，无从排查。所以这函数有固定值的单测钉住。
 */
fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { String.format(Locale.ROOT, "%02x", it) }

/**
 * 用户输入是否等于内置哈希对应的那串验证码。
 *
 * 【为什么要 trim + 转小写】
 * 父亲在手机上敲一串 12 位码，多打一个空格、或者键盘自动把首字母大写，都很常见。
 * 这种错不该让人重来一遍。验证码本身只用小写字母和数字，且刻意排除了
 * `l`/`i`/`o`/`0`/`1` 这些看着一样的字符，所以大小写不敏感不会降低强度。
 *
 * @param input 用户输入的明文
 * @param salt 构建期内置的盐
 * @param expectedHash 构建期内置的 sha256(salt + 验证码)；空串表示这个包不做校验
 */
fun activationMatches(input: String, salt: String, expectedHash: String): Boolean {
    if (expectedHash.isEmpty()) return true
    val normalized = input.trim().lowercase(Locale.ROOT)
    if (normalized.isEmpty()) return false
    return sha256Hex(salt + normalized) == expectedHash
}
