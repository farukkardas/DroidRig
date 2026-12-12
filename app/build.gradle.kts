import java.util.zip.ZipFile
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes

import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream

buildscript {
    repositories { mavenCentral() }
    dependencies {
        classpath(libs.build.compress)
        classpath(libs.build.xz)
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.droidrig.app"
    compileSdk = 35
    ndkVersion = libs.versions.ndk.get()
    externalNativeBuild {
        cmake {
            version = libs.versions.cmake.get()
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    defaultConfig {
        applicationId = "com.droidrig.app"
        minSdk = 29
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild.cmake {
            arguments += listOf(
                "-DWHISPER_VERSION=${libs.versions.whisperCpp.get()}",
                "-DANDROID_STL=c++_static",
            )
            targets += "dictation"
        }
    }

    bundle {
        language { enableSplit = false }
    }

    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += setOf("**/libantigravity.so", "**/libproot*.so", "**/libtalloc.so", "**/libandroid-shmem.so")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Compile-only API metadata for the on-device Java compiler.
val studioAndroid by configurations.creating { isTransitive = false }
val studioCompiler by configurations.creating { isTransitive = false }
dependencies {
    studioAndroid(libs.studio.android)
    studioCompiler(libs.ecj)
}

// ECJ needs type signatures, generic bounds and constants, never method bodies.
// Generate fresh symbol files, dropping annotations, source names and private members.
fun ZipOutputStream.writeSymbols(input: java.io.InputStream, api: ClassReader? = null) {
    val reader = ClassReader(input)
    val writer = ClassWriter(0)
    val visible = Opcodes.ACC_PUBLIC or Opcodes.ACC_PROTECTED
    val skip = ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES
    // Framework builds also expose hidden methods referencing private system types.
    val exported = mutableSetOf<String>()
    api?.accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitField(flags: Int, name: String, descriptor: String, signature: String?, value: Any?): Nothing? {
            exported.add(name + descriptor)
            return null
        }
        override fun visitMethod(flags: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): Nothing? {
            exported.add(name + descriptor)
            return null
        }
    }, skip)
    fun include(flags: Int, name: String, descriptor: String) =
        flags and visible != 0 && (api == null || name + descriptor in exported)
    reader.accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visit(version: Int, flags: Int, name: String, signature: String?, base: String?, interfaces: Array<out String>?) {
            val allowed = interfaces?.filter { api == null || it in api.interfaces }?.toTypedArray()
            val sameHierarchy = api == null || api.superName == base && interfaces?.size == allowed?.size
            writer.visit(Opcodes.V1_8, flags, name, signature.takeIf { sameHierarchy }, api?.superName ?: base, allowed)
        }
        override fun visitInnerClass(name: String, owner: String?, simple: String?, flags: Int) {
            if (flags and visible != 0) writer.visitInnerClass(name, owner, simple, flags)
        }
        override fun visitField(flags: Int, name: String, descriptor: String, signature: String?, value: Any?): Nothing? {
            if (include(flags, name, descriptor)) writer.visitField(flags, name, descriptor, signature, value).visitEnd()
            return null
        }
        override fun visitMethod(flags: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): Nothing? {
            if (include(flags, name, descriptor)) writer.visitMethod(flags, name, descriptor, signature, exceptions).visitEnd()
            return null
        }
    }, skip)
    writer.visitEnd()
    putNextEntry(ZipEntry(reader.className + ".class").apply { time = 0L })
    write(writer.toByteArray())
    closeEntry()
}

val studioAssets = layout.buildDirectory.dir("generated/studioAssets")
val sdkRoot = android.sdkDirectory
// Android executes only native code extracted from the signed APK.
val acpJni = layout.buildDirectory.dir("generated/antigravity/jniLibs")
val acpVersion = libs.versions.antigravity.get()
val ndkHome = androidComponents.sdkComponents.ndkDirectory

data class AndroidRuntimePackage(
    val path: String, val sha256: String, val files: Map<String, String>,
)

