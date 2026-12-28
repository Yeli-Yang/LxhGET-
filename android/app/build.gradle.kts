import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun escapeForBuildConfig(value: String): String {
    return value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
}

val configFile = rootProject.file("../config/project.config.json")
@Suppress("UNCHECKED_CAST")
val projectCfg = JsonSlurper().parseText(configFile.readText(Charsets.UTF_8)) as Map<String, Any?>

val cfgProjectId = (projectCfg["project_id"] as? String) ?: "lxh-solar-terms"
val cfgAppId = (projectCfg["android_application_id"] as? String) ?: "cn.yeliyang.lxhwallpaper"
val cfgDisplayName = (projectCfg["display_name"] as? String) ?: "嘿·节气"
val cfgShortName = (projectCfg["short_name"] as? String) ?: cfgDisplayName
val cfgTagline = (projectCfg["tagline"] as? String) ?: ""
val cfgCadence = (projectCfg["cadence"] as? String) ?: "solar_terms"
val cfgSiteUrl = ((projectCfg["site_url"] as? String) ?: "https://lxh.yeliyang.cn").trimEnd('/')
val cfgGithubUrl = (projectCfg["github_repo_url"] as? String) ?: ""
val cfgCopyright = (projectCfg["copyright_notice"] as? String) ?: ""
val cfgSigningFp = (projectCfg["signing_cert_sha256"] as? String) ?: ""

android {
    namespace = "cn.yeliyang.lxhwallpaper"
    compileSdk = 35

    defaultConfig {
        applicationId = cfgAppId
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.2.2"

        resValue("string", "app_name", cfgDisplayName)
        resValue("string", "app_short_name", cfgShortName)

        buildConfigField("String", "PROJECT_ID", "\"${escapeForBuildConfig(cfgProjectId)}\"")
        buildConfigField("String", "SITE_URL", "\"${escapeForBuildConfig(cfgSiteUrl)}\"")
        buildConfigField("String", "DISPLAY_NAME", "\"${escapeForBuildConfig(cfgDisplayName)}\"")
        buildConfigField("String", "SHORT_NAME", "\"${escapeForBuildConfig(cfgShortName)}\"")
        buildConfigField("String", "TAGLINE", "\"${escapeForBuildConfig(cfgTagline)}\"")
        buildConfigField("String", "CADENCE", "\"${escapeForBuildConfig(cfgCadence)}\"")
        buildConfigField("String", "GITHUB_REPO_URL", "\"${escapeForBuildConfig(cfgGithubUrl)}\"")
        buildConfigField("String", "COPYRIGHT_NOTICE", "\"${escapeForBuildConfig(cfgCopyright)}\"")
        buildConfigField("String", "SIGNING_CERT_SHA256", "\"${escapeForBuildConfig(cfgSigningFp)}\"")
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "DebugProbesKt.bin",
            )
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.json:json:20240303")
}
