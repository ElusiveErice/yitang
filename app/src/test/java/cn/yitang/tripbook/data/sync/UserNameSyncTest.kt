package cn.yitang.tripbook.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用户名（v12）的合并、比对与上传判定。
 *
 * 这块最容易出的错不是「名字丢了」，而是**名字改了却没传上去**：
 * 快照里多一段新字段，`sameBook` 和 `SyncPlan.isEmpty` 忘了带它，
 * 就会得出「两边一样、什么都不用传」，改名永远到不了另一台手机。
 * 所以下面专门钉住这条。
 */
class UserNameSyncTest {

    private fun device(id: String, name: String, updatedAt: Long) =
        SyncDevice(deviceId = id, name = name, updatedAt = updatedAt)

    private fun snapshot(devices: List<SyncDevice> = emptyList()) = SyncSnapshot(
        generatedAt = 1_000L,
        deviceId = "dev-a",
        devices = devices
    )

    @Test
    fun `同一个设备取更新时间更晚的名字`() {
        val local = snapshot(listOf(device("dev-a", "张三", 100L)))
        val remote = snapshot(listOf(device("dev-a", "李四", 200L)))

        val merged = MergeEngine.merge(local, remote).merged

        assertEquals(listOf(device("dev-a", "李四", 200L)), merged.devices)
    }

    @Test
    fun `不同设备的名字取并集`() {
        val local = snapshot(listOf(device("dev-a", "爸", 100L)))
        val remote = snapshot(listOf(device("dev-b", "妈", 100L)))

        val merged = MergeEngine.merge(local, remote).merged

        // 按 deviceId 排序，保证「A 合 B」和「B 合 A」结果一致
        assertEquals(listOf("dev-a", "dev-b"), merged.devices.map { it.deviceId })
    }

    @Test
    fun `时间完全打平时按指纹裁决，两次合并顺序不同也选出同一个`() {
        val a = snapshot(listOf(device("dev-a", "阿三", 100L)))
        val b = snapshot(listOf(device("dev-a", "阿四", 100L)))

        assertEquals(
            MergeEngine.merge(a, b).merged.devices,
            MergeEngine.merge(b, a).merged.devices
        )
    }

    @Test
    fun `只改了名字也要判定为两本不同的账`() {
        val before = snapshot(listOf(device("dev-a", "张三", 100L)))
        val after = snapshot(listOf(device("dev-a", "李四", 200L)))

        // 账一行没动，只有名字变了 —— 必须判「不同」，否则这次改名不会被上传
        assertFalse(sameBook(before, after))
    }

    @Test
    fun `名字相同就不该重复上传`() {
        val one = snapshot(listOf(device("dev-a", "张三", 100L)))
        val other = snapshot(listOf(device("dev-a", "张三", 100L)))

        // 列表顺序不同不算变化：按 deviceId 比
        assertTrue(sameBook(one, other))
    }

    @Test
    fun `合并结果里有对面新名字时，差异里要带上它`() {
        val local = snapshot(listOf(device("dev-a", "爸", 100L)))
        val merged = snapshot(
            listOf(device("dev-a", "爸", 100L), device("dev-b", "妈", 300L))
        )

        val plan = SyncDiff.plan(local, merged)

        assertEquals(listOf("dev-b"), plan.devicesToUpsert.map { it.deviceId })
        // 有东西要写，就不能因为别的都空而判成「不用上传」
        assertFalse(plan.isEmpty)
    }

    @Test
    fun `本地已经是这个名字时不算变化`() {
        val local = snapshot(listOf(device("dev-a", "爸", 100L)))
        val merged = snapshot(listOf(device("dev-a", "爸", 100L)))

        val plan = SyncDiff.plan(local, merged)

        assertTrue(plan.devicesToUpsert.isEmpty())
        assertTrue(plan.isEmpty)
        assertEquals(0, plan.changeCount)
    }
}
