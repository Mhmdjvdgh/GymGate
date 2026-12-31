import java.net.HttpURLConnection
import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
}

val faceModelFile = layout.projectDirectory.file("src/main/assets/intel0095_float32.tflite")
val downloadFaceModel by tasks.registering {
    outputs.file(faceModelFile)
    doLast {
        val target = faceModelFile.asFile
        if (target.exists() && target.length() > 1_000_000L) return@doLast
        target.parentFile.mkdirs()
        val modelUrl = URL("https://github.com/hugocornellier/face_detection_tflite/releases/download/models-v2/intel0095_float32.tflite")
        val connection = modelUrl.openConnection() as HttpURLConnection
        connection.setConnectTimeout(30000)
        connection.setReadTimeout(120000)
        val temporary = target.resolveSibling(target.name + ".part")
        connection.getInputStream().use { input ->
            temporary.outputStream().use { output -> input.copyTo(output) }
        }
        connection.disconnect()
        val bytes = temporary.readBytes()
        val valid = bytes.size > 1_000_000 && String(bytes.copyOfRange(4, 8), Charsets.US_ASCII) == "TFL3"
        if (!valid) {
            temporary.delete()
            throw GradleException("Downloaded face model is invalid (TFL3 header check failed).")
        }
        if (target.exists()) target.delete()
        if (!temporary.renameTo(target)) throw GradleException("Could not install face model asset.")
        logger.lifecycle("GymGate face model ready: " + target.length() + " bytes")
    }
}

val vazirmatnFonts = mapOf(
    "Vazirmatn-Regular.ttf" to "vazirmatn_regular.ttf",
    "Vazirmatn-Bold.ttf" to "vazirmatn_bold.ttf",
    "Vazirmatn-Black.ttf" to "vazirmatn_black.ttf"
)
val downloadVazirmatnFonts by tasks.registering {
    val fontDir = layout.projectDirectory.dir("src/main/res/font")
    outputs.files(vazirmatnFonts.values.map { fontDir.file(it) })
    doLast {
        val dir = fontDir.asFile
        dir.mkdirs()
        vazirmatnFonts.forEach { (sourceName, resourceName) ->
            val target = dir.resolve(resourceName)
            if (target.exists() && target.length() > 10_000L) return@forEach
            val url = URL("https://raw.githubusercontent.com/rastikerdar/vazirmatn/master/fonts/ttf/$sourceName")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 30000
            connection.readTimeout = 60000
            val temporary = dir.resolve("$resourceName.part")
            connection.inputStream.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
            connection.disconnect()
            if (temporary.length() < 10_000L) {
                temporary.delete()
                throw GradleException("Downloaded Vazirmatn font is invalid: $sourceName")
            }
            if (target.exists()) target.delete()
            if (!temporary.renameTo(target)) throw GradleException("Could not install font: $resourceName")
        }
        logger.lifecycle("Vazirmatn font family is ready.")
    }
}

tasks.named("preBuild").configure {
    dependsOn(downloadFaceModel, downloadVazirmatnFonts)
}

val signingKeystorePath = providers.environmentVariable("GYMGATE_KEYSTORE_PATH").orNull
    ?: (project.findProperty("gymgate.keystore.path") as String?)
val signingStorePassword = providers.environmentVariable("GYMGATE_KEYSTORE_PASSWORD").orNull
    ?: (project.findProperty("gymgate.keystore.password") as String?)
val signingKeyAlias = providers.environmentVariable("GYMGATE_KEY_ALIAS").orNull
    ?: (project.findProperty("gymgate.key.alias") as String?)
val signingKeyPassword = providers.environmentVariable("GYMGATE_KEY_PASSWORD").orNull
    ?: (project.findProperty("gymgate.key.password") as String?)
val signingKeystoreFile = signingKeystorePath?.takeIf { it.isNotBlank() }?.let { file(it) }
val requireStableSigning = providers.environmentVariable("GYMGATE_REQUIRE_SIGNING").orNull == "1"

if (requireStableSigning || !signingKeystorePath.isNullOrBlank()) {
    check(signingKeystoreFile != null && signingKeystoreFile.exists()) {
        "Stable signing keystore not found. Set GYMGATE_KEYSTORE_PATH to an existing keystore file."
    }
    check(!signingStorePassword.isNullOrBlank()) {
        "Stable signing store password is missing. Set GYMGATE_KEYSTORE_PASSWORD."
    }
    check(!signingKeyAlias.isNullOrBlank()) {
        "Stable signing key alias is missing. Set GYMGATE_KEY_ALIAS."
    }
    check(!signingKeyPassword.isNullOrBlank()) {
        "Stable signing key password is missing. Set GYMGATE_KEY_PASSWORD."
    }
}

android {
    namespace = "ir.gyminfo.gymgate"
    compileSdk = 35
    defaultConfig {
        applicationId = "ir.gyminfo.gymgate"
        minSdk = 23
        targetSdk = 35
        versionCode = 6
        versionName = "0.5.0"
    }
    signingConfigs {
        if (signingKeystoreFile != null) {
            create("gymgate") {
                storeFile = signingKeystoreFile
                storeType = "PKCS12"
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (signingKeystoreFile != null) {
                signingConfig = signingConfigs.getByName("gymgate")
            }
        }
    }
    androidResources { noCompress += "tflite" }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.systemProperty("robolectric.graphicsMode", "NATIVE")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("com.google.android.material:material:1.12.0")
    val cameraX = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraX")
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("org.tensorflow:tensorflow-lite:2.17.0")
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    kapt("androidx.room:room-compiler:$roomVersion")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
}
