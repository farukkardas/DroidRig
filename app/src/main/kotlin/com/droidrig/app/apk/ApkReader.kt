package com.droidrig.app.apk

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import com.droidrig.core.model.ApkMetadata
import com.droidrig.core.model.ApkReview
import com.droidrig.core.model.AppDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class ApkReader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: AppDispatchers,
) {
    private val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES

    @Suppress("DEPRECATION")
    suspend fun inspect(uri: Uri, current: ApkReview?): ApkReview = withContext(dispatchers.io) {
        val archive = readArchive(uri)
        if (current != null) {
            if (current.candidate.packageName != archive.packageName) throw DifferentPackage()
            return@withContext current.copy(previous = archive)
        }
        review(archive)
    }

    internal fun inspectBuild(file: File): ApkReview = review(parseArchive(file))

    @Suppress("DEPRECATION")
    private fun review(archive: ApkMetadata): ApkReview {
        // Package visibility may hide an installed app. Do not request access to every package.
        val installed = try {
            context.packageManager.getPackageInfo(archive.packageName, flags).metadata()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return ApkReview(archive, Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(), installed)
    }

    @Suppress("DEPRECATION")
    private suspend fun readArchive(uri: Uri): ApkMetadata {
        require(uri.scheme == "content")
        val file = File.createTempFile("review-", ".apk", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
            input.use { source ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > 512L * 1024 * 1024) throw TooLarge()
                        output.write(buffer, 0, count)
                    }
                }
            }
            return parseArchive(file)
        } finally {
            file.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun parseArchive(file: File): ApkMetadata {
        val info = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: throw IOException("Invalid APK")
        val abis = ZipFile(file).use { zip ->
            zip.entries().asSequence().mapNotNull { entry ->
                nativeLibrary.matchEntire(entry.name)?.groupValues?.get(1)
            }.toSortedSet()
        }
        return info.metadata().copy(abis = abis)
    }

    private fun PackageInfo.metadata(): ApkMetadata {
        val app = applicationInfo ?: throw IOException()
        return ApkMetadata(
            packageName = packageName,
            versionCode = longVersionCode,
            minSdk = app.minSdkVersion,
            targetSdk = app.targetSdkVersion,
            permissions = requestedPermissions.orEmpty().toSortedSet(),
            signers = signingInfo?.apkContentsSigners.orEmpty().map { it.fingerprint() }.toSet(),
            previousSigners = signingInfo?.signingCertificateHistory.orEmpty().map { it.fingerprint() }.toSet(),
        )
    }

    private fun Signature.fingerprint() = MessageDigest.getInstance("SHA-256")
        .digest(toByteArray()).joinToString("") { "%02x".format(it) }

    class TooLarge : IOException()
    class DifferentPackage : IOException()

    private val nativeLibrary = Regex("lib/([a-zA-Z0-9_-]{1,40})/[^/]+[.]so")
}
