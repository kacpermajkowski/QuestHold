import java.util.Properties
plugins {
    id("com.android.application") version "9.0.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}
tasks.withType<Test>().configureEach {
    val integration = providers.gradleProperty("localIntegration").orElse("0").get()
    inputs.property("localIntegration",integration)
    environment("QH_INTEGRATION",integration)
    if(integration=="1") outputs.upToDateWhen { false }
}
val localRelay = providers.gradleProperty("questHoldLocal").orNull == "true"
val config = Properties().apply {
    if (!localRelay) rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
android {
    namespace = "app.questhold"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.questhold"
        minSdk = 28
        targetSdk = 35
        versionCode = 13
        versionName = "0.7.0"
        for (key in listOf("SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY","FIREBASE_APP_ID","FIREBASE_PROJECT_ID","FIREBASE_SENDER_ID","FIREBASE_API_KEY")) {
            buildConfigField("String", key, "\""+config.getProperty(key,"")+"\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging.jniLibs {
        excludes += "**/libsignal_jni_testing.so"
        useLegacyPackaging = true
    }
    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a", "x86_64")
        isUniversalApk = false
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging.resources.excludes += setOf("libsignal_jni*.dylib","libsignal_jni*.so","signal_jni*.dll","**/*.dll","**/*.dylib","**/*.so")
}
dependencies {
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.signal:libsignal-android:0.86.5")
    implementation("org.signal:libsignal-client:0.86.5")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
}
