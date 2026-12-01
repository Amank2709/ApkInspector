package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.core.JavaDecompiler
import ai.protectt.apkinspector.core.SmaliEngine
import ai.protectt.apkinspector.util.Errors
import ai.protectt.apkinspector.util.Prefs
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Loading state for one code pane. */
data class SourceState(
    val loading: Boolean = false,
    val stage: String? = null,
    val text: String? = null,
    val error: String? = null,
    val retryable: Boolean = false
)

/** A request to reveal a member in one of the code tabs. */
data class Jump(val tab: Int, val needle: String, val fallback: String, val stamp: Long)

class ClassViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        const val TAB_MEMBERS = 0
        const val TAB_JAVA = 1
        const val TAB_SMALI = 2
    }

    var ref: CodeIndex.ClassRef? = null
        private set

    private val _detail = MutableStateFlow<CodeIndex.ClassDetail?>(null)
    val detail: StateFlow<CodeIndex.ClassDetail?> = _detail

    private val _detailError = MutableStateFlow<String?>(null)
    val detailError: StateFlow<String?> = _detailError

    private val _java = MutableStateFlow(SourceState())
    val java: StateFlow<SourceState> = _java

    private val _smali = MutableStateFlow(SourceState())
    val smali: StateFlow<SourceState> = _smali

    private val _jump = MutableStateFlow<Jump?>(null)
    val jump: StateFlow<Jump?> = _jump

    private var started = false

    fun start(classRef: CodeIndex.ClassRef) {
        if (started) return
        started = true
        ref = classRef
        loadDetail(classRef)
        loadSmali(classRef)
        if (Prefs.javaEnabled(getApplication())) loadJava(classRef)
        else _java.value = SourceState(
            error = getApplication<Application>()
                .getString(ai.protectt.apkinspector.R.string.java_disabled)
        )
    }

    private fun loadDetail(classRef: CodeIndex.ClassRef) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { CodeIndex.detailOf(classRef) }
            }
            result.fold(
                onSuccess = { _detail.value = it },
                onFailure = { _detailError.value = Errors.userMessage(it) }
            )
        }
    }

    private fun loadSmali(classRef: CodeIndex.ClassRef) {
        _smali.value = SourceState(loading = true, stage = "Disassembling…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { SmaliEngine.smaliFor(File(classRef.dexPath), classRef.type) }
            }
            _smali.value = result.fold(
                onSuccess = { SourceState(text = it) },
                onFailure = {
                    SourceState(
                        error = "Could not disassemble this class.\n\n" +
                                Errors.userMessage(it),
                        retryable = true
                    )
                }
            )
        }
    }

    fun loadJava(classRef: CodeIndex.ClassRef = ref!!) {
        val apk = ApkSession.apkFile
        if (apk == null) {
            _java.value = SourceState(error = "The APK session was closed.")
            return
        }
        _java.value = SourceState(
            loading = true,
            stage = if (JavaDecompiler.isLoaded) "Decompiling…" else "Preparing the decompiler…"
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    JavaDecompiler.load(apk, getApplication<Application>().cacheDir).getOrThrow()
                    JavaDecompiler.javaFor(classRef.fqName, classRef.type)
                }
            }
            _java.value = result.fold(
                onSuccess = { SourceState(text = it) },
                onFailure = {
                    SourceState(
                        error = "Could not build Java for this class.\n\n" +
                                Errors.userMessage(it),
                        retryable = true
                    )
                }
            )
        }
    }

    fun requestJump(tab: Int, needle: String, fallback: String) {
        _jump.value = Jump(tab, needle, fallback, System.currentTimeMillis())
    }

    fun consumeJump(stamp: Long) {
        if (_jump.value?.stamp == stamp) _jump.value = null
    }
}
