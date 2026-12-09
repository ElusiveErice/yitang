package cn.yitang.tripbook.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * ============ 这台手机叫什么（v12） ============
 *
 * 一行 = 一台用过的手机。`deviceId` 是 `DeviceStore` 派生的那份匿名 id，
 * 和 `trips.originDevice` 里存的是同一个值。
 *
 * 【为什么要进数据库、还要跟着快照走】
 * 以前名字只存在本机 DataStore 里，于是「这条是谁记的」只能答出
 * 「这台手机 / 另一台手机」——另一台叫什么，本机根本不知道。
 * 名字一旦进了这张表、再随快照同步，两台手机就都认得出对方了。
 *
 * 【为什么署名不直接抄进每一条账】
 * 抄进去，改名就是一次全表重写：几百趟、几千行，还得让另一台手机
 * 接受「这些行都更新了」，同步会为一改名字抖一次。
 * 名字放这张表、账里只留 `deviceId`，改名就是改一行——
 * 所有旧账的署名当场跟着变，因为它们本来就是「查表得到名字」。
 *
 * 【updatedAt 是谁给的】
 * 和别的表一样来自 HybridClock，合并时同一个 deviceId 取时间戳大的那份。
 * 两台手机各自改名的顺序就靠它定，不需要额外的协调。
 */
@Entity(tableName = "devices")
data class DeviceProfile(
    @PrimaryKey val deviceId: String,
    /** 人话里的名字，不能为空。空名字在界面上等于没名字，所以写库前就兜住 */
    val name: String,
    val updatedAt: Long
)
