plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "ai.sasana.chat.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "ai.sasana.chat.example"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // Dev environment by default. Override: ./gradlew :example:installDebug -PsasanaAgentId=… -PsasanaStudioUrl=http://10.0.2.2:8787
        buildConfigField("String", "AGENT_ID", "\"${findProperty("sasanaAgentId") ?: "bd814f9d-3f35-4908-ae33-f47dcffa1659"}\"")
        buildConfigField("String", "STUDIO_URL", "\"${findProperty("sasanaStudioUrl") ?: ""}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // The example is never published; sign release builds with the debug key so CI can build them.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":chat-sdk"))
}
