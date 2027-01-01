import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import java.time.Duration
import java.util.Properties
plugins {
    id("com.android.application") version "9.0.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}
val coverage = providers.gradleProperty("coverage").orNull
tasks.withType<Test>().configureEach {
    // A stuck run ends by itself. If normal runs get close to the limit, make them faster instead of raising it.
    timeout = Duration.ofMinutes(providers.gradleProperty("testMinutes").orElse("2").get().toLong())
    val integration = providers.gradleProperty("localIntegration").orElse("0").get()
    inputs.property("localIntegration",integration)
    environment("QH_INTEGRATION",integration)
    if(integration=="1") {
        require(providers.gradleProperty("questHoldLocal").orNull=="true") { "Integration requires a local build" }
        val port = providers.gradleProperty("relayPort").orElse("17841").get().toInt()
        require(port in 1..65535)
        systemProperty("questhold.test.port",port)
    }
    if(integration=="1") outputs.upToDateWhen { false }
    // The screen tour renders the real app without a device. It runs alone through .\q screens.
    val screens=providers.gradleProperty("screens").orNull
    if(screens==null && coverage!="screens") exclude("**/ScreenTest*") else {
        if (screens!=null) include("**/ScreenTest*")
        else filter {
            // Interactive preview entry points need a separate render plan.
            excludeTestsMatching("app.questhold.ScreenTest.look")
            excludeTestsMatching("app.questhold.ScreenTest.renderGuidePreviews")
            excludeTestsMatching("app.questhold.ScreenTest.tour")
        }
        if (coverage=="screens") testLogging.events("passed","failed")
        maxHeapSize="3g"
        environment("QH_SCREENS",screens ?: "coverage")
        if (screens!=null) systemProperty("robolectric.graphicsMode","NATIVE")
        // A later copy-only preview can run this same JUnit method directly.
        if (System.getenv("QH_GUIDE_PREVIEW_MODE") != null) {
            outputs.upToDateWhen { false }
            val runtime = rootProject.file(".tools/preview/runtime.txt")
            doFirst {
                runtime.parentFile.mkdirs()
                runtime.writeText(javaLauncher.get().executablePath.asFile.path + "\n" + classpath.asPath)
            }
        }
    }
}
val localRelay = providers.gradleProperty("questHoldLocal").orNull == "true"
val config = Properties().apply {
    if (!localRelay) rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
android {
    namespace = "app.questhold"
    compileSdk = 35
    testCoverage.jacocoVersion = "0.8.15"
    buildTypes.getByName("debug") {
        enableUnitTestCoverage = coverage!=null
    }
    defaultConfig {
        applicationId = "app.questhold"
        minSdk = 28
        targetSdk = 35
        versionCode = 163
        versionName = "0.16.8"
        if (!localRelay) {
            val resources = mapOf("google_app_id" to "FIREBASE_APP_ID",
                "google_api_key" to "FIREBASE_API_KEY", "project_id" to "FIREBASE_PROJECT_ID",
                "gcm_defaultSenderId" to "FIREBASE_SENDER_ID")
            for ((name, key) in resources) {
                val value = config.getProperty(key, "")
                require(value.isNotBlank()) { "Missing $key in local.properties. Use -PquestHoldLocal=true for local tests." }
                resValue("string", name, value)
            }
            require(config.getProperty("SUPABASE_URL","").startsWith("https://") &&
                config.getProperty("SUPABASE_PUBLISHABLE_KEY","").startsWith("sb_publishable_")) {
                "Missing Supabase URL or publishable key"
            }
        }
        for (key in listOf("SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY","FIREBASE_APP_ID","FIREBASE_PROJECT_ID","FIREBASE_SENDER_ID","FIREBASE_API_KEY")) {
            buildConfigField("String", key, "\""+config.getProperty(key,"")+"\"")
        }
    }
    buildFeatures { resValues = true; compose = true; buildConfig = true }
    testOptions.unitTests.isIncludeAndroidResources = true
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
    implementation("androidx.emoji2:emoji2-emojipicker:1.5.0")
    implementation("org.signal:libsignal-android:0.86.5")
    implementation("org.signal:libsignal-client:0.86.5")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}

if (coverage!=null) afterEvaluate {
    tasks.named<Test>("testDebugUnitTest") {
        // Robolectric loads app classes without a source location.
        extensions.configure<JacocoTaskExtension> {
            isIncludeNoLocationClasses = true
            includes = listOf("app.questhold.*")
        }
    }
}
