import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

val robolectricSdk34 by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val robolectricSdk35 by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

android {
    namespace = "com.garan.drytoast"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.garan.drytoast"
        minSdk = 29
        targetSdk = 37
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Omit Google Play's encrypted dependency blob for clean F-Droid / IzzyOnDroid APKCheck
    // and reproducible APK builds.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        val keystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
        val storePasswordEnv = System.getenv("SIGNING_STORE_PASSWORD")
        val keyAliasEnv = System.getenv("SIGNING_KEY_ALIAS")
        val keyPasswordEnv = System.getenv("SIGNING_KEY_PASSWORD")
        if (!keystorePath.isNullOrBlank() &&
            !storePasswordEnv.isNullOrBlank() &&
            !keyAliasEnv.isNullOrBlank() &&
            !keyPasswordEnv.isNullOrBlank()
        ) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = storePasswordEnv
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val requireReleaseSigning = System.getenv("REQUIRE_RELEASE_SIGNING") == "true"
            val releaseSigningConfig = signingConfigs.findByName("release")
            if (requireReleaseSigning && releaseSigningConfig == null) {
                throw GradleException(
                    "REQUIRE_RELEASE_SIGNING=true but release signing credentials are missing or incomplete.",
                )
            }
            signingConfig = releaseSigningConfig ?: signingConfigs.getByName("debug")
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

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.inputs.files(robolectricSdk34, robolectricSdk35)
            val depsPropsFile = layout.buildDirectory.file("robolectric/${it.name}-deps.properties")
            it.jvmArgumentProviders.add(
                CommandLineArgumentProvider {
                    val file = depsPropsFile.get().asFile
                    file.parentFile.mkdirs()
                    val props = Properties()
                    listOf(robolectricSdk34, robolectricSdk35)
                        .flatMap { cfg -> cfg.resolvedConfiguration.resolvedArtifacts }
                        .forEach { artifact ->
                            val id = artifact.moduleVersion.id
                            props.setProperty("${id.group}:${id.name}:${id.version}", artifact.file.absolutePath)
                        }
                    file.outputStream().use { out -> props.store(out, null) }
                    listOf("-Drobolectric-deps.properties=${file.absolutePath}")
                },
            )
            val recordScreenshots = project.findProperty("roborazzi.test.record") == "true"
            if (recordScreenshots) {
                it.systemProperty("roborazzi.test.record", "true")
                it.systemProperty("roborazzi.record", "true")
            } else {
                it.systemProperty("roborazzi.test.verify", "true")
            }
        }
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose_stability.conf"))
}

abstract class CopyAppDummyApkTask : DefaultTask() {
    @get:InputFile
    abstract val apkFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = outputDir.get().file("dummy-app.apk").asFile
        apkFile.get().asFile.copyTo(target, overwrite = true)
    }
}

val copyDummyApkForAppAndroidTest =
    tasks.register<CopyAppDummyApkTask>("copyDummyApkForAppAndroidTest") {
        dependsOn(":fixtures:dummy-app:assembleDebug")
        apkFile.set(
            project(":fixtures:dummy-app").layout.buildDirectory.file("outputs/apk/debug/dummy-app-debug.apk"),
        )
        outputDir.set(layout.buildDirectory.dir("generated/dummy-apk-assets"))
    }

androidComponents {
    onVariants { variant ->
        variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(
            copyDummyApkForAppAndroidTest,
            CopyAppDummyApkTask::outputDir,
        )
    }
}

// Temporary: Host machine runs OpenJDK 25 (class major version 69).
// Robolectric 4.14 bundles ASM 9.6 which only supports up to Java 22.
// Scoped strictly to unit tests; remove once Robolectric bundles ASM >= 9.7+ or on standard JDK 17/21 CI.
configurations.matching { it.name.contains("UnitTest") }.all {
    resolutionStrategy {
        force(
            "org.ow2.asm:asm:9.10.1",
            "org.ow2.asm:asm-commons:9.10.1",
        )
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.window)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.camera.core) {
        exclude(group = "androidx.appcompat")
    }
    implementation(libs.androidx.camera.camera2) {
        exclude(group = "androidx.appcompat")
    }
    implementation(libs.androidx.camera.lifecycle) {
        exclude(group = "androidx.appcompat")
    }
    implementation(libs.androidx.camera.compose) {
        exclude(group = "androidx.appcompat")
    }
    implementation(libs.zxing.core)
    baselineProfile(project(":benchmark"))

    // Jetpack Compose BOM
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // LeakCanary embedded in debug builds for early leak detection
    debugImplementation(libs.leakcanary.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.datastore.preferences)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.window.testing)
    testImplementation(libs.robolectric)
    robolectricSdk34(libs.robolectric.android.all.sdk34)
    robolectricSdk35(libs.robolectric.android.all.sdk35)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)

    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
