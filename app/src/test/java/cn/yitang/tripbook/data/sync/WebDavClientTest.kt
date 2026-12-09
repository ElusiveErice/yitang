package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 只测「地址怎么拼」这件小事。
 *
 * 它值得单独测，是因为坚果云的目录叫「账本」：
 * 中文不编码会被某些网络栈直接判成非法请求，而错误信息长得像「连不上」，
 * 排查时会一路怀疑是密码或网络——真机上踩过一次就很难受。
 */
class WebDavClientTest {

    private val config = CloudConfig(
        baseUrl = "https://dav.jianguoyun.com/dav/",
        user = "a@b.com",
        password = "x",
        dir = "账本"
    )

    @Test
    fun `中文目录按 UTF-8 百分号编码`() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/%E8%B4%A6%E6%9C%AC/yitang.json",
            config.fileUrl("yitang.json")
        )
    }

    @Test
    fun `目录地址以斜杠结尾`() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/%E8%B4%A6%E6%9C%AC/",
            config.fileUrl(null)
        )
    }

    @Test
    fun `baseUrl 结尾少斜杠不会拼出双斜杠`() {
        val c = config.copy(baseUrl = "https://dav.jianguoyun.com/dav")
        assertEquals(
            "https://dav.jianguoyun.com/dav/%E8%B4%A6%E6%9C%AC/yitang.json",
            c.fileUrl("yitang.json")
        )
    }

    @Test
    fun `空目录名只留一个根斜杠`() {
        val c = config.copy(baseUrl = "https://x.com/dav/", dir = "")
        assertEquals("https://x.com/dav/yitang.json", c.fileUrl("yitang.json"))
    }

    @Test
    fun `账号密码都填了才算配置完整`() {
        assertTrue(config.isConfigured)
        assertFalse(config.copy(password = "").isConfigured)
        assertFalse(config.copy(user = "  ").isConfigured)
    }
}
