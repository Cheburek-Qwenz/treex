import com.android.build.api.artifact.SingleArtifact
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.qwenz.treex"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.qwenz.treex"
        minSdk = 31
        targetSdk = 36
        versionCode = 12
        versionName = "0.10.0"
    }
    // A stable key lets a new build install over the old one. CI passes it in from a secret;
    // without one, Android's own temporary debug key is used.
    val keystore = System.getenv("SIGNING_KEYSTORE")?.let(::file)?.takeIf { it.isFile }
        ?: rootProject.file("debug.keystore").takeIf { it.isFile }
    signingConfigs {
        if (keystore != null) getByName("debug") {
            storeFile = keystore
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

// Glasmio's AAR carries every SF Symbol. Repackage only the ones that are actually drawn.
val symbolCatalog = configurations.create("symbolCatalog") {
    isCanBeConsumed = false
    isTransitive = false
}

abstract class SlimSymbols @Inject constructor(
    private val files: FileSystemOperations,
    private val exec: ExecOperations,
) : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val merged: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.NONE)
    abstract val catalog: ConfigurableFileCollection
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val packager: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: DirectoryProperty
    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun slim() {
        files.sync {
            from(merged)
            into(output)
            exclude("glasmio/sfcompose/**")
        }
        val tools = packager.get().asFile
        exec.exec {
            commandLine(
                "python3", "-B", tools.resolve("package_sfcompose.py").path,
                "--catalog", catalog.singleFile.path,
                "--font-catalog", tools.resolve("SfSymbolCatalog.kt").path,
                "--source", sources.get().asFile.path,
                "--source", tools.resolve("library").path,
                "--output", output.get().asFile.path,
            )
        }
    }
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar(Char::uppercase)
    val slim = tasks.register<SlimSymbols>("slim${name}Symbols") {
        catalog.from(symbolCatalog)
        packager.set(rootProject.layout.projectDirectory.dir("tools/sfcompose"))
        sources.set(layout.projectDirectory.dir("src/main"))
    }
    variant.artifacts.use(slim)
        .wiredWithDirectories(SlimSymbols::merged, SlimSymbols::output)
        .toTransform(SingleArtifact.ASSETS)
}

dependencies {
    add(symbolCatalog.name, "io.github.nevodev:sfcompose-catalog:0.1.2:build-data@zip")
    implementation("io.github.neoruaa.glasmio:glasmio-scaffold:0.1.7")
    implementation("io.github.neoruaa.glasmio:glasmio-preference:0.1.7")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation("junit:junit:4.13.2")
}
