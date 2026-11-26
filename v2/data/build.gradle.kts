import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val probeSqlCipherVersion = providers.gradleProperty("probeSqlCipherVersion").orElse(libs.versions.sqlcipher.probe)
val probeSqliteVersion = providers.gradleProperty("probeSqliteVersion").orElse(libs.versions.sqlite.probe)

kotlin {
    jvmToolchain(17)
    jvm()
    androidTarget {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":domain"))
            api(libs.room.runtime)
            implementation(libs.sqlite.bundled)
            api(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        androidInstrumentedTest.dependencies {
            implementation(libs.junit)
            implementation(libs.androidx.test.runner)
            implementation("net.zetetic:sqlcipher-android:${probeSqlCipherVersion.get()}")
            implementation("androidx.sqlite:sqlite:${probeSqliteVersion.get()}")
        }
        jvmTest.dependencies {
            implementation(libs.junit)
        }
    }
}

android {
    namespace = "moneyman.data"
    compileSdk = 35
    defaultConfig {
        minSdk = 23
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["probeCipherVersion"] = probeSqlCipherVersion.get()
    }
    sourceSets.getByName("androidTest").assets.srcDir("src/jvmTest/resources")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
}

room {
    schemaDirectory("$projectDir/schemas")
}
