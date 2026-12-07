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
        // Production by default. Set your agent: ./gradlew :example:installDebug -PsasanaAgentId=<your agent id>
        // Another Studio: -PsasanaStudioUrl=https://studio-dev.sasana.ai, or http://10.0.2.2:8787 for fixtures/server.py
        buildConfigField("String", "AGENT_ID", "\"${findProperty("sasanaAgentId") ?: "YOUR_AGENT_ID"}\"")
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
