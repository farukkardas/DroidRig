package com.droidrig.app.studio

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
class StudioLauncher @Inject constructor(@ApplicationContext private val context: Context) {
    class Launch(val intent: Intent) {
        val id = UUID.randomUUID().toString()
        val reply = CompletableDeferred<ActivityResult>()
    }
    private val pending = MutableStateFlow<Launch?>(null)
    val requests = pending.asStateFlow()

    fun respond(id: String?, result: ActivityResult) {
        pending.value?.takeIf { it.id == id }?.reply?.complete(result)
    }

    // User decisions in Settings and the package installer have no fixed time limit.
    // Cancellation is still propagated by the caller, and a stale response cannot unblock a new request.
    private suspend fun open(intent: Intent, timeout: Long? = null): ActivityResult {
        val request = Launch(intent)
        check(pending.compareAndSet(null, request))
        try {
            if (timeout == null) return request.reply.await()
            return withTimeoutOrNull(timeout) { request.reply.await() }
                ?: error("Device action timed out. Return to App Studio to retry.")
        } finally {
            request.reply.cancel()
            pending.compareAndSet(request, null)
        }
    }

    @Suppress("DEPRECATION")
    suspend fun install(apk: File) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            check(context.packageManager.canRequestPackageInstalls()) { "Installation permission was not granted." }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.studio", apk)
        val result = open(Intent(Intent.ACTION_INSTALL_PACKAGE, uri).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        })
        check(result.resultCode == Activity.RESULT_OK) { "Installation cancelled or rejected by Android." }
    }

    suspend fun preview(packageName: String, click: String, expect: String): ActivityResult =
        open(Intent("com.droidrig.app.STUDIO_PREVIEW").apply {
            setClassName(packageName, "studio.app.MainActivity")
            putExtra("click", click)
            putExtra("expect", expect)
        }, 20_000)
}

@Composable
fun StudioActivityHost(launcher: StudioLauncher) {
    val owner = LocalLifecycleOwner.current
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    val result = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        launcher.respond(id, it)
        id = null
    }
    LaunchedEffect(owner, launcher) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            launcher.requests.filterNotNull().collect { request ->
                if (request.reply.isActive && id != request.id) {
                    id = request.id
                    try {
                        result.launch(request.intent)
                    } catch (error: android.content.ActivityNotFoundException) {
                        id = null
                        request.reply.completeExceptionally(error)
                    } catch (error: SecurityException) {
                        id = null
                        request.reply.completeExceptionally(error)
                    }
                }
            }
        }
    }
}
