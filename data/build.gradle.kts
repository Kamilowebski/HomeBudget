plugins {
    id("com.android.library")
    kotlin("android")

}
android {
    namespace = "homebudget.data"
    compileSdk = 35
    defaultConfig { minSdk = 29 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(project(":database"))
    api(project(":domain"))
    implementation(project(":sync"))
    api(project(":security"))
}
dependencies { implementation(project(":network")) }