// PRoot provides the Linux user-space ABI to the original Google executable.
// Only the four ARM64 runtime files are extracted. No distro or Termux app is needed.
val acpCompatibility = listOf(
    AndroidRuntimePackage(
        "p/proot/proot_${libs.versions.proot.get()}_aarch64.deb",
        "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439",
        mapOf("bin/proot" to "libproot.so", "libexec/proot/loader" to "libproot_loader.so"),
    ),
    AndroidRuntimePackage(
        "liba/libandroid-shmem/libandroid-shmem_${libs.versions.androidShmem.get()}_aarch64.deb",
        "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
        mapOf("lib/libandroid-shmem.so" to "libandroid-shmem.so"),
    ),
    AndroidRuntimePackage(
        "libt/libtalloc/libtalloc_${libs.versions.talloc.get()}_aarch64.deb",
        "556591f43bb773ad8777e1a29522640866a55f95dab71914418b94a8c58ad5a7",
        mapOf("lib/libtalloc.so.${libs.versions.talloc.get()}" to "libtalloc.so"),
    ),
)

// Use entry accessors shared with the Commons Compress version bundled by AGP.
@Suppress("DEPRECATION")
fun AndroidRuntimePackage.extract(archive: File, output: File) {
    val remaining = files.toMutableMap()
    ArArchiveInputStream(archive.inputStream().buffered()).use { deb ->
        while (true) {
            val entry = deb.nextArEntry ?: error("Missing package data: $path")
            if (entry.name.trimEnd('/') == "data.tar.xz") break
        }
        TarArchiveInputStream(XZInputStream(deb, 64 * 1024)).use { tar ->
            while (remaining.isNotEmpty()) {
                val part = tar.nextTarEntry ?: error("Missing native file in $path: ${remaining.keys}")
                val relative = part.name.removePrefix("./").removePrefix("data/data/com.termux/files/usr/")
                val filename = remaining.remove(relative) ?: continue
                check(part.isFile && !part.isSymbolicLink && !part.isLink)
                output.resolve(filename).outputStream().use { tar.copyTo(it) }
            }
        }
    }
}

