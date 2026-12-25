import java.io.File
import java.net.URI
import java.security.MessageDigest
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

val generatedBundledAssetsDir = layout.buildDirectory.dir("generated/bundled_assets")

/**
 * Builds clean-room embedded helper APKs (automotive RRO overlay + TTS/Search dependency stubs)
 * from XML sources in `rootProject/payloads/` using Android SDK `aapt2` + `apksigner`, and bundles
 * the SHA-256-verified Apache-2.0 Xiaomi-compatible microG Services (`app.revanced.android.gms`)
 * into `assets/payloads/` so XiaomiTool China works 100% offline with zero binary APKs committed to Git.
 */
val prepareBundledPayloads by tasks.registering {
    val payloadsSourceRoot = rootProject.file("payloads")
    inputs.dir(payloadsSourceRoot)
    outputs.dir(generatedBundledAssetsDir)

    doLast {
        val outPayloadsDir = generatedBundledAssetsDir.get().asFile.resolve("payloads").apply {
            deleteRecursively()
            mkdirs()
        }
        val workDir = layout.buildDirectory.get().asFile.resolve("tmp/payload_build").apply {
            deleteRecursively()
            mkdirs()
        }

        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val sdkDir = System.getenv("ANDROID_HOME")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: System.getenv("ANDROID_SDK_ROOT")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: rootProject.file("local.properties").takeIf { it.exists() }?.let { lp ->
                Properties().apply { lp.inputStream().use(::load) }.getProperty("sdk.dir")?.let(::File)
            }
            ?: File(System.getProperty("user.home"), if (isWindows) "AppData/Local/Android/Sdk" else "Android/Sdk")

        val buildToolsRoot = File(sdkDir, "build-tools")
        val latestBtDir = buildToolsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?.firstOrNull { File(it, if (isWindows) "aapt2.exe" else "aapt2").exists() }
            ?: throw GradleException("Could not locate Android SDK build-tools (aapt2) under $buildToolsRoot")

        val aapt2Bin = File(latestBtDir, if (isWindows) "aapt2.exe" else "aapt2").absolutePath
        val apksignerBin = File(latestBtDir, if (isWindows) "apksigner.bat" else "apksigner").absolutePath

        val platformsRoot = File(sdkDir, "platforms")
        val androidJar = File(platformsRoot, "android-36/android.jar").takeIf { it.exists() }
            ?: File(platformsRoot, "android-35/android.jar").takeIf { it.exists() }
            ?: platformsRoot.listFiles()
                ?.sortedByDescending { it.name }
                ?.map { File(it, "android.jar") }
                ?.firstOrNull { it.exists() }
            ?: throw GradleException("Could not locate android.jar under $platformsRoot")

        fun runTool(cmd: List<String>) {
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            if (code != 0) {
                throw GradleException("Tool failed (exit=$code): ${cmd.joinToString(" ")}\n$out")
            }
        }

        // Prepare signing keystore for helper APKs (uses release key if available, else ephemeral PKCS12)
        val helperSigning: ReleaseSigningData = releaseSigningData ?: run {
            val tempKs = File(workDir, "ephemeral_payload.p12")
            val pass = "xiaomitool_ephemeral_123"
            val javaHome = System.getProperty("java.home")
            val keytool = File(javaHome, if (isWindows) "bin/keytool.exe" else "bin/keytool").absolutePath
            runTool(
                listOf(
                    keytool, "-genkeypair", "-v",
                    "-keystore", tempKs.absolutePath,
                    "-storetype", "PKCS12",
                    "-storepass", pass,
                    "-keypass", pass,
                    "-alias", "payload",
                    "-keyalg", "RSA",
                    "-keysize", "2048",
                    "-validity", "10000",
                    "-dname", "CN=XiaomiTool Payload,O=ManhDung,C=VN",
                ),
            )
            ReleaseSigningData(tempKs, pass, "payload", pass)
        }

        fun compileCleanRoomApk(srcSubdir: String, outputFileName: String) {
            val srcDir = File(payloadsSourceRoot, srcSubdir)
            val manifest = File(srcDir, "AndroidManifest.xml")
            val resDir = File(srcDir, "res")
            val itemWork = File(workDir, srcSubdir).apply { mkdirs() }
            val unsignedApk = File(itemWork, "unsigned.apk")
            val signedApk = File(outPayloadsDir, outputFileName)

            val linkArgs = mutableListOf(
                aapt2Bin, "link",
                "-I", androidJar.absolutePath,
                "--manifest", manifest.absolutePath,
                "-o", unsignedApk.absolutePath,
            )

            if (resDir.exists()) {
                val compiledZip = File(itemWork, "compiled_res.zip")
                runTool(
                    listOf(
                        aapt2Bin, "compile",
                        "--dir", resDir.absolutePath,
                        "-o", compiledZip.absolutePath,
                    ),
                )
                linkArgs.add(compiledZip.absolutePath)
            }

            runTool(linkArgs)

            runTool(
                listOf(
                    apksignerBin, "sign",
                    "--ks", helperSigning.storeFile.absolutePath,
                    "--ks-pass", "pass:${helperSigning.storePassword}",
                    "--ks-key-alias", helperSigning.keyAlias,
                    "--key-pass", "pass:${helperSigning.keyPassword}",
                    "--v2-signing-enabled", "true",
                    "--v3-signing-enabled", "true",
                    "--out", signedApk.absolutePath,
                    unsignedApk.absolutePath,
                ),
            )
        }

        compileCleanRoomApk("aa-role-overlay", "xiaomitool-aa-role-overlay.apk")
        compileCleanRoomApk("tts-stub", "xiaomitool-tts-stub.apk")
        compileCleanRoomApk("velvet-stub", "xiaomitool-velvet-stub.apk")

        // Bundle SHA-256 verified Apache-2.0 Xiaomi-compatible microG Services (app.revanced.android.gms)
        val microgUrl = "https://github.com/ReVanced/GmsCore/releases/download/v0.3.13.2.250932/app.revanced.android.gms-250932004-hw-signed.apk"
        val expectedMicrogSha256 = "5445f21438c50c947ecf1d33f4357b2a640bfd77278631c6b9e859c0c14001e1"
        val cacheDir = File(System.getProperty("user.home"), ".xiaomitool-china/payload-cache").apply { mkdirs() }
        val cachedMicrog = File(cacheDir, "app.revanced.android.gms-250932004-hw-signed.apk")

        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        if (!cachedMicrog.exists() || !sha256Of(cachedMicrog).equals(expectedMicrogSha256, ignoreCase = true)) {
            logger.lifecycle("Downloading Apache-2.0 Xiaomi microG payload from $microgUrl ...")
            URI.create(microgUrl).toURL().openStream().use { input ->
                cachedMicrog.outputStream().use { output -> input.copyTo(output) }
            }
            val downloadedHash = sha256Of(cachedMicrog)
            if (!downloadedHash.equals(expectedMicrogSha256, ignoreCase = true)) {
                cachedMicrog.delete()
                throw GradleException("Bundled microG SHA-256 mismatch! Expected $expectedMicrogSha256, got $downloadedHash")
            }
        }

        cachedMicrog.copyTo(File(outPayloadsDir, "microg-xiaomi-gmscore.apk"), overwrite = true)
    }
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

    sourceSets {
        getByName("main") {
            assets.srcDir(generatedBundledAssetsDir)
        }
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

tasks.configureEach {
    if (name != "prepareBundledPayloads" &&
        (name.contains("Assets", ignoreCase = true) || name.contains("Lint", ignoreCase = true))
    ) {
        dependsOn(prepareBundledPayloads)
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
