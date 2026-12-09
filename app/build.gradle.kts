import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// 签名材料放在项目根的 keystore.properties（已被 .gitignore 忽略）。
// 文件不存在时（别人 clone 下来）回退到 debug 签名，保证能构建出可安装的包，
// 只是签出来的包跟正式包签名不同、不能互相覆盖安装。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

/*
 * 云盘默认值同样放在项目根、同样被 .gitignore 忽略的 cloud.properties 里。
 *
 * 【为什么要内置进 APK】
 * 父亲换手机、系统重装、误卸载之后，没人会去手抄那串 16 位应用密码。
 * 内置之后装完打开就能同步，一个格子都不用点。
 *
 * 【代价，写在这里免得以后忘】
 * `BuildConfig.WEBDAV_PASSWORD` 是能反编译出来的，等价于把这个坚果云账号的
 * WebDAV 读写权一起发出去了（坚果云的应用密码是整个账号范围的，不限于某个目录）。
 * 兜底：应用密码能在网页端随时吊销；这个账号只用来放账本；APK 只单独发给家里人。
 *
 * 文件不存在时（别人 clone 下来）回落成空串，App 就退回「设置页手填」的老行为。
 */
val cloudPropertiesFile = rootProject.file("cloud.properties")
val cloudProperties = Properties().apply {
    if (cloudPropertiesFile.exists()) {
        // 必须用 UTF-8 reader：Properties.load(InputStream) 按 ISO-8859-1 解，
        // 中文目录名「账本」会变成乱码（è´¦æ¬），App 会在云端建一个乱码目录、
        // 把账传进去，然后「以为云端是空的」。这个坑真踩过一次。
        cloudPropertiesFile.reader(Charsets.UTF_8).use { load(it) }
    }
}

/** 读一个键，缺省给 fallback。空值也当缺省——空串内置进去等于没配 */
fun cloudValue(key: String, fallback: String): String =
    cloudProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

/*
 * ===== 两套环境 =====
 *
 * test ：所有联调、造数据、验冲突都在这儿        云端目录「账本-test」，账号是现有那个
 * prod ：父亲母亲正式用，**独立的坚果云账号**     云端目录「账本」
 *
 * 【为什么只要两套，不要 dev / test 分开】
 * 设过 dev 和 test，实际干活时两者是同一个动作：在模拟器上造一趟账、马上看它同步到真机，
 * 中间没有「换角色」。多一套环境就多一条密码、多一个目录、多一次包打错环境的机会。
 *
 * 【为什么生产要单独一个账号，而不只是换个目录】
 * 坚果云的应用密码是整个账号范围的：同一账号下任意一条密码都能读写全部目录。
 * 只分目录，测试包一泄漏，生产账本照样可写。分账号才是真的把两边隔开。
 *
 * 【release 默认走 test，不是 prod】
 * 随手打包绝不该带上生产凭据。要生产必须显式写 -Penv=prod，产物版本名也不加后缀，
 * 一眼能和 -test 的包分开。
 */
val requestedEnv = (project.findProperty("env") as String?)
    ?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

val releaseEnv = when (requestedEnv) {
    null, "test" -> "test"
    "prod", "production" -> "prod"
    else -> throw GradleException("未知环境 -Penv=$requestedEnv（可选 test / prod）")
}

fun envValue(env: String, key: String, fallback: String): String =
    cloudProperties.getProperty("$env.$key")?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

/** 账号也按环境分：生产用的是另一个坚果云账号 */
fun envUser(env: String): String = envValue(env, "user", cloudValue("webdav.user", ""))

/** 两个目录名，缺省值也带上环境，避免手一抖退回「账本」撞上生产 */
fun envDir(env: String): String = envValue(
    env,
    "dir",
    if (env == "prod") "账本" else "账本-test"
)

fun envPassword(env: String): String = envValue(env, "password", "")

/*
 * ===== 启动校验（装好 App 后要输的那串验证码）=====
 *
 * cloud.properties 里放**明文**验证码，这里算成 sha256(salt + code) 注入 APK。
 * 于是源码和 APK 里都只有哈希，反编译拿不到明文；忘记验证码就打开 cloud.properties 看一眼。
 *
 * 为什么不把哈希直接写死在代码里：那样每次换码都要改代码。现在只改配置、重新打包。
 * 为什么不把校验文件放云盘：云盘账号密码就在 APK 里，读得到的东西挡不住任何人，
 * 而且首次安装会依赖网络——父亲在信号差的地方连 App 都打不开。
 *
 * 留空 = 不启用（照旧直接进）；调试包（.dev）永远跳过，否则每次联调装包都要输码。
 */
