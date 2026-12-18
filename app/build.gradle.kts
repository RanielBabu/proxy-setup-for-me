import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

val envKeystorePath = System.getenv("CLIPROXY_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val envKeystorePassword = System.getenv("CLIPROXY_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("CLIPROXY_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPassword = System.getenv("CLIPROXY_KEY_PASSWORD")?.takeIf { it.isNotBlank() }

val hasPropertiesSigning = keystorePropertiesFile.exists() &&
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all {
        !keystoreProperties.getProperty(it).isNullOrBlank()
    }

val hasEnvSigning = listOf(
    envKeystorePath,
    envKeystorePassword,
    envKeyAlias,
    envKeyPassword,
).all { it != null }

val useAutoLocalKeystore = !hasPropertiesSigning && !hasEnvSigning
val localKeystoreFile = layout.buildDirectory.file("signing/local-release.jks").get().asFile
val localStorePassword = "cliproxy-local-release"
val localKeyAlias = "cliproxy-release"
val localKeyPassword = "cliproxy-local-release"

android {
    namespace = "com.cliproxy.monitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cliproxy.monitor"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("release") {
            when {
                hasPropertiesSigning -> {
                    val configuredPath = keystoreProperties.getProperty("storeFile")
                    storeFile = rootProject.file(configuredPath)
                    storePassword = keystoreProperties.getProperty("storePassword")
                    keyAlias = keystoreProperties.getProperty("keyAlias")
                    keyPassword = keystoreProperties.getProperty("keyPassword")
                }
                hasEnvSigning -> {
                    storeFile = file(checkNotNull(envKeystorePath))
                    storePassword = checkNotNull(envKeystorePassword)
                    keyAlias = checkNotNull(envKeyAlias)
                    keyPassword = checkNotNull(envKeyPassword)
                }
                else -> {
                    storeFile = localKeystoreFile
                    storePassword = localStorePassword
                    keyAlias = localKeyAlias
                    keyPassword = localKeyPassword
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

if (useAutoLocalKeystore) {
    val ensureLocalReleaseKeystore by tasks.registering {
        val keystoreOutput = localKeystoreFile
        outputs.file(keystoreOutput)
        doLast {
            if (!keystoreOutput.exists()) {
                keystoreOutput.parentFile.mkdirs()
                val javaHome = System.getenv("JAVA_HOME")?.takeIf { it.isNotBlank() }
                    ?: System.getProperty("java.home")
                val isWindows = System.getProperty("os.name").lowercase().contains("win")
                val keytoolName = if (isWindows) "keytool.exe" else "keytool"
                val keytool = File(javaHome, "bin/$keytoolName")
                val process = ProcessBuilder(
                    keytool.absolutePath,
                    "-genkeypair",
                    "-v",
                    "-keystore", keystoreOutput.absolutePath,
                    "-storepass", localStorePassword,
                    "-alias", localKeyAlias,
                    "-keypass", localKeyPassword,
                    "-keyalg", "RSA",
                    "-keysize", "2048",
                    "-validity", "3650",
                    "-dname", "CN=CLIProxy Monitor Local, OU=Mobile, O=CLIProxy, L=Local, ST=Local, C=US",
                ).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                val exitCode = process.waitFor()
                if (exitCode != 0) {
                    throw GradleException("Failed to generate local release keystore (exit=$exitCode):\n$output")
                }
            }
        }
    }

    tasks.configureEach {
        if (name == "validateSigningRelease" || name == "packageRelease" || name == "signReleaseBundle") {
            dependsOn(ensureLocalReleaseKeystore)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
}
