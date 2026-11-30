plugins {
    id("com.android.library")
    kotlin("android")
    id("com.google.devtools.ksp")
}
android {
    namespace = "homebudget.database"
    compileSdk = 35
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    api("androidx.room:room-runtime:2.7.1")
    api("androidx.room:room-ktx:2.7.1")
    api("net.zetetic:sqlcipher-android:4.8.0")
    ksp("androidx.room:room-compiler:2.7.1")
}
