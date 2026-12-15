import java.io.StringReader
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.secrets)
}

val havanaDateVersion: String =
  ZonedDateTime.now(ZoneId.of("America/Havana"))
    .format(DateTimeFormatter.ofPattern("yyMMdd"))

val buildVersionProp: String =
  (project.findProperty("appVersion") as? String)?.trim()?.takeIf { it.isNotBlank() }
    ?: System.getenv("APP_VERSION")?.trim()?.takeIf { it.isNotBlank() }
    ?: havanaDateVersion

val requestedAppVariant: String =
  (project.findProperty("appVariant") as? String)
    ?.trim()
    ?.lowercase()
    ?.takeIf { it == "movil" || it == "firetv" }
    ?: "firetv"

val releasesReadTokenProp: String =
  providers.gradleProperty("RELEASES_READ_TOKEN")
    .orElse(providers.environmentVariable("RELEASES_READ_TOKEN"))
    .orElse("")
    .get()
    .trim()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

fun resolveSecretValue(key: String): String {
  fun parseDotEnv(text: String?): String? {
    if (text.isNullOrBlank()) return null
    val props = Properties()
    props.load(StringReader(text))
    return props.getProperty(key)
      ?.trim()
      ?.removeSurrounding("\"")
      ?.removeSurrounding("'")
      ?.takeIf { it.isNotBlank() }
  }
  val fromDotEnv = parseDotEnv(
    providers.fileContents(rootProject.layout.projectDirectory.file(".env")).asText.orNull
  )
  val fromGradleProp = providers.gradleProperty(key).orNull?.trim()?.takeIf { it.isNotBlank() }
  val fromEnvVar = providers.environmentVariable(key).orNull?.trim()?.takeIf { it.isNotBlank() }
  val fromExample = parseDotEnv(
    providers.fileContents(rootProject.layout.projectDirectory.file(".env.example")).asText.orNull
  )
  return (fromDotEnv ?: fromGradleProp ?: fromEnvVar ?: fromExample ?: "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
}

val geminiApiKeyProp: String = resolveSecretValue("GEMINI_API_KEY")
val tmdbApiKeyProp: String = resolveSecretValue("TMDB_API_KEY")
  .takeUnless { it == "TMDB_API_KEY_DEFAULT_VALUE" }
  .orEmpty()

android {
  namespace = "cu.mitvplus.raat"
  compileSdk = 36

  defaultConfig {
    applicationId = "cu.mitvplus.raat"
    minSdk = 24
    targetSdk = 36
    versionCode = buildVersionProp.toIntOrNull() ?: havanaDateVersion.toInt()
    versionName = buildVersionProp

    buildConfigField("String", "APP_VARIANT", "\"$requestedAppVariant\"")
    buildConfigField("Boolean", "IS_MOBILE", (requestedAppVariant == "movil").toString())
    buildConfigField("String", "RELEASES_READ_TOKEN", "\"$releasesReadTokenProp\"")
    buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKeyProp\"")
    buildConfigField("String", "TMDB_API_KEY", "\"$tmdbApiKeyProp\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isDebuggable = false
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      ndk {
        abiFilters += listOf("armeabi-v7a", "arm64-v8a")
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }

  androidResources {
    localeFilters += listOf("es", "en")
  }

  lint {
    checkReleaseBuilds = false
    abortOnError = false
  }

  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }

  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
    resources {
      excludes += listOf(
        "META-INF/version-control-info.textproto",
        "META-INF/com/android/build/**",
        "META-INF/LICENSE*",
        "META-INF/NOTICE*",
        "META-INF/DEPENDENCIES",
        "META-INF/AL2.0",
        "META-INF/LGPL2.1",
        "DebugProbesKt.bin",
        "kotlin-tooling-metadata.json",
        "**/*.kotlin_builtins",
      )
    }
  }
}

secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
  ignoreList.add("GEMINI_API_KEY")
  ignoreList.add("TMDB_API_KEY")
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.coil.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)
  implementation(libs.media3.exoplayer)
  implementation(libs.media3.exoplayer.hls)
  implementation(libs.media3.datasource.okhttp)
  implementation(libs.media3.ui)
  implementation(libs.media3.ffmpeg.decoder)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
}
