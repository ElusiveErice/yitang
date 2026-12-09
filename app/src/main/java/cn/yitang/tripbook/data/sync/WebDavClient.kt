package cn.yitang.tripbook.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ============ 直接跟坚果云的 WebDAV 说话 ============
 *
 * 没有引 OkHttp，也没有引任何「云盘 SDK」：
 * 需要的能力只有三个动词（GET / PUT / MKCOL）+ 一个 ETag 头，
 * 200 行 `HttpURLConnection` 就够了。多引一个依赖，就多一份要跟着升级、
 * 在低版本 Android 上行为不一致的东西，而它省下的代码不到这里的一半。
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

    suspend fun fetch(config: CloudConfig, fileName: String): RemoteFile? = withContext(Dispatchers.IO) {
        val conn = open(config, fileName, "GET")
        try {
            when (val code = conn.responseCode) {
                200 -> {
                    val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    RemoteFile(body = body, etag = conn.getHeaderField("ETag")?.trim('"'))
                }
                404 -> null
                401, 403 -> throw CloudAuthException()
                else -> throw CloudException("读取云端失败（HTTP $code）", code)
            }
        } finally {
            conn.disconnect()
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
        val bytes = body.toByteArray(Charsets.UTF_8)
        val conn = open(config, fileName, "PUT", upload = bytes.size)
        try {
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            ifMatch?.let { conn.setRequestProperty("If-Match", "\"$it\"") }
            conn.outputStream.use { it.write(bytes) }
            when (val code = conn.responseCode) {
                200, 201, 204 -> conn.getHeaderField("ETag")?.trim('"')
                412 -> throw CloudConflictException()
                401, 403 -> throw CloudAuthException()
                else -> throw CloudException("上传失败（HTTP $code）", code)
            }
        } finally {
            conn.disconnect()
        }
    }

    /** 建目录。已存在时服务端回 405，这不算失败 */
    suspend fun ensureDirectory(config: CloudConfig) = withContext(Dispatchers.IO) {
        val conn = open(config, null, "MKCOL")
        try {
            when (val code = conn.responseCode) {
                201, 405 -> Unit
                401, 403 -> throw CloudAuthException()
                // 409 = 父目录不存在；这里父目录是 WebDAV 根，正常不会发生
                else -> throw CloudException("创建云端目录失败（HTTP $code）", code)
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(
        config: CloudConfig,
        fileName: String?,
        method: String,
        upload: Int = -1
    ): HttpURLConnection {
        val url = config.fileUrl(fileName)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        // 坚果云不收 100-continue 那一套，等它反而多一次往返
        conn.setRequestProperty("Expect", "")
        conn.setRequestProperty("Authorization", basicAuth(config.user, config.password))
        if (upload >= 0) {
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(upload)
        }
        return conn
    }

    private fun basicAuth(user: String, password: String): String {
        // 用户名里有 @，所以必须走 Base64，不能自己拼
        val raw = "$user:$password".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.getEncoder().encodeToString(raw)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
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
    val dir: String = "账本"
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
