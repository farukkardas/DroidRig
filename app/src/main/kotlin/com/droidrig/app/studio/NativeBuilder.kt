package com.droidrig.app.studio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.dx.cf.direct.DirectClassFile
import com.android.dx.cf.direct.StdAttributeFactory
import com.android.dx.command.dexer.DxContext
import com.android.dx.dex.DexOptions
import com.android.dx.dex.cf.CfOptions
import com.android.dx.dex.cf.CfTranslator
import com.android.dx.dex.file.DexFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.eclipse.jdt.internal.compiler.batch.Main

/** All output is built in private storage. Generated classes never run in the host process. */
class NativeBuilder @Inject constructor(@ApplicationContext private val context: Context) {
    suspend fun build(project: File, packageName: String, label: String, version: Int, output: File) {
        val work = File(context.cacheDir, "studio-build").apply { mkdirs() }
        val classes = work.resolve("classes")
        val unsigned = work.resolve("unsigned.apk")
        try {
            classes.deleteRecursively()
            check(classes.mkdirs())
            val platform = context.codeCacheDir.resolve("studio-symbols-35-v1.jar")
            if (!platform.exists()) {
                val tmp = work.resolve("platform.tmp")
                context.assets.open("studio/platform.jar").use { input ->
                    tmp.outputStream().use { input.copyTo(it) }
                }
                check(tmp.renameTo(platform))
            }
            val probe = work.resolve("ProbeActivity.java")
            context.assets.open("studio/ProbeActivity.java").use { input ->
                probe.outputStream().use { input.copyTo(it) }
            }
            val sources = project.listFiles().orEmpty().filter { it.extension == "java" }
            require(sources.any { it.name == "MainActivity.java" }) { "Create MainActivity.java first." }
            val diagnostics = StringWriter()
            val out = PrintWriter(diagnostics)
            val compiler = Main(out, out, false, null, null)
            val args = listOf(
                "-proc:none", "-nowarn", "-g:lines,source", "-encoding", "UTF-8",
                "-source", "1.7", "-target", "1.7", "-bootclasspath", platform.path,
                "-classpath", platform.path, "-d", classes.path, probe.path,
            ) + sources.map { it.path }
            if (!compiler.compile(args.toTypedArray())) {
                throw IllegalArgumentException(diagnostics.toString().replace(project.path, "").take(5000))
            }
            currentCoroutineContext().ensureActive()
            check(classes.resolve("studio/app/MainActivity.class").isFile) { "MainActivity must be in package studio.app." }
            val options = DexOptions().apply { minSdkVersion = 29 }
            val dex = DexFile(options)
            val dx = DxContext()
            classes.walkTopDown().filter { it.extension == "class" }.forEach { file ->
                currentCoroutineContext().ensureActive()
                val bytes = file.readBytes()
                val cf = DirectClassFile(bytes, file.relativeTo(classes).invariantSeparatorsPath, true)
                cf.setAttributeFactory(StdAttributeFactory.THE_ONE)
                dex.add(CfTranslator.translate(dx, cf, bytes, CfOptions(), options, dex))
            }
            val manifest = context.assets.open("studio/manifest.bin").use { it.readBytes() }
            patchManifest(manifest, packageName, label, version)
            ZipOutputStream(unsigned.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.write(manifest)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("classes.dex"))
                zip.write(dex.toDex(null, false))
                zip.closeEntry()
            }
            currentCoroutineContext().ensureActive()
            sign(unsigned, output, packageName)
            val result = ApkVerifier.Builder(output).setMinCheckedPlatformVersion(29).build().verify()
            check(result.isVerified) { "APK verification failed: ${result.errors.take(3)}" }
        } finally {
            work.deleteRecursively()
        }
    }

    private fun sign(input: File, output: File, alias: String) {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keys.containsAlias(alias)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            val params = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .build()
            generator.initialize(params)
            generator.generateKeyPair()
        }
        val entry = keys.getEntry(alias, null) as KeyStore.PrivateKeyEntry
        val signer = ApkSigner.SignerConfig.Builder(
            "studio", entry.privateKey, listOf(entry.certificate as java.security.cert.X509Certificate),
        ).build()
        ApkSigner.Builder(listOf(signer))
            .setMinSdkVersion(29)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(false)
            .setV4SigningEnabled(false)
            .setInputApk(input)
            .setOutputApk(output)
            .build().sign()
    }

    // The linked template has fixed UTF-16 string slots. Keep all chunk offsets intact.
    private fun patchManifest(bytes: ByteArray, name: String, title: String, version: Int) {
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun slot(placeholder: String, value: String) {
            val encoded = placeholder.toByteArray(Charsets.UTF_16LE)
            require(value.length <= placeholder.length)
            val offset = (2..bytes.size - encoded.size).single { i ->
                bytes[i] == encoded[0] && encoded.indices.all { bytes[i + it] == encoded[it] }
            }
            check(data.getShort(offset - 2).toInt() == placeholder.length)
            data.putShort(offset - 2, value.length.toShort())
            bytes.fill(0, offset, offset + encoded.size)
            value.toByteArray(Charsets.UTF_16LE).copyInto(bytes, offset)
        }
        slot("com.droidrig.project.p0000000000000000", name)
        slot("StudioLabelPlaceholder012345678901234567890123456789", title)
        data.putInt((0..bytes.size - 4).single { data.getInt(it) == 1900784561 }, version)
    }
}
