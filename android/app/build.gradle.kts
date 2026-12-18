import com.android.ide.common.vectordrawable.Svg2Vector
import groovy.json.JsonSlurper
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Signing for Google Play (spec 9.1): the upload key lives outside the repository. CI decodes it from GitHub Secrets and
// sets these variables; on a computer without them a release build is simply left unsigned.
val uploadKeystore: String? = System.getenv("ETF_UPLOAD_KEYSTORE")

// The Supabase project's public (anon) key, read from the iPhone's one copy (App/Telemetry/UsageStats.swift
// `WorkstationTransport.anonKey`, which the iPhone's CloudConfig also uses), so the two apps never hold different keys.
val supabaseAnonKey: String = run {
    val swift = rootProject.file("../App/Telemetry/UsageStats.swift").readText()
    Regex("""static let anonKey = "([^"]+)"""").find(swift)?.groupValues?.get(1)
        ?: error("App/Telemetry/UsageStats.swift has no `static let anonKey`: the Android build reads the Supabase key there")
}

// The privacy policy's address, from the iPhone's one copy (App/Membership/MemberView.swift `MemberView.privacy`).
val privacyURL: String = run {
    val swift = rootProject.file("../App/Membership/MemberView.swift").readText()
    Regex("""static let privacy = URL\(string: "([^"]+)"\)""").find(swift)?.groupValues?.get(1)
        ?: error("App/Membership/MemberView.swift has no `static let privacy`: the Android build reads the policy's address there")
}

android {
    namespace = "com.sonia.etftogo"
    // Compose and lifecycle 2026.09 need the Android 37 SDK to compile; the app still targets 36 (spec 7.1).
    compileSdk = 37

    defaultConfig {
        applicationId = "com.sonia.etftogo"
        minSdk = 28
        targetSdk = 36
        // Play needs a new code for every upload; CI passes one. The name is the iPhone's MARKETING_VERSION.
        versionCode = System.getenv("ETF_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = "2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "PRIVACY_URL", "\"$privacyURL\"")
        // Meta App Events (telemetry/MetaEvents.kt): empty here, so debug builds, unit tests and UI tests never report to Meta.
        // The release build type below fills them in.
        buildConfigField("String", "META_APP_ID", "\"\"")
        buildConfigField("String", "META_CLIENT_TOKEN", "\"\"")
    }

    // The mascot's clips are WebP frames already: stored as they are, so they open as one mapped file.
    // The real-time mascot (assets/mascot-all.glb) likewise: read whole into Filament.
    androidResources { noCompress += listOf("clip", "glb") }

    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("ETF_UPLOAD_STORE_PASSWORD")
                keyAlias = System.getenv("ETF_UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("ETF_UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Spec 11: development builds sit beside the store build on the same phone.
            applicationIdSuffix = ".debug"
        }
        release {
            // R8 shrinks, optimizes and obfuscates the release build (AGP 9.3 DSL, developer.android.com/build/shrink-code):
            // Google Play asks for at least 25% obfuscation, optimization and shrinking from 2027-02-15
            // (support.google.com/googleplay/android-developer/answer/18852573). Our own keep rules: src/main/keepRules.
            optimization { enable = true }
            if (uploadKeystore != null) signingConfig = signingConfigs.getByName("upload")
            // The same Meta app as the iPhone (存股獸, which has the Google Play package com.sonia.etftogo added): the Android
            // release workflow passes the repository's META_APP_ID variable and META_CLIENT_TOKEN secret. Without them Meta
            // stays off (MetaEventsConfig), and that workflow refuses to build a store bundle without them.
            buildConfigField("String", "META_APP_ID", "\"${System.getenv("META_APP_ID").orEmpty().trim()}\"")
            buildConfigField("String", "META_CLIENT_TOKEN", "\"${System.getenv("META_CLIENT_TOKEN").orEmpty().trim()}\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    // PdfBox-Android (集保 PDF 匯入) brings BouncyCastle for encrypted PDFs; its post-quantum tables (about 8 MB of
    // .properties, 4 MB in the APK) are never used by PdfBox, so they stay out.
    packaging { resources { excludes += "org/bouncycastle/pqc/**" } }
}

kotlin { jvmToolchain(17) }

// ---------------------------------------------------------------------------------------------------------------------
// Shared resources (spec 7.2): the iPhone's own files, copied or converted at build time into build/generated. Nothing
// here is committed a second time; change the iPhone file and both apps follow.
// ---------------------------------------------------------------------------------------------------------------------

/** The tasks below share how an iPhone name becomes an Android resource name (a member, so the classes stay static). */
abstract class SharedTask : DefaultTask() {
    /** "Skins/stitch/find" -> "skins_stitch_find"; a name that would start with a digit gets "r_" in front. */
    protected fun androidResourceName(name: String): String {
        val base = name.lowercase().replace(Regex("[^a-z0-9_]"), "_")
        return if (base.first().isLetter()) base else "r_$base"
    }
}

/** The launcher icon is the iPhone's own AppIcon.png. */
abstract class SharedIcon : DefaultTask() {
    @get:InputFile abstract val icon: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun copy() {
        val dir = outputDir.get().asFile.resolve("mipmap-nodpi")
        dir.mkdirs()
        icon.get().asFile.copyTo(dir.resolve("ic_launcher.png"), overwrite = true)
    }
}

/**
 * Every image set of App/Assets.xcassets (except the app icon): its largest-scale PNG or JPG into drawable-nodpi, its
 * SVG converted to a VectorDrawable, under the Android name of its iPhone name (folders that provide a namespace are
 * part of it, as in Xcode). Writes `SharedImages.kt`, the iPhone name -> R.drawable map the screens use.
 */
abstract class SharedImages : SharedTask() {
    @get:InputDirectory abstract val catalog: DirectoryProperty
    @get:OutputDirectory abstract val resDir: DirectoryProperty
    @get:OutputDirectory abstract val kotlinDir: DirectoryProperty

    private fun json(file: File): Map<*, *> = JsonSlurper().parse(file) as Map<*, *>

    private fun namespaced(dir: File): Boolean {
        val contents = dir.resolve("Contents.json")
        if (!contents.exists()) return false
        return ((json(contents)["properties"] as? Map<*, *>)?.get("provides-namespace") as? Boolean) == true
    }

    @TaskAction fun copy() {
        val root = catalog.get().asFile
        val res = resDir.get().asFile.also { it.deleteRecursively() }
        val raster = res.resolve("drawable-nodpi").also { it.mkdirs() }
        val vector = res.resolve("drawable").also { it.mkdirs() }
        val names = sortedMapOf<String, String>()
        root.walkTopDown().filter { it.isDirectory && it.name.endsWith(".imageset") }.forEach { set ->
            val prefix = generateSequence(set.parentFile) { it.parentFile }.takeWhile { it != root }.toList().reversed()
                .filter(::namespaced).joinToString("") { it.name + "/" }
            val iosName = prefix + set.name.removeSuffix(".imageset")
            val images = (json(set.resolve("Contents.json"))["images"] as List<*>).mapNotNull { it as? Map<*, *> }
                .filter { it["filename"] != null }
            // The largest scale: "3x" over "2x" over "1x"; a single universal image has none.
            val best = images.maxByOrNull { (it["scale"] as? String)?.removeSuffix("x")?.toIntOrNull() ?: 0 } ?: return@forEach
            val source = set.resolve(best["filename"] as String)
            val android = androidResourceName(iosName)
            check(android !in names.values) { "Two iPhone images map to the Android name $android" }
            when (source.extension.lowercase()) {
                "png", "jpg", "jpeg" -> source.copyTo(raster.resolve("$android.${source.extension.lowercase()}"), overwrite = true)
                "svg" -> {
                    val out = ByteArrayOutputStream()
                    val error = Svg2Vector.parseSvgToXml(source.toPath(), out)
                    check(out.size() > 0) { "Could not convert ${source.path}: $error" }
                    if (error.isNotEmpty()) logger.info("SVG ${source.name}: $error")
                    vector.resolve("$android.xml").writeBytes(out.toByteArray())
                }
                else -> throw GradleException("Unknown image type ${source.path}")
            }
            names[iosName] = android
        }
        val kotlin = kotlinDir.get().asFile.also { it.deleteRecursively() }.resolve("com/sonia/etftogo/generated")
        kotlin.mkdirs()
        kotlin.resolve("SharedImages.kt").writeText(buildString {
            appendLine("// Generated by :app:copySharedImages from App/Assets.xcassets. Do not edit.")
            appendLine("package com.sonia.etftogo.generated")
            appendLine()
            appendLine("import com.sonia.etftogo.R")
            appendLine()
            appendLine("/** iPhone image name (\"Skins/stitch/find\") -> drawable id. */")
            appendLine("object SharedImages {")
            appendLine("    val byName: Map<String, Int> = mapOf(")
            names.forEach { (ios, android) -> appendLine("        \"$ios\" to R.drawable.$android,") }
            appendLine("    )")
            appendLine("}")
        })
    }
}

/**
 * The skins' fonts from App/Resources/Fonts into res/font, and `SharedFonts.kt`: the PostScript name skins.json uses
 * ("NotoSansTC-Bold") -> R.font id, read from each file's own name table. The OFL licences go into assets/licenses.
 */
abstract class SharedFonts : SharedTask() {
    @get:InputDirectory abstract val fonts: DirectoryProperty
    @get:OutputDirectory abstract val resDir: DirectoryProperty
    @get:OutputDirectory abstract val assetsDir: DirectoryProperty
    @get:OutputDirectory abstract val kotlinDir: DirectoryProperty

    /** Name ID 6 (PostScript name) of an sfnt (TrueType or CFF OpenType) file. */
    private fun postScriptName(file: File): String {
        val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.BIG_ENDIAN)
        val tables = b.getShort(4).toInt() and 0xFFFF
        for (i in 0 until tables) {
            val at = 12 + i * 16
            val tag = String(ByteArray(4) { b.get(at + it) }, Charsets.US_ASCII)
            if (tag != "name") continue
            val table = b.getInt(at + 8)
            val count = b.getShort(table + 2).toInt() and 0xFFFF
            val strings = table + (b.getShort(table + 4).toInt() and 0xFFFF)
            for (r in 0 until count) {
                val rec = table + 6 + r * 12
                val platform = b.getShort(rec).toInt()
                val nameId = b.getShort(rec + 6).toInt()
                if (nameId != 6) continue
                val length = b.getShort(rec + 8).toInt() and 0xFFFF
                val offset = b.getShort(rec + 10).toInt() and 0xFFFF
                val raw = ByteArray(length) { b.get(strings + offset + it) }
                return if (platform == 3 || platform == 0) String(raw, Charsets.UTF_16BE) else String(raw, Charsets.ISO_8859_1)
            }
        }
        throw GradleException("No PostScript name in ${file.name}")
    }

    @TaskAction fun copy() {
        val res = resDir.get().asFile.also { it.deleteRecursively() }.resolve("font").also { it.mkdirs() }
        val assets = assetsDir.get().asFile.also { it.deleteRecursively() }.resolve("licenses").also { it.mkdirs() }
        val names = sortedMapOf<String, String>()
        fonts.get().asFile.listFiles()!!.sortedBy { it.name }.forEach { file ->
            when {
                file.isDirectory -> file.listFiles()!!.forEach { it.copyTo(assets.resolve(it.name), overwrite = true) }
                file.extension.lowercase() in setOf("ttf", "otf") -> {
                    val android = androidResourceName(file.nameWithoutExtension)
                    file.copyTo(res.resolve("$android.${file.extension.lowercase()}"), overwrite = true)
                    names[postScriptName(file)] = android
                }
            }
        }
        val kotlin = kotlinDir.get().asFile.also { it.deleteRecursively() }.resolve("com/sonia/etftogo/generated")
        kotlin.mkdirs()
        kotlin.resolve("SharedFonts.kt").writeText(buildString {
            appendLine("// Generated by :app:copySharedFonts from App/Resources/Fonts. Do not edit.")
            appendLine("package com.sonia.etftogo.generated")
            appendLine()
            appendLine("import com.sonia.etftogo.R")
            appendLine()
            appendLine("/** PostScript name (as skins.json names it) -> font id. */")
            appendLine("object SharedFonts {")
            appendLine("    val byPostScriptName: Map<String, Int> = mapOf(")
            names.forEach { (ps, android) -> appendLine("        \"$ps\" to R.font.$android,") }
            appendLine("    )")
            appendLine("}")
        })
    }
}

/**
 * The feedback sounds: App/Resources/Sounds/[name].caf is 16-bit little-endian linear PCM in a CAF box; the samples are
 * moved, unchanged, into a WAV box in res/raw (SoundPool plays WAV). No audio tool is needed; anything other than linear
 * PCM fails the build with what to do.
 */
abstract class SharedSounds : SharedTask() {
    @get:InputDirectory abstract val sounds: DirectoryProperty
    @get:OutputDirectory abstract val resDir: DirectoryProperty

    @TaskAction fun convert() {
        val raw = resDir.get().asFile.also { it.deleteRecursively() }.resolve("raw").also { it.mkdirs() }
        sounds.get().asFile.listFiles()!!.filter { it.extension == "caf" }.forEach { file ->
            val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.BIG_ENDIAN)
            check(String(ByteArray(4) { b.get(it) }, Charsets.US_ASCII) == "caff") { "${file.name} is not a CAF file" }
            var at = 8
            var rate = 0.0; var channels = 0; var bits = 0; var little = false; var pcm: ByteArray? = null
            while (at + 12 <= b.limit()) {
                val type = String(ByteArray(4) { b.get(at + it) }, Charsets.US_ASCII)
                val size = b.getLong(at + 4)
                val body = at + 12
                when (type) {
                    "desc" -> {
                        rate = b.getDouble(body)
                        val format = String(ByteArray(4) { b.get(body + 8 + it) }, Charsets.US_ASCII)
                        if (format != "lpcm") throw GradleException("${file.name} is $format, not linear PCM: convert it with `afconvert -f WAVE -d LEI16 ${file.name}` and add it as a WAV")
                        little = (b.getInt(body + 12) and 2) != 0
                        channels = b.getInt(body + 24)
                        bits = b.getInt(body + 28)
                    }
                    // The data chunk starts with a 4-byte edit count; a size of -1 runs to the end of the file.
                    "data" -> {
                        val end = if (size < 0) b.limit() else (body + size).toInt()
                        pcm = ByteArray(end - body - 4) { b.get(body + 4 + it) }
                    }
                }
                if (size < 0) break
                at = body + size.toInt()
            }
            val samples = pcm ?: throw GradleException("${file.name} has no audio")
            check(bits == 16) { "${file.name}: only 16-bit PCM is converted" }
            if (!little) for (i in samples.indices step 2) { val t = samples[i]; samples[i] = samples[i + 1]; samples[i + 1] = t }
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVE".toByteArray())
            header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate.toInt())
                .putInt(rate.toInt() * channels * 2).putShort((channels * 2).toShort()).putShort(16)
            header.put("data".toByteArray()).putInt(samples.size)
            raw.resolve(androidResourceName(file.nameWithoutExtension) + ".wav").writeBytes(header.array() + samples)
        }
    }
}

