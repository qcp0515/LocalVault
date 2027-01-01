plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.localvault"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.localvault"
        minSdk = 28
        targetSdk = 36
        versionCode = 27
        versionName = "2.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("showcase") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".showcase"
            matchingFallbacks += "debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = false }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.sqlcipher)
    implementation(libs.sqlite)
    implementation(libs.coroutines.android)
    implementation(libs.datastore.preferences)
    implementation(libs.biometric)
    implementation(libs.fragment.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.coroutines.test)
}

// Fail the build if a transitive library ever adds network permission.
androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercaseChar() }
        val manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        val verify = tasks.register("verify${suffix}Offline") {
            inputs.file(manifest)
            doLast {
                val xml = manifest.get().asFile.readText()
                check(!xml.contains("android.permission.INTERNET")) { "Network permission is forbidden" }
                check(!xml.contains("android.permission.ACCESS_NETWORK_STATE")) { "Network state permission is forbidden" }
            }
        }
        tasks.matching { it.name == "assemble$suffix" || it.name == "lint$suffix" }.configureEach {
            finalizedBy(verify)
        }
    }
}

// K2 lint can index generated sources from both variants. Do not let it race a
// Hilt task replacing those files when Debug and Release are built together.
tasks.configureEach {
    if (name.startsWith("lintAnalyze") || name.startsWith("lintVitalAnalyze")) {
        mustRunAfter(tasks.matching { it.name.startsWith("hiltJavaCompile") })
    }
}

