import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
}

val gdx = "1.14.2"
val leaderboardUrl = providers.gradleProperty("leaderboardUrl")
    .orElse(providers.environmentVariable("LEADERBOARD_URL"))
    .getOrElse("https://super-drift-leaderboard.superdrift.workers.dev").trim().trimEnd('/')
require(leaderboardUrl.isEmpty() || leaderboardUrl.matches(Regex("https://[a-zA-Z0-9.-]+"))) {
    "leaderboardUrl must be an HTTPS origin without a path"
}
val abi = providers.gradleProperty("abi").getOrElse("arm64-v8a")
check(abi in setOf("arm64-v8a", "x86_64"))
val gdxNatives = configurations.create("gdxNatives")
abstract class ExtractGdx : DefaultTask() {
    @get:InputFiles abstract val jars: ConfigurableFileCollection
    @get:Input abstract val cpu: Property<String>
    @get:OutputDirectory abstract val output: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val fs: FileSystemOperations

    @TaskAction fun extract() {
        fs.sync {
            into(output)
            from(archives.zipTree(jars.singleFile)) {
                include("libgdx.so")
                into(cpu.get())
            }
        }
    }
}

androidComponents.onVariants { variant ->
    val nativeTask = tasks.register<ExtractGdx>("extractGdx" + variant.name.replaceFirstChar { it.uppercase() }) {
        jars.from(gdxNatives)
        cpu.set(abi)
    }
    variant.sources.jniLibs!!.addGeneratedSourceDirectory(nativeTask, ExtractGdx::output)
}

android {
    buildFeatures { buildConfig = true }
    namespace = "com.genius.superdrift3d"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "com.genius.superdrift3d"
        minSdk = 24
        targetSdk = 37
        versionCode = 6
        versionName = "1.0"
        buildConfigField("String", "LEADERBOARD_URL", "\"$leaderboardUrl\"")
        ndk { abiFilters += abi }
    }
    sourceSets["main"].apply {
        java.directories += "src/launcher/java"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Local test builds only. Never ship the machine's debug certificate.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    packaging {
        // Trade 163,888 bytes of installed arm64 storage for a smaller standalone APK.
        jniLibs.useLegacyPackaging = !providers.gradleProperty("directNative").isPresent
        // No GWT, parser sources, default font, ModelBatch, coroutine debugging or Kotlin reflection.
        resources.excludes += setOf(
            "com/badlogic/gdx.gwt.xml", "com/badlogic/gdx/utils/*.rl",
            "com/badlogic/gdx/graphics/g3d/**/*.glsl", "com/badlogic/gdx/utils/lsans-15.*",
            "DebugProbesKt.bin", "kotlin/**/*.kotlin_builtins"
        )
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("com.badlogicgames.gdx:gdx:$gdx")
    implementation("com.badlogicgames.gdx:gdx-backend-android:$gdx")
    gdxNatives("com.badlogicgames.gdx:gdx-platform:$gdx:natives-$abi")
    testImplementation(libs.junit)
    // The device supplies org.json. Android's local JVM stubs cannot parse responses.
    testImplementation(libs.json)
}


val checkAssets = tasks.register("checkGameAssets") {
    val manifest = layout.projectDirectory.file("runtime-assets.csv").asFile
    val assets = layout.projectDirectory.dir("src/main/assets").asFile
    inputs.file(manifest)
    inputs.dir(assets)
    doLast {
        val expected = manifest.readLines().drop(1).associate { line ->
            val (path, bytes, sha) = line.split(',')
            path to (bytes.toLong() to sha)
        }
        val actual = assets.walkTopDown().filter { it.isFile }.associateBy { it.relativeTo(assets).invariantSeparatorsPath }
        check(expected.keys == actual.keys) {
            "Missing assets: ${expected.keys - actual.keys}, unexpected: ${actual.keys - expected.keys}"
        }
        val digest = MessageDigest.getInstance("SHA-256")
        actual.forEach { (name, file) ->
            val hash = digest.digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            check(expected[name] == (file.length() to hash)) { "Changed asset: $name" }
        }
    }
}
tasks.named("preBuild") { dependsOn(checkAssets) }
