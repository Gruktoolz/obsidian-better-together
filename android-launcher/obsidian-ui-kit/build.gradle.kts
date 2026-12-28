plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.compose.compiler)
}

val buildAbi = providers.environmentVariable("OBSIDIAN_ANDROID_ABI").orElse("arm64-v8a").get()
val buildMinSdk = providers.environmentVariable("OBSIDIAN_ANDROID_MIN_SDK")
  .map(String::toInt).orElse(26)

android {
  namespace = "dev.obsidian.uikit"
  compileSdk = 36

  defaultConfig {
    minSdk = buildMinSdk.get()
  }

  buildFeatures {
    compose = true
  }
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  api(libs.androidx.compose.ui)
  api(libs.androidx.compose.material3)
  implementation("androidx.compose.material:material-icons-core")
  implementation("androidx.collection:collection-ktx:1.5.0")
}
