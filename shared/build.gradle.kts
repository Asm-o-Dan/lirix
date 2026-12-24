plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.ksp)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.room.runtime)
                implementation(libs.sqlite.bundled)
            }
        }

        val jvmShared by creating {
            dependsOn(commonMain)
            dependencies {
                implementation("org.jsoup:jsoup:1.23.2")
                implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
                implementation("dev.esnault.wanakana:wanakana-core:1.1.1")
                implementation("com.github.houbb:pinyin:0.4.0")
                implementation("com.github.houbb:heaven:0.2.0")
                implementation("com.github.houbb:nlp-common:0.0.5")
            }
        }

        val androidMain by getting {
            dependsOn(jvmShared)
            dependencies {
            }
        }

        val desktopMain by getting {
            dependsOn(jvmShared)
            dependencies {
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.junit)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

android {
    namespace = "com.lirix.shared"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Language detection and the pack catalogue; the desktop target takes them from the source set itself.
    sourceSets["main"].resources.srcDir("src/jvmShared/resources")

    // Fonts of the interface; the desktop client carries its copies in desktopMain/resources.
    sourceSets["main"].res.srcDirs("src/androidMain/res")

    // KMP does not put commonTest resources on the Android unit-test classpath.
    sourceSets["test"].resources.srcDir("src/commonTest/resources")
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    add("kspAndroid", libs.room.compiler)
    add("kspDesktop", libs.room.compiler)
}


// Tool of the public rules repository lirix-rules (SPEC-RULES-HUB-01, task H7): the app's own rule
// parser, validator and index reader in one runnable jar, so the repository's CI checks rules with
// exactly the code the app runs. Only the rules package and the Kotlin libraries it needs go in.
tasks.register<Jar>("rulesCliJar") {
    group = "build"
    description = "Runnable jar of the rules catalogue tool (validate, index, sign, verify)"
    val main = kotlin.targets.getByName("desktop").compilations.getByName("main")
    dependsOn(main.compileTaskProvider)
    archiveFileName.set("lirix-rules-cli.jar")
    destinationDirectory.set(layout.buildDirectory.dir("rules-cli"))
    manifest { attributes["Main-Class"] = "com.lirix.app.rules.RulesCatalogKt" }
    from(main.output.classesDirs) { include("com/lirix/app/rules/**") }
    from({
        main.runtimeDependencyFiles!!.filter {
            it.name.startsWith("kotlin-stdlib") || it.name.startsWith("kotlinx-serialization-core") ||
                it.name.startsWith("kotlinx-serialization-json")
        }.map { zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/**", "**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