fun sha256Hex(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

val activationCode = cloudProperties.getProperty("activation.code")?.trim()?.lowercase().orEmpty()
val activationSalt = cloudProperties.getProperty("activation.salt")?.trim()
    ?.takeIf { it.isNotEmpty() } ?: "yitang"
val activationHash = if (activationCode.isEmpty()) "" else sha256Hex(activationSalt + activationCode)

// 目录名会拼进 WebDAV 路径。上面已经用 UTF-8 读了，这里再拦一道：
// 万一文件被存成别的编码，「账本」会以 è´¦æ¬ 的形态进仓库，App 就会在云端建一个乱码目录、
// 把账传进去，然后「以为云端是空的」。这种错不会崩、只会悄悄传错地方，所以必须构建期就炸。
listOf("test", "prod").forEach { env ->
    val dir = envDir(env)
    require(!dir.contains('Ã') && !dir.contains('Â') && !dir.contains('è')) {
        "cloud.properties 里 $env.dir 像是乱码（$dir）—— 请把该文件另存为 UTF-8"
    }
}

// 生产包绝不带空密码出门：空着打出来，父亲装上去只会看到一个「登录失败」
if (releaseEnv == "prod") {
    require(envPassword("prod").isNotEmpty()) {
        "打生产包需要 cloud.properties 里的 prod.password（生产账号单独建的那条应用密码）"
    }
}

android {
    namespace = "cn.yitang.tripbook"
    compileSdk = 35

    defaultConfig {
        applicationId = "cn.yitang.tripbook"
        minSdk = 26
        targetSdk = 35
        // 1.1.0 是第一版交给父亲用的；1.2.0 改名「账本」、换轮胎图标
        // 2.0.0 是云同步版，在 feature/cloud-sync 分支上开发；
        // versionCode 从 3 直接跳到 10，一眼能看出「这不是 1.x」
        versionCode = 22
        versionName = "2.0.0-alpha13"

        // 云盘四项不再写在 defaultConfig：它们随环境变，见下面 buildTypes 里按 env 注入

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        /*
         * 调试包单独一个 applicationId。
         * 这样它和测试包/正式包能同时装在一台手机上——联调时反复卸载重装，
         * 设备名和外观设置每次都丢，那才是最烦的。指向的仍然是 test 环境。
         */
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "ENV", "\"test\"")
            buildConfigField("String", "WEBDAV_URL", "\"${cloudValue("webdav.url", "https://dav.jianguoyun.com/dav/")}\"")
            buildConfigField("String", "WEBDAV_USER", "\"${envUser("test")}\"")
            buildConfigField("String", "WEBDAV_PASSWORD", "\"${envPassword("test")}\"")
            buildConfigField("String", "WEBDAV_DIR", "\"${envDir("test")}\"")
            // 调试包不做启动校验：每次联调都输那串码，纯粹折磨自己
            buildConfigField("String", "ACTIVATION_HASH", "\"\"")
            buildConfigField("String", "ACTIVATION_SALT", "\"\"")
        }

        release {
            // 不混淆：这个 App 用了 Hilt / Room / kotlinx.serialization，
            // 开 R8 要写一堆 keep 规则，收益（省几 MB）远不如此刻的确定性重要
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }

            // 生产包版本名保持干净（2.0.0-alpha10），测试包带 -test 后缀，避免发错文件
            versionNameSuffix = if (releaseEnv == "prod") "" else "-$releaseEnv"
            buildConfigField("String", "ENV", "\"$releaseEnv\"")
            buildConfigField("String", "WEBDAV_URL", "\"${cloudValue("webdav.url", "https://dav.jianguoyun.com/dav/")}\"")
            buildConfigField("String", "WEBDAV_USER", "\"${envUser(releaseEnv)}\"")
            buildConfigField("String", "WEBDAV_PASSWORD", "\"${envPassword(releaseEnv)}\"")
            buildConfigField("String", "WEBDAV_DIR", "\"${envDir(releaseEnv)}\"")
            // 启动校验：正式包要求输验证码；cloud.properties 里 activation.code 留空则跳过
            buildConfigField("String", "ACTIVATION_HASH", "\"$activationHash\"")
            buildConfigField("String", "ACTIVATION_SALT", "\"$activationSalt\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        // 云盘默认值靠 BuildConfig 带进来
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Room 导出 schema，用于以后手写 Migration 时比对
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    // 云同步要发 MKCOL 这种非标准方法，标准 HttpURLConnection 会直接抛
    // ProtocolException: Invalid HTTP method，所以换 OkHttp
    implementation(libs.okhttp)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
