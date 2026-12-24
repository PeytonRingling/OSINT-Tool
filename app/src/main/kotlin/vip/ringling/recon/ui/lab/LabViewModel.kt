package vip.ringling.recon.ui.lab

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vip.ringling.recon.data.lab.CleanPhoto
import vip.ringling.recon.data.lab.PhotoClean
import vip.ringling.recon.data.lab.LinkTracer
import vip.ringling.recon.data.lab.TraceResult
import vip.ringling.recon.data.sources.breach.PwnedPasswords

sealed interface PhotoState {
    data object None : PhotoState
    data object Working : PhotoState
    data object Failed : PhotoState
    class Ready(val photo: CleanPhoto) : PhotoState
}

/** Lab tools are one-shot and keep nothing: pasted headers, links and passwords live only in the screen's state. */
@HiltViewModel
class LabViewModel @Inject constructor(private val tracer: LinkTracer, private val pwned: PwnedPasswords, private val intel: vip.ringling.recon.data.lab.LinkIntel, private val vt: vip.ringling.recon.data.lab.VirusTotal) : ViewModel() {
    private val _photo = MutableStateFlow<PhotoState>(PhotoState.None)
    /** The picture in the photo cleaner, in memory only. */
    val photo: StateFlow<PhotoState> = _photo.asStateFlow()
    private var photoJob: Job? = null
    fun cleanPhoto(context: Context, uri: Uri) {
        val app = context.applicationContext
        photoJob?.cancel()
        _photo.value = PhotoState.Working
        photoJob = viewModelScope.launch {
            // Decoding a broken or huge file can fail in many ways, out of memory included; none of them may look like a clean copy.
            val made = withContext(Dispatchers.IO) { try { PhotoClean.load(app, uri) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null } }
            _photo.value = made?.let(PhotoState::Ready) ?: PhotoState.Failed
        }
    }
    fun dropPhoto() { photoJob?.cancel(); _photo.value = PhotoState.None }

    fun hasVtKey() = vt.hasKey()
    suspend fun vtDomain(host: String) = vt.domain(host)
    suspend fun vtUrl(url: String) = vt.url(url)
    suspend fun domainCheck(host: String) = intel.check(host)
    suspend fun trace(url: String): TraceResult = tracer.trace(url)
    suspend fun passwordCount(pw: String): Long = pwned.count(pw)
}
