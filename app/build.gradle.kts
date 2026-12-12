import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val appVersionCode = 73
val appVersionName = "5.37"
val expectedApplicationId = "com.family.babygrowth"
val expectedSignerSha256 = (
    project.findProperty("signing.expectedSha256")?.toString()
        ?: System.getenv("SIGNING_EXPECTED_SHA256")
        ?: localProps.getProperty("signing.expectedSha256")
        ?: "262c2242983e7789954a367673d667ef1abe2f3d4a4c74485b4b6926f6f05ba0"
).trim().replace(":", "").lowercase()
val familyKeystorePath = (
    project.findProperty("signing.storeFile")?.toString()
        ?: System.getenv("SIGNING_STORE_FILE")
        ?: localProps.getProperty("signing.storeFile")
        ?: "${System.getProperty("user.home")}/.babygrowth-signing/family-signing.keystore"
).trim()
val familyStorePassword = (
    project.findProperty("signing.storePassword")?.toString()
        ?: System.getenv("SIGNING_STORE_PASSWORD")
        ?: localProps.getProperty("signing.storePassword")
        ?: "android"
)
val familyKeyAlias = (
    project.findProperty("signing.keyAlias")?.toString()
        ?: System.getenv("SIGNING_KEY_ALIAS")
        ?: localProps.getProperty("signing.keyAlias")
        ?: "androiddebugkey"
)
val familyKeyPassword = (
    project.findProperty("signing.keyPassword")?.toString()
        ?: System.getenv("SIGNING_KEY_PASSWORD")
        ?: localProps.getProperty("signing.keyPassword")
        ?: "android"
)
val updatePublicBaseUrl = (
    project.findProperty("qiniu.publicBaseUrl")?.toString()
        ?: System.getenv("QINIU_PUBLIC_BASE_URL")
        ?: localProps.getProperty("qiniu.publicBaseUrl")
        ?: localProps.getProperty("publicBaseUrl")
        ?: ""
).trim().trimEnd('/')
val updateDefaultPrefix = (
    project.findProperty("qiniu.prefix")?.toString()
        ?: System.getenv("QINIU_PREFIX")
        ?: localProps.getProperty("qiniu.prefix")
        ?: localProps.getProperty("prefix")
        ?: "baby-growth"
).trim().trim('/')
val updateGithubRepo = (
    project.findProperty("update.githubRepo")?.toString()
        ?: System.getenv("UPDATE_GITHUB_REPO")
        ?: localProps.getProperty("update.githubRepo")
        ?: "bestdonger/baby-growth"
).trim().trim('/')

extra["appVersionCode"] = appVersionCode
extra["appVersionName"] = appVersionName
extra["expectedApplicationId"] = expectedApplicationId
extra["expectedSignerSha256"] = expectedSignerSha256

android {
    namespace = "com.family.babygrowth"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    val archivedKeystoreFile = file(familyKeystorePath)
    signingConfigs {
        if (archivedKeystoreFile.exists()) {
            create("family") {
                storeFile = archivedKeystoreFile
                storePassword = familyStorePassword
                keyAlias = familyKeyAlias
                keyPassword = familyKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = expectedApplicationId
        minSdk = 28
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "UPDATE_PUBLIC_BASE_URL", "\"${updatePublicBaseUrl.replace("\"", "\\\"")}\"")
        buildConfigField("String", "UPDATE_DEFAULT_PREFIX", "\"${updateDefaultPrefix.replace("\"", "\\\"")}\"")
        buildConfigField("String", "UPDATE_GITHUB_REPO", "\"${updateGithubRepo.replace("\"", "\\\"")}\"")
    }

    buildTypes {
        debug {
            signingConfigs.findByName("family")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 家庭自用：复用已归档的固定家族签名，确保双机无缝覆盖安装不丢数据
            signingConfig = signingConfigs.findByName("family") ?: signingConfigs.getByName("debug")
        }
    }
    packaging.dex.useLegacyPackaging = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

apply(from = rootProject.file("gradle/qiniu-release.gradle.kts"))

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.heifwriter)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
}
