package com.droidrig.app.ui.state

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidrig.app.apk.ApkReader
import com.droidrig.core.model.ApkReview
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ApkError { TOO_LARGE, DIFFERENT_PACKAGE, UNREADABLE }

data class ApkReviewState(
    val report: ApkReview? = null,
    val loading: Boolean = false,
    val error: ApkError? = null,
)

@HiltViewModel
class ApkReviewViewModel @Inject constructor(private val reader: ApkReader) : ViewModel() {
    private val mutableState = MutableStateFlow(ApkReviewState())
    val state = mutableState.asStateFlow()
    private var reading: Job? = null

    fun inspect(uri: Uri, compare: Boolean) {
        reading?.cancel()
        val previous = mutableState.value.report
        mutableState.value = ApkReviewState(previous, loading = true)
        reading = viewModelScope.launch {
            val next = try {
                ApkReviewState(reader.inspect(uri, previous.takeIf { compare }))
            } catch (_: ApkReader.TooLarge) {
                ApkReviewState(previous, error = ApkError.TOO_LARGE)
            } catch (_: ApkReader.DifferentPackage) {
                ApkReviewState(previous, error = ApkError.DIFFERENT_PACKAGE)
            } catch (_: IOException) {
                ApkReviewState(previous, error = ApkError.UNREADABLE)
            } catch (_: SecurityException) {
                ApkReviewState(previous, error = ApkError.UNREADABLE)
            } catch (_: IllegalArgumentException) {
                ApkReviewState(previous, error = ApkError.UNREADABLE)
            }
            ensureActive()
            mutableState.value = next
        }
    }

    fun clear() {
        reading?.cancel()
        mutableState.value = ApkReviewState()
    }
}
