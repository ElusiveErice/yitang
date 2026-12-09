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

// 目录名会拼进 WebDAV 路径。上面已经用 UTF-8 读了，这里再拦一道：
// 万一文件被存成别的编码，「账本」会以 è´¦æ¬ 的形态进仓库，App 就会在云端建一个乱码目录、
// 把账传进去，然后「以为云端是空的」。这种错不会崩、只会悄悄传错地方，所以必须构建期就炸。
run {
    val dir = cloudValue("webdav.dir", "账本")
    require(!dir.contains('Ã') && !dir.contains('Â') && !dir.contains('è')) {
        "cloud.properties 的 webdav.dir 像是乱码（$dir）—— 请把该文件另存为 UTF-8"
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
        versionCode = 17
        versionName = "2.0.0-alpha8"

        // 云盘四项：仓库里没有值（见文件头的说明），构建时从 cloud.properties 注入
        buildConfigField("String", "WEBDAV_URL", "\"${cloudValue("webdav.url", "https://dav.jianguoyun.com/dav/")}\"")
        buildConfigField("String", "WEBDAV_USER", "\"${cloudValue("webdav.user", "")}\"")
        buildConfigField("String", "WEBDAV_PASSWORD", "\"${cloudValue("webdav.password", "")}\"")
        buildConfigField("String", "WEBDAV_DIR", "\"${cloudValue("webdav.dir", "账本")}\"")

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
