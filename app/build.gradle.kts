import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.ksp)
}

fun gitCommand(vararg args: String): String? = runCatching {
    val process = ProcessBuilder(listOf("git") + args)
        .directory(rootDir)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader().readText().trim()
    if (process.waitFor() == 0 && output.isNotBlank()) output else null
}.getOrNull()

val resolvedVersionCode: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
    ?: gitCommand("rev-list", "--count", "HEAD")?.toIntOrNull()
    ?: 1

val resolvedVersionName: String = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() }
    ?: gitCommand("describe", "--tags", "--abbrev=0")?.removePrefix("v")
    ?: "0.1.0-dev"

data class ReleaseSigningData(
    val storeFile: File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String,
)

fun loadReleaseSigning(): ReleaseSigningData? {
    // Priority 1: CI environment variables
    val envPath = System.getenv("ANDROID_KEYSTORE_PATH")
    val envStorePass = System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val envAlias = System.getenv("ANDROID_KEY_ALIAS")
    val envKeyPass = System.getenv("ANDROID_KEY_PASSWORD")
    if (!envPath.isNullOrBlank() &&
        !envStorePass.isNullOrBlank() &&
        !envAlias.isNullOrBlank() &&
        !envKeyPass.isNullOrBlank()
    ) {
        val file = File(envPath)
        if (file.exists()) {
            return ReleaseSigningData(file, envStorePass, envAlias, envKeyPass)
        }
    }

    // Priority 2: Local keystore.properties in user's home folder (~/.xiaomitool-china/signing/)
    val localSigningDir = File(System.getProperty("user.home"), ".xiaomitool-china/signing")
    val propsFile = File(localSigningDir, "keystore.properties")
    if (propsFile.exists()) {
        val props = Properties().apply { propsFile.inputStream().use { load(it) } }
        val storePath = props.getProperty("storeFile")
        val storePass = props.getProperty("storePassword")
        val alias = props.getProperty("keyAlias")
        val keyPass = props.getProperty("keyPassword")
        if (!storePath.isNullOrBlank() &&
            !storePass.isNullOrBlank() &&
            !alias.isNullOrBlank() &&
            !keyPass.isNullOrBlank()
        ) {
            val file = File(storePath)
            if (file.exists()) {
                return ReleaseSigningData(file, storePass, alias, keyPass)
            }
        }
    }

    return null
}

val releaseSigningData = loadReleaseSigning()
val isReleaseBuildRequested = gradle.startParameter.taskNames.any { task ->
    task.contains("Release", ignoreCase = true)
}

if (isReleaseBuildRequested && releaseSigningData == null) {
    throw GradleException(
        """
        Release signing configuration is missing!
        Refusing to fall back to the debug key.
        Provide either:
          1) Environment variables: ANDROID_KEYSTORE_PATH, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, ANDROID_KEY_PASSWORD
          2) Local signing folder: %USERPROFILE%\.xiaomitool-china\signing\keystore.properties (run .\scripts\signing-init.ps1)
        """.trimIndent(),
    )
}

android {
    namespace = "io.github.intelgigabyte.xiaomitool"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.manhdung.xiaomitool"
        minSdk = 30
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "AUTH_REQUIRED", "false")
    }

    signingConfigs {
        create("release") {
            if (releaseSigningData != null) {
                storeFile = releaseSigningData.storeFile
                storePassword = releaseSigningData.storePassword
                keyAlias = releaseSigningData.keyAlias
                keyPassword = releaseSigningData.keyPassword
            }
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "/META-INF/BCKEY.*",
                "/META-INF/BC1024KE.*",
                "/META-INF/BC2048KE.*",
            )
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(project(":core:adb"))
    implementation(project(":core:server"))
    implementation(project(":core:installer"))
    implementation(project(":core:diagnostics"))
    implementation(project(":core:auth"))
    implementation(project(":feature:setup"))

    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