val prepareAntigravity by tasks.registering {
    val checksum = "5bd84a425bcf2a6c7491c741ba26cf2446f121912ee5bbb484cb45413a72d66da0461defe6f26798460ea9e02aae43fec8ed34e507a719eb594d5d95d3398c7b"
    val cache = gradle.gradleUserHomeDir.resolve("caches/droidrig")
    val opener = file("src/main/cpp/desktop_open.c")
    val offline = gradle.startParameter.isOffline
    inputs.property("sha512", checksum)
    inputs.property("version", acpVersion)
    inputs.property("compatibility", acpCompatibility.map { it.toString() })
    inputs.property("ndk", libs.versions.ndk.get())
    inputs.file(opener)
    outputs.dir(acpJni)
    doLast {
        fun verifiedArchive(url: String, name: String, hash: String): File {
            val archive = cache.resolve(name)
            fun verified(file: File): Boolean {
                if (!file.isFile) return false
                val digest = MessageDigest.getInstance(if (hash.length == 128) "SHA-512" else "SHA-256")
                file.inputStream().buffered().use { stream ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                    }
                }
                return digest.digest().joinToString("") { "%02x".format(it) } == hash
            }
            if (verified(archive)) return archive
            check(!offline) { "Build online once to cache $name." }
            cache.mkdirs()
            val partial = File.createTempFile("antigravity", ".part", cache)
            try {
                URI(url).toURL().openConnection().apply {
                    connectTimeout = 20_000
                    readTimeout = 120_000
                }.getInputStream().use { src -> partial.outputStream().use { src.copyTo(it) } }
                check(verified(partial)) { "Checksum mismatch: $name" }
                return partial.copyTo(archive, overwrite = true)
            } finally {
                partial.delete()
            }
        }
        val arm = acpJni.get().dir("arm64-v8a").asFile.apply { mkdirs() }
        acpCompatibility.forEach { dependency ->
            val deb = verifiedArchive(
                "https://packages.termux.dev/apt/termux-main/pool/main/${dependency.path}",
                dependency.path.substringAfterLast('/'), dependency.sha256,
            )
            dependency.extract(deb, arm)
        }
        val archive = verifiedArchive(
            "https://storage.googleapis.com/antigravity-public/antigravity-cli/$acpVersion/linux-arm-musl/cli_linux_arm64_musl.tar.gz",
            "antigravity-$acpVersion-arm64-musl.tar.gz", checksum,
        )
        tarTree(resources.gzip(archive)).matching { include("antigravity") }.singleFile
            .copyTo(arm.resolve("libantigravity.so"), overwrite = true)
        val host = when {
            File.separatorChar == '\\' -> "windows-x86_64"
            System.getProperty("os.name").startsWith("Mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val clang = ndkHome.get().asFile.resolve("toolchains/llvm/prebuilt/$host/bin/" +
            if (host.startsWith("windows")) "clang.exe" else "clang")
        exec {
            commandLine(clang, "--target=aarch64-linux-android29", "-Wl,-z,max-page-size=16384",
                "-O2", "-s", opener, "-o", arm.resolve("libdroidrig_open.so"))
        }
    }
}
android.sourceSets["main"].jniLibs.srcDir(acpJni)
tasks.named("preBuild").configure { dependsOn(prepareAntigravity) }
val platformJar = sdkRoot.resolve("platforms/android-35/android.jar")
val javaSymbols = file(System.getProperty("java.home")).resolve("lib/ct.sym")
val linker = sdkRoot.resolve("build-tools/35.0.0/" + if (File.separatorChar == '\\') "aapt2.exe" else "aapt2")
val studioManifest = file("src/studio/AndroidManifest.xml")
val prepareStudio by tasks.registering {
    val license = rootProject.file("LICENSE")
    inputs.files(platformJar, linker, studioManifest, studioAndroid, javaSymbols, license)
    outputs.dir(studioAssets)
    doLast {
        val assets = studioAssets.get().dir("studio").asFile.apply { mkdirs() }
        license.copyTo(assets.parentFile.resolve("licenses/Apache-2.0.txt"), overwrite = true)
        ZipOutputStream(assets.resolve("platform.jar").outputStream().buffered()).use { out ->
            // Use the SDK as an API filter. Never package classes from android.jar.
            val names = ZipFile(platformJar).use { sdk ->
                sdk.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.toMutableSet()
            }
            names.add("java/lang/AbstractStringBuilder.class")
            ZipFile(javaSymbols).use { jdk ->
                for (entry in jdk.entries()) {
                    if ('8' !in entry.name.substringBefore('/') || !entry.name.endsWith(".sig")) continue
                    val name = entry.name.substringAfter('/').substringAfter('/').removeSuffix(".sig") + ".class"
                    if (names.remove(name)) jdk.getInputStream(entry).use { out.writeSymbols(it) }
                }
            }
            ZipFile(platformJar).use { sdk ->
                ZipFile(studioAndroid.singleFile).use { androidApi ->
                    for (entry in androidApi.entries()) {
                        if (!names.remove(entry.name)) continue
                        val api = sdk.getInputStream(sdk.getEntry(entry.name)).use { ClassReader(it) }
                        androidApi.getInputStream(entry).use { out.writeSymbols(it, api) }
                    }
                }
            }
            check("java/lang/Object.class" !in names && "android/app/Activity.class" !in names)
        }
        val apk = temporaryDir.resolve("manifest.apk")
        project.exec {
            commandLine(linker, "link", "-I", platformJar, "--manifest", studioManifest, "-o", apk)
        }
        ZipFile(apk).use {
            it.getInputStream(it.getEntry("AndroidManifest.xml")).use { stream ->
                assets.resolve("manifest.bin").writeBytes(stream.readBytes())
            }
        }
    }
}
android.sourceSets["main"].assets.srcDir(studioAssets)
tasks.named("preBuild").configure { dependsOn(prepareStudio) }

val verifyStudio by tasks.registering(JavaExec::class) {
    dependsOn(prepareStudio)
    classpath = studioCompiler
    mainClass.set("org.eclipse.jdt.internal.compiler.batch.Main")
    val platform = studioAssets.get().file("studio/platform.jar").asFile
    val template = file("src/main/assets/studio")
    args("-proc:none", "-nowarn", "-encoding", "UTF-8", "-source", "1.7", "-target", "1.7",
        "-bootclasspath", platform, "-classpath", platform, "-d", "none",
        template.resolve("ProbeActivity.java"), template.resolve("MainActivity.java"))
}
tasks.named("check").configure { dependsOn(verifyStudio) }

dependencies {
    implementation(libs.ecj)
    implementation(libs.dalvik.dx)
    implementation(libs.apksig)
    implementation(project(":core:model"))
    implementation(project(":core:agent"))
    implementation(project(":core:llm"))
    implementation(project(":core:auth"))
    implementation(project(":core:root"))
    implementation(project(":core:tools"))
    implementation(project(":core:data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.play.services.auth)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.libsu.core)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    androidTestImplementation(libs.android.test.runner)
    androidTestImplementation(libs.junit)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
}
