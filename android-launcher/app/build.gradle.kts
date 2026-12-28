plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

val workspace = projectDir.parentFile.parentFile
// Derive launcher path/catalog checks from the engine/preparer source constants.
val versionSource = providers.fileContents(rootProject.layout.projectDirectory.file("../crates/obsidian-core/src/version.rs")).asText.get()
val prepareSource = providers.fileContents(rootProject.layout.projectDirectory.file("../crates/obsidian-prepare/src/lib.rs")).asText.get()
val minecraftVersion = Regex("""(?m)^pub const VERSION_ID: &str = "([^"]+)";\r?$""")
  .find(versionSource)?.groupValues?.get(1) ?: error("Missing engine VERSION_ID")
val preparedResourceSchema = Regex("""(?m)^pub const SCHEMA: i64 = ([0-9]+);\r?$""")
  .find(prepareSource)?.groupValues?.get(1)?.toInt() ?: error("Missing preparer SCHEMA")
val msaClientId = providers.environmentVariable("OBSIDIAN_MSA_CLIENT_ID")
  .orElse("95ecb352-187f-49cd-ad25-fac52d9a03cd").get()
val buildAbi = providers.environmentVariable("OBSIDIAN_ANDROID_ABI").orElse("arm64-v8a").get()
val buildMinSdk = providers.environmentVariable("OBSIDIAN_ANDROID_MIN_SDK")
  .map(String::toInt).orElse(26)
val releaseRepository = providers.environmentVariable("OBSIDIAN_GITHUB_REPOSITORY")
  .orElse("Gruktoolz/obsidian-better-together").get()
val reportsEndpoint = providers.environmentVariable("OBSIDIAN_REPORTS_ENDPOINT")
  .orElse("https://script.google.com/macros/s/AKfycbzjuPsZTVQo6EJoZZrhPkoPhakqUoK-877ws3ouuQqh9LgKCF_lAkzo1VnVIRlxH-Yo/exec").get()
