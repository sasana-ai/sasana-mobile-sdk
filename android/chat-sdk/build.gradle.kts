plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
    signing
}

// One version for both SDKs: the repo's VERSION file.
val sdkVersion = rootProject.file("../VERSION").readText().trim()

group = "ai.sasana"
version = sdkVersion

android {
    namespace = "ai.sasana.chat"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SDK_VERSION", "\"$sdkVersion\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.junit)
    // Real org.json for JVM unit tests (android.jar only has stubs).
    testImplementation(libs.json)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "ai.sasana"
            artifactId = "chat-sdk"
            version = sdkVersion
            afterEvaluate { from(components["release"]) }
            pom {
                name.set("Sasana Chat SDK")
                description.set("Sasana AI chat for Android apps.")
                url.set("https://github.com/sasana-ai/sasana-mobile-sdk")
                licenses {
                    // The repo's LICENSE at this release's tag, so the published POM never points at a
                    // later version of the license.
                    license {
                        name.set("Sasana Chat SDK License")
                        url.set("https://github.com/sasana-ai/sasana-mobile-sdk/blob/v$sdkVersion/LICENSE")
                        distribution.set("repo")
                    }
                }
                developers {
                    developer {
                        id.set("sasana")
                        name.set("Sasana AI")
                        url.set("https://sasana.ai")
                    }
                }
                scm {
                    url.set("https://github.com/sasana-ai/sasana-mobile-sdk")
                    connection.set("scm:git:https://github.com/sasana-ai/sasana-mobile-sdk.git")
                }
            }
        }
    }
    repositories {
        // Signed bundle for the Central Portal upload (scripts/upload-maven-central.sh).
        maven {
            name = "staging"
            url = uri(layout.buildDirectory.dir("staging-repo"))
        }
    }
}

signing {
    val key = findProperty("signingInMemoryKey") as String?
    val password = findProperty("signingInMemoryKeyPassword") as String?
    isRequired = key != null
    if (key != null) {
        useInMemoryPgpKeys(key, password)
        sign(publishing.publications["release"])
    }
}
