import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val repository = rootProject.layout.projectDirectory.dir("../..")
val nativeAar = rootProject.layout.buildDirectory.file("portable/byr-core.aar")
layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("app"))

android {
    namespace = "cn.byr.bbs.byrclient"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "cn.byr.bbs.byrclient"
        minSdk = 24
        targetSdk = 36
        versionName = providers.environmentVariable("BYR_ANDROID_VERSION").orElse("0.6.4").get()
        versionCode = providers.environmentVariable("BYR_ANDROID_VERSION_CODE").orElse("60400").get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "backend"
    productFlavors {
        create("forum") {
            dimension = "backend"
            ndk.abiFilters += "arm64-v8a"
            buildConfigField("String", "FORUM_BASE_URL", "\"\"")
        }
        create("e2e") {
            dimension = "backend"
            applicationIdSuffix = ".e2e"
            versionNameSuffix = "-e2e"
            buildConfigField("String", "FORUM_BASE_URL", "\"http://127.0.0.1:17462\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release").withFlavor("backend" to "e2e")) {
        it.enable = false
    }
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

val buildForumCore by tasks.registering(Exec::class) {
    workingDir(repository.asFile)
    inputs.dir(repository.dir("core"))
    inputs.dir(repository.dir("tools/cmd/android-aar"))
    inputs.files(repository.file("tools/go.mod"), repository.file("go.work"), repository.file(".go-version"))
    outputs.file(nativeAar)
    commandLine("go", "run", "./tools/cmd/android-aar", "-o", nativeAar.get().asFile.absolutePath)
    doFirst {
        if (System.getenv("ANDROID_HOME").isNullOrEmpty()) {
            environment("ANDROID_HOME", androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath)
        }
        if (System.getenv("JAVA_HOME").isNullOrEmpty()) {
            environment("JAVA_HOME", System.getProperty("java.home"))
        }
    }
}

val forumAssets by tasks.registering(Sync::class) {
    from(repository.dir("core/resources/em")) { into("em") }
    from(repository.file("core/resources/fonts/LICENSE")) { rename { "FONT-LICENSE.txt" } }
    into(layout.buildDirectory.dir("forum-assets"))
}

android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("forum-assets"))
tasks.named("preBuild") { dependsOn(forumAssets) }

dependencies {
    implementation(files(nativeAar).builtBy(buildForumCore))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