// Dirección del anuncios.json de la página oficial (HTTPS).
val announcementsUrl = providers.environmentVariable("OBSIDIAN_ANNOUNCEMENTS_URL").orElse("https://obsidianbt.pages.dev/anuncios.json").get()
val releaseStoreFile = providers.environmentVariable("OBSIDIAN_RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("OBSIDIAN_RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("OBSIDIAN_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("OBSIDIAN_RELEASE_KEY_PASSWORD").orNull
val hasReleaseSigning = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }
val nativeLibraryDir = layout.projectDirectory.dir("src/main/jniLibs/$buildAbi").asFile
val buildObsidianNative by tasks.registering(Exec::class) {
  workingDir = workspace
  commandLine("bash", "tools/android.sh", "native-lib", nativeLibraryDir.absolutePath)
}

// Third-party licenses (third_party/licenses/) ship inside the APK too.
val thirdPartyLicenses by tasks.registering(Sync::class) {
  from(rootProject.file("../third_party/licenses"))
  into(layout.buildDirectory.dir("generated/thirdPartyLicenses/third_party_licenses"))
}

tasks.named("preBuild").configure { dependsOn(buildObsidianNative, thirdPartyLicenses) }

android {
  namespace = "dev.obsidianreborn.android"
  compileSdk = 36

  defaultConfig {
    // El mismo paquete que la versión publicada (dev.obsidian.android.debug, con el sufijo de abajo) y la misma firma: así se instala encima.
    applicationId = "dev.obsidian.android"
    ndk { abiFilters += buildAbi }
    minSdk = buildMinSdk.get()
    targetSdk = 36
    versionCode = 16777961
    versionName = "0.7.0-beta.5"
    buildConfigField("String", "MINECRAFT_VERSION", "\"$minecraftVersion\"")
    buildConfigField("int", "PREPARED_RESOURCE_SCHEMA", preparedResourceSchema.toString())
    buildConfigField("String", "MSA_CLIENT_ID", "\"${msaClientId.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    buildConfigField("String", "UPDATE_REPOSITORY", "\"${releaseRepository.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    buildConfigField("String", "ANNOUNCEMENTS_URL", "\"${announcementsUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    buildConfigField("String", "BUILD_ABI", "\"${buildAbi.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    buildConfigField("String", "REPORTS_ENDPOINT", "\"${reportsEndpoint.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
  }

  signingConfigs {
    getByName("debug") {
      storeFile = rootProject.file("../.local/android-debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
    create("obsidianRelease") {
      if (hasReleaseSigning) {
        storeFile = file(releaseStoreFile!!)
        storePassword = releaseStorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
      }
    }
  }

  buildTypes {
    debug {
      // Keep local test builds side by side with the separately signed
      // distributable app so installing a debug build never erases its data.
      applicationIdSuffix = providers.environmentVariable("OBSIDIAN_ANDROID_DEBUG_SUFFIX")
        .orElse(".debug").get()
      // The build players test on: shrunk like release (dex 35 MB -> a few MB).
      // The distributable is not debuggable (ART runs it optimized and `run-as` cannot read its data);
      // development builds set OBSIDIAN_DEBUGGABLE=1. Same package and key: updates are unaffected.
      isDebuggable = providers.environmentVariable("OBSIDIAN_DEBUGGABLE").orNull == "1"
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      if (hasReleaseSigning) signingConfig = signingConfigs.getByName("obsidianRelease")
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    isCoreLibraryDesugaringEnabled = true
  }

  testOptions {
    unitTests.isIncludeAndroidResources = true
    unitTests.all {
      it.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.security=ALL-UNNAMED",
        "--add-opens=java.base/java.text=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED")
      it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  // Already xz: the APK must not deflate it again.
  androidResources { noCompress += "xz" }

  packaging {
    resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Libraries stay inside the APK (stored, page-aligned) and load from there: no
    // second, extracted copy on the phone.
    jniLibs {
      useLegacyPackaging = false
      pickFirsts += listOf("**/libbytehook.so")
    }
  }

  sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/thirdPartyLicenses").get().asFile)
  // obsidian:hook controles-perfiles - the profile editor lives in src/main/kotlin/dev/obsidianreborn/controles/.
  // What 26.3 needs that Mojang does not publish (tools/prepare_android_resources.py,
  // ~4 MB); the rest downloads from Mojang on the phone. Kept out of git.
  val resourcePack = rootProject.file("../.local/android/resource-pack/assets")
  if (resourcePack.isDirectory) sourceSets.getByName("main").assets.srcDir(resourcePack)
}

tasks.configureEach {
  if (name == "assembleRelease" || name == "bundleRelease") {
    doFirst {
      check(hasReleaseSigning) {
        "Falta configurar el keystore estable de Obsidian con OBSIDIAN_RELEASE_STORE_FILE, OBSIDIAN_RELEASE_STORE_PASSWORD, OBSIDIAN_RELEASE_KEY_ALIAS y OBSIDIAN_RELEASE_KEY_PASSWORD."
      }
    }
  }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
  compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

// Fondo de Jugar horneado al compilar (gradación, bloom, recortes, niebla, logo): el
// teléfono sólo decodifica PNG. Las fuentes viven en design-reference/ y no entran al APK.
val bakePlayBackground = tasks.register<BakePlayBackgroundTask>("bakePlayBackground") {
  layersDir.set(rootProject.layout.projectDirectory.dir("../design-reference/home-panel/layers"))
  logoFile.set(rootProject.layout.projectDirectory.file("../design-reference/brand/obsidian-logo.png"))
  outputDir.set(layout.buildDirectory.dir("generated/playBackground/res"))
}

androidComponents {
  onVariants { variant ->
    variant.sources.res?.addGeneratedSourceDirectory(bakePlayBackground, BakePlayBackgroundTask::outputDir)
  }
}

dependencies {
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
  implementation(project(":obsidian-ui-kit"))
  implementation("androidx.work:work-runtime:2.12.0")
  // obsidian:hook usuarios - Google Block Store: the installation id survives a reinstall.
  implementation("com.google.android.gms:play-services-auth-blockstore:16.4.0")
  // Block Store brings androidx.fragment 1.0.0: Lint needs 1.3.0 or later for the launcher's Activity Result APIs.
  implementation("androidx.fragment:fragment:1.8.7")
  // The Java engine's exit hook calls into ByteHook's Java side.
  implementation("com.bytedance:bytehook:1.0.10")
  // Unpacks the Java engine, shipped as one xz archive.
  implementation("org.tukaani:xz:1.10")
  testImplementation("androidx.work:work-testing:2.12.0")
  testImplementation(libs.junit)
  testImplementation("org.robolectric:robolectric:4.17")
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  implementation("androidx.compose.material:material-icons-core")
  debugImplementation(libs.androidx.compose.ui.tooling)
}
