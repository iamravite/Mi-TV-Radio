import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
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

val openWeatherApiKeyProp: String = run {
  val dotEnvFile = rootProject.file(".env")
  val fromDotEnv = if (dotEnvFile.exists()) {
    dotEnvFile.readLines()
      .asSequence()
      .map { it.trim() }
      .filter { it.isNotEmpty() && !it.startsWith("#") && it.startsWith("OPENWEATHER_API_KEY=") }
      .map { it.substringAfter("OPENWEATHER_API_KEY=").trim().trim('"', '\'') }
      .firstOrNull { it.isNotBlank() && it != "OPENWEATHER_API_KEY_DEFAULT_VALUE" }
  } else {
    null
  }
  val resolved = fromDotEnv
    ?: providers.gradleProperty("OPENWEATHER_API_KEY")
      .orElse(providers.environmentVariable("OPENWEATHER_API_KEY"))
      .orElse("")
      .get()
      .trim()
      .takeUnless { it == "OPENWEATHER_API_KEY_DEFAULT_VALUE" }
    ?: ""
  resolved.replace("\\", "\\\\").replace("\"", "\\\"")
}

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
    buildConfigField("String", "OPENWEATHER_API_KEY", "\"$openWeatherApiKeyProp\"")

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
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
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
        "META-INF/services/javax.script.ScriptEngineFactory",
        "DebugProbesKt.bin",
        "kotlin-tooling-metadata.json",
        "**/*.kotlin_builtins",
      )
    }
  }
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
  coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
  implementation(libs.jump3r)
  implementation(libs.newpipe.extractor)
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