/** JSON the screens read (market-data.json, the battle nickname blocklist) into assets, under their own names. */
abstract class SharedAssets : DefaultTask() {
    @get:InputFiles abstract val files: ConfigurableFileCollection
    @get:OutputDirectory abstract val assetsDir: DirectoryProperty

    @TaskAction fun copy() {
        val out = assetsDir.get().asFile.also { it.deleteRecursively() }.also { it.mkdirs() }
        files.forEach { it.copyTo(out.resolve(it.name), overwrite = true) }
    }
}

val iphone = rootProject.layout.projectDirectory.dir("../App")

val sharedIcon = tasks.register<SharedIcon>("copySharedResources") {
    icon.set(iphone.file("Assets.xcassets/AppIcon.appiconset/AppIcon.png"))
    outputDir.set(layout.buildDirectory.dir("generated/shared-res"))
}
val sharedImages = tasks.register<SharedImages>("copySharedImages") {
    catalog.set(iphone.dir("Assets.xcassets"))
    resDir.set(layout.buildDirectory.dir("generated/shared-images/res"))
    kotlinDir.set(layout.buildDirectory.dir("generated/shared-images/kotlin"))
}
val sharedFonts = tasks.register<SharedFonts>("copySharedFonts") {
    fonts.set(iphone.dir("Resources/Fonts"))
    resDir.set(layout.buildDirectory.dir("generated/shared-fonts/res"))
    assetsDir.set(layout.buildDirectory.dir("generated/shared-fonts/assets"))
    kotlinDir.set(layout.buildDirectory.dir("generated/shared-fonts/kotlin"))
}
val sharedSounds = tasks.register<SharedSounds>("convertSharedSounds") {
    sounds.set(iphone.dir("Resources/Sounds"))
    resDir.set(layout.buildDirectory.dir("generated/shared-sounds/res"))
}
val sharedAssets = tasks.register<SharedAssets>("copySharedAssets") {
    files.from(iphone.file("Resources/market-data.json"), iphone.file("Battle/nickname-blocklist.json"),
        // The lobby's 3D mascot: the iPhone's pre-rendered clips (WebP frames, `Mascot3D.swift`), played as they are.
        iphone.dir("Resources/Mascot3D").asFileTree.matching { include("*.clip") })
    assetsDir.set(layout.buildDirectory.dir("generated/shared-assets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.apply {
            addGeneratedSourceDirectory(sharedIcon, SharedIcon::outputDir)
            addGeneratedSourceDirectory(sharedImages, SharedImages::resDir)
            addGeneratedSourceDirectory(sharedFonts, SharedFonts::resDir)
            addGeneratedSourceDirectory(sharedSounds, SharedSounds::resDir)
        }
        variant.sources.assets?.apply {
            addGeneratedSourceDirectory(sharedFonts, SharedFonts::assetsDir)
            addGeneratedSourceDirectory(sharedAssets, SharedAssets::assetsDir)
        }
        variant.sources.kotlin?.apply {
            addGeneratedSourceDirectory(sharedImages, SharedImages::kotlinDir)
            addGeneratedSourceDirectory(sharedFonts, SharedFonts::kotlinDir)
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.serialization.json)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.billing.ktx)
    implementation(libs.play.review.ktx)
    implementation(libs.facebook.core)
    implementation(libs.play.services.blockstore)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.browser)
    implementation(libs.okhttp)
    implementation(libs.work.runtime.ktx)
    implementation(libs.mlkit.text.chinese)
    implementation(libs.pdfbox.android)
    implementation(libs.biometric)
    implementation(libs.glance.appwidget)
    implementation(libs.sceneview)

    testImplementation(libs.junit4)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.coroutines.test)
}
