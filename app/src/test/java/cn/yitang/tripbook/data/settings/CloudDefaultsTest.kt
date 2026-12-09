package cn.yitang.tripbook.data.settings

import cn.yitang.tripbook.data.sync.CloudConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置默认值的三条规矩：
 * 1. 没手填过 → 直接用内置的（父亲重装后打开就能同步）
 * 2. 手填过的某一格优先，没填的格子继续吃内置值（只换账号不用重填密码）
 * 3. 内置也空（别人 clone 下来，没有 cloud.properties）→ 退回「设置页手填」的老行为
 */
class CloudDefaultsTest {

    private val builtIn = CloudConfig(
        baseUrl = "https://dav.example.com/dav/",
        user = "family@example.com",
        password = "app-pass-123456",
        dir = "账本"
    )

    private val empty = CloudConfig(baseUrl = "", user = "", password = "", dir = "")

    @Test
    fun `全新安装四项都取内置值`() {
        assertEquals(builtIn, resolveCloudConfig(saved = empty, builtIn = builtIn))
    }

    @Test
    fun `只填了账号，其余仍用内置`() {
        val saved = empty.copy(user = "other@example.com")
        val resolved = resolveCloudConfig(saved, builtIn)
        assertEquals("other@example.com", resolved.user)
        assertEquals(builtIn.password, resolved.password)
        assertEquals(builtIn.baseUrl, resolved.baseUrl)
    }

    @Test
    fun `密码不做 trim，空格也是密码的一部分`() {
        val saved = empty.copy(password = " pass ")
        assertEquals(" pass ", resolveCloudConfig(saved, builtIn).password)
    }

    @Test
    fun `内置也空时退回代码兜底，而不是空串`() {
        val resolved = resolveCloudConfig(saved = empty, builtIn = CloudConfig())
        assertEquals("https://dav.jianguoyun.com/dav/", resolved.baseUrl)
        assertEquals("账本", resolved.dir)
        // 账号密码确实没有兜底值，就保持空 —— isConfigured 为 false，界面回到手填引导
        assertTrue(!resolved.isConfigured)
    }

    @Test
    fun `同一台手机重复派生得到同一个名字`() {
        val id = "9774d56d682e549c"
        assertEquals(deriveDeviceName(id), deriveDeviceName(id))
    }

    @Test
    fun `不同手机拿到不同名字`() {
        assertNotEquals(
            deriveDeviceName("9774d56d682e549c"),
            deriveDeviceName("9774d56d682e549d")
        )
    }

    @Test
    fun `名字是手机加四位十六进制，界面上放得下`() {
        val name = deriveDeviceName("9774d56d682e549c")
        assertTrue(name.matches(Regex("手机-[0-9A-F]{4}")))
    }

    @Test
    fun `取不到 ANDROID_ID 也不留空、不叫未命名`() {
        val name = deriveDeviceName(null)
        assertTrue(name.matches(Regex("手机-[0-9A-F]{4}")))
    }
}
