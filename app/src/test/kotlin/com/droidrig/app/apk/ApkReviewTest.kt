package com.droidrig.app.apk

import com.droidrig.core.model.ApkMetadata
import com.droidrig.core.model.ApkReview
import com.droidrig.core.model.SignerMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkReviewTest {
    private val old = ApkMetadata("test.app", 3, 29, 35, setOf("keep", "remove"), setOf("old"))
    private val device = listOf("arm64-v8a")

    @Test
    fun comparesWithInstalledPackage() {
        val next = old.copy(
            versionCode = 2, minSdk = 36, permissions = setOf("keep", "added"),
            signers = setOf("new"), abis = setOf("x86_64"),
        )
        val result = ApkReview(next, 35, device, installed = old)
        assertTrue(result.needsNewerAndroid)
        assertTrue(result.abiMismatch)
        assertTrue(result.isDowngrade)
        assertEquals(SignerMatch.DIFFERENT, result.signerMatch)
        assertEquals(setOf("added"), result.addedPermissions)
        assertEquals(setOf("remove"), result.removedPermissions)
    }

    @Test
    fun respectsCertificateRotationAndManualBaseline() {
        val next = old.copy(signers = setOf("new"), previousSigners = setOf("old"))
        val result = ApkReview(next, 35, device, installed = next, previous = old)
        assertEquals(SignerMatch.ROTATED, result.signerMatch)
        assertFalse(result.abiMismatch)
        assertFalse(result.isDowngrade)
        assertFalse(result.needsNewerAndroid)
        assertEquals(SignerMatch.SAME, result.copy(previous = null).signerMatch)
    }

    @Test
    fun missingBaselineNeverImpliesMatch() {
        val result = ApkReview(old, 35, device)
        assertEquals(SignerMatch.UNKNOWN, result.signerMatch)
        assertEquals(old.permissions, result.addedPermissions)
        assertTrue(result.removedPermissions.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnrelatedPackage() {
        ApkReview(old, 35, device, previous = old.copy(packageName = "other.app"))
    }
}
