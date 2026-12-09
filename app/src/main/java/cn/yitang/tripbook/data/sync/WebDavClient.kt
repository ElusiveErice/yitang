package cn.yitang.tripbook.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 直接跟坚果云的 WebDAV 说话 ============
 *
 * 需要的能力只有三个动词（GET / PUT / MKCOL）+ 一个 ETag 头。
 *
 * 【为什么这里用了 OkHttp，而别处一行依赖都不肯加】
 * 第一版是拿 `HttpURLConnection` 手写的，真机上一点同步就报「连不上云盘」。
 * 原因不是网络，而是 `setRequestMethod("MKCOL")` 会抛
 * `ProtocolException: Invalid HTTP method`——这个类只认 GET/POST/HEAD/OPTIONS/PUT/DELETE/TRACE，
 * 而 WebDAV 建目录只能用 MKCOL。要么手写 SSL socket 拼 HTTP，要么用支持任意方法的客户端，
 * 后者显然更靠谱。代价是包大 1 MB 左右，换来的是不用自己处理分块、重定向和连接复用。
 *
 * 【ETag 是这套东西唯一的并发保护】
 * 两台手机可能同时上传。若不管，后传的会把先传的整份覆盖掉——
 * 而且丢得悄无声息（对面那些账本机压根没见过）。
 * 所以：上传时带 `If-Match: <上次读到的 ETag>`，服务端发现文件已经变了就回 412，
 * 由调用方重新拉、重新合、再传。**读-合-写 这一圈必须能被安全地重跑**。
 *
 * 【为什么所有方法都返回「事实」而不是抛异常表达业务状态】
 * 「文件不存在」不是错误，是第一次同步的正常状态；「被别人抢先改了」也不是错误，
 * 是重试信号。只有真的连不上（401 / 网络断 / 5xx）才该变成异常让界面去说人话。
 */
@Singleton
class WebDavClient @Inject constructor() {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(config: CloudConfig, fileName: String): RemoteFile? = withContext(Dispatchers.IO) {
        val request = baseRequest(config, config.fileUrl(fileName)).get().build()
        client.newCall(request).execute().use { response ->
            when (val code = response.code) {
                200 -> RemoteFile(
                    body = response.body?.string().orEmpty(),
                    etag = response.header("ETag")?.trim('"')
                )
                404 -> null
                401, 403 -> throw CloudAuthException()
                else -> throw CloudException("读取云端失败（HTTP $code）", code)
            }
        }
    }

    /**
     * 上传整份快照，返回服务端给的新 ETag。
     *
     * [ifMatch] 为 null 表示「我认为云端还没有这个文件」；
     * 传了就要求服务端版本没变，否则 412。
     */
    suspend fun put(
        config: CloudConfig,
        fileName: String,
        body: String,
        ifMatch: String?
    ): String? = withContext(Dispatchers.IO) {
        val builder = baseRequest(config, config.fileUrl(fileName))
            .put(body.toRequestBody(JSON))
        // 【别给它加引号】RFC 7232 要求 ETag 带双引号（"abc"），但坚果云返回的就是不带引号的裸串，
        // 你按 RFC 补上引号，它反而认不出来、一律当版本冲突回 412——真机上卡在这里过，
        // 表现是「云端一直在被另一台手机改动」，其实只有一台手机。原样传它给的那串。
        ifMatch?.let { builder.header("If-Match", it) }
        client.newCall(builder.build()).execute().use { response ->
            when (val code = response.code) {
                200, 201, 204 -> response.header("ETag")?.trim('"')
                412 -> throw CloudConflictException()
                401, 403 -> throw CloudAuthException()
                else -> throw CloudException("上传失败（HTTP $code）", code)
            }
        }
    }

    /** 建目录。已存在时服务端回 405，这不算失败 */
    suspend fun ensureDirectory(config: CloudConfig) = withContext(Dispatchers.IO) {
        val request = baseRequest(config, config.fileUrl(null))
            .method("MKCOL", null)
            .build()
        client.newCall(request).execute().use { response ->
            when (val code = response.code) {
                201, 405 -> Unit
                401, 403 -> throw CloudAuthException()
                // 409 = 父目录不存在；这里父目录是 WebDAV 根，正常不会发生
                else -> throw CloudException("创建云端目录失败（HTTP $code）", code)
            }
        }
    }

    private fun baseRequest(config: CloudConfig, url: String): Request.Builder =
        Request.Builder()
            .url(url)
            // 坚果云要的是 Basic auth + 应用密码，用户名里有 @，必须交给 Credentials 去编码
            .header("Authorization", Credentials.basic(config.user, config.password))

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * 云盘配置。四个值都在设置页手填一次、存在本机 DataStore 里。
 *
 * 【为什么不写进 BuildConfig】
 * 一是密钥进了 APK 就等于公开（反编译就能看到，而 APK 是要发给家里人装的）；
 * 二是母亲那台手机必须能独立换账号，写死在包里就换不了。
 */
data class CloudConfig(
    val baseUrl: String = "https://dav.jianguoyun.com/dav/",
    val user: String = "",
    val password: String = "",
    /**
     * 目录默认必须是空串，不能是「账本」。
     *
     * `resolveCloudConfig` 的规矩是「空 → 用内置值」。如果这里默认写成「账本」，
     * 那么「一个字段都没存过」的 `CloudConfig()` 传进去，dir 天然非空，
     * 就会被当成「手填过账本」，内置的 `账本-test` / 环境目录永远生效不了。
     * 真正的兜底值放在 `CloudConfigStore.DEFAULT_DIR`。
     */
    val dir: String = ""
) {
    val isConfigured: Boolean
        get() = user.isNotBlank() && password.isNotBlank() && baseUrl.isNotBlank()

    /** 拼出某个文件的完整地址。中文目录名必须编码，否则部分网络栈会直接报 400 */
    fun fileUrl(fileName: String?): String {
        val root = baseUrl.trimEnd('/')
        val folder = encodeSegment(dir)
        val base = if (folder.isEmpty()) "$root/" else "$root/$folder/"
        return if (fileName == null) base else base + encodeSegment(fileName)
    }

    private fun encodeSegment(segment: String): String =
        java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    companion object {
        /** 云端那一份快照的文件名。固定一个，不按日期分文件 */
        const val SNAPSHOT_FILE = "yitang.json"
    }
}

data class RemoteFile(val body: String, val etag: String?)

/** 账号或应用密码不对。这个错必须原样告诉用户，别吞成「网络错误」 */
class CloudAuthException : Exception("云盘账号或应用密码不对")

/** 云端在你上传之前被另一台手机改过了——重新拉一遍再合就是 */
class CloudConflictException : Exception("云端已被另一台手机更新")

class CloudException(message: String, val httpCode: Int) : Exception(message)
