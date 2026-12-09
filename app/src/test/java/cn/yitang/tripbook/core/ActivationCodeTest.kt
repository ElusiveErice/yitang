package cn.yitang.tripbook.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 启动校验的纯函数。
 *
 * 【为什么要钉死一个哈希常量】
 * 这个哈希是构建期由 `app/build.gradle.kts` 算出来、注入 `BuildConfig` 的。
 * 两边实现一旦不一致，正确的验证码永远进不去，而现象只是「码不对」——
 * 到时候会怀疑输错、怀疑键盘，最后才怀疑到哈希算法上。
 * 现在这里锁死一对已知的「码 → 哈希」，构建期那边算错立刻就能发现。
 */
class ActivationCodeTest {

    // cloud.properties 里那对真实值（明文码不进 git，这里放的是哈希和它的输入）
    private val salt = "yitang-2026"
    private val code = "8pn5ntjb6uyh"
    private val hash = "1f826e7ad1167ec3758dae7fce16eebd9eba18a39d05eda70341744c55f8f734"

    @Test
    fun `sha256 与构建期约定一致`() {
        assertTrue(sha256Hex(salt + code) == hash)
        assertTrue(activationMatches(code, salt, hash))
    }

    @Test
    fun `大小写和前后空格都能过`() {
        assertTrue(activationMatches("8PN5NTJB6UYH", salt, hash))
        assertTrue(activationMatches("  8pn5ntjb6uyh  ", salt, hash))
        assertTrue(activationMatches("8pn5ntjb6uyh\n", salt, hash))
    }

    @Test
    fun `错一位就不行`() {
        assertFalse(activationMatches("8pn5ntjb6uyx", salt, hash))
        assertFalse(activationMatches("", salt, hash))
        assertFalse(activationMatches("   ", salt, hash))
        assertFalse(activationMatches(code, "other-salt", hash))
    }

    @Test
    fun `没配验证码的包不做校验`() {
        assertTrue(activationMatches("随便什么", salt, ""))
        assertTrue(activationMatches("", salt, ""))
    }
}
