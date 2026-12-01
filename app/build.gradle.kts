import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.util.Properties
import java.io.FileInputStream
import java.io.File

fun readKeyFromFallback(rootDir: File, keyName: String): String {
  val candidates = listOf(
    File(rootDir, ".env"),
    File(rootDir, "app/.env"),
    File(".env"),
    File("app/.env"),
    File(rootDir, ".env.example")
  )
  for (target in candidates) {
    if (target.exists()) {
      val props = Properties()
      try {
        FileInputStream(target).use { stream ->
          props.load(stream)
          val value = props.getProperty(keyName)
          if (!value.isNullOrBlank()) {
            return value
          }
        }
      } catch (_: Exception) {}
    }
  }
  return ""
}

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.rimontpay.mctfsk"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    // Resolve Supabase publishable key directly from build environment with fallback to properties files
    val envKey = System.getenv("SUPABASE_ANON_KEY")
    val resolvedSupabaseKey = if (!envKey.isNullOrBlank()) {
      envKey
    } else {
      readKeyFromFallback(rootDir, "SUPABASE_ANON_KEY")
    }.trim().removeSurrounding("\"")

    val envUrl = System.getenv("SUPABASE_URL")
    val resolvedSupabaseUrl = if (!envUrl.isNullOrBlank()) {
      envUrl
    } else {
      val fallback = readKeyFromFallback(rootDir, "SUPABASE_URL")
      if (fallback.isNotBlank()) fallback else "https://idslagsjakkuoapejrtx.supabase.co"
    }.trim().removeSurrounding("\"")

    buildConfigField("String", "SUPABASE_ANON_KEY", "\"$resolvedSupabaseKey\"")
    buildConfigField("String", "SUPABASE_URL", "\"$resolvedSupabaseUrl\"")

    // Security: Do NOT inject private server credentials into client APK
    buildConfigField("String", "FLUTTERWAVE_SECRET_KEY", "\"\"")
    buildConfigField("String", "VTPASS_SECRET_KEY", "\"\"")
  }

  signingConfigs {
    create("release") {
      val defaultKeystore = "${rootDir}/debug.keystore"
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: if (file("${rootDir}/my-upload-key.jks").exists()) "${rootDir}/my-upload-key.jks" else defaultKeystore
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD") ?: "android"
      keyAlias = System.getenv("KEY_ALIAS") ?: if (keystorePath == defaultKeystore) "androiddebugkey" else "upload"
      keyPassword = System.getenv("KEY_PASSWORD") ?: "android"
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
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug { signingConfig = signingConfigs.getByName("debugConfig") }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  sourceSets {
    getByName("debug").assets.srcDirs("$projectDir/schemas")
    getByName("test").assets.srcDirs("$projectDir/schemas")
    getByName("androidTest").assets.srcDirs("$projectDir/schemas")
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.maxHeapSize = "2048m"
        it.forkEvery = 1L
      }
    }
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
// Cache invalidation trigger: v3
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  // Ignore keys handled directly or that contain private server credentials
  ignoreList.add("SUPABASE_ANON_KEY")
  ignoreList.add("SUPABASE_URL")
  ignoreList.add("FLUTTERWAVE_SECRET_KEY")
  ignoreList.add("VTPASS_SECRET_KEY")
  ignoreList.add("DATABASE_URL")
  ignoreList.add("API_BASE_URL")
  ignoreList.add("ENCRYPTION_KEY_ALIAS")
  ignoreList.add("FLUTTERWAVE_PUBLIC_KEY")
  ignoreList.add("FLUTTERWAVE_ENCRYPTION_KEY")
  ignoreList.add("VTPASS_API_KEY")
  ignoreList.add("VTPASS_PUBLIC_KEY")
}

tasks.register("verifySupabasePublishableKey") {
  description = "Fails build if SUPABASE_ANON_KEY is missing or contains placeholder"
  doLast {
    val envKey = System.getenv("SUPABASE_ANON_KEY")
    val key = if (!envKey.isNullOrBlank()) {
      envKey
    } else {
      readKeyFromFallback(rootDir, "SUPABASE_ANON_KEY")
    }.trim().removeSurrounding("\"")

    if (key.isBlank() || key.contains("placeholder", ignoreCase = true)) {
      throw GradleException(
        "BUILD FAILED: SUPABASE_ANON_KEY is missing or contains a placeholder. " +
        "Please configure a valid Supabase publishable key in Google AI Studio's Secrets panel."
      )
    }
  }
}

tasks.named("preBuild") {
  dependsOn("verifySupabasePublishableKey")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(platform(libs.supabase.bom))
  implementation(libs.supabase.auth)
  implementation(libs.supabase.postgrest)
  implementation(libs.supabase.realtime)
  implementation(libs.ktor.client.okhttp)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.androidx.biometric)
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Firebase Auth with Google Sign-In requires all of the following to be uncommented together.
  // If you are using Firebase Auth with other providers (e.g. Email/Password), you may only need
  // firebase-auth.
  // implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.androidx.room.testing)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  androidTestImplementation(libs.androidx.room.testing)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
