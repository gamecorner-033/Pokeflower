package com.pokedaisy.app.ios

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pokedaisy.app.companion.UpdateList
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setValue
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Whether PokeFlower's GitHub Releases has a newer iPhone version. An app can't install itself here: the offer opens
 * its release page, and AltStore or SideStore does the rest. Main thread only.
 */
internal class IosUpdates(private val current: String) {
    /** The version on offer, until LATER. */
    var offer by mutableStateOf<String?>(null)
    var checking by mutableStateOf(false)
        private set

    companion object {
        private const val GITHUB_RELEASES_API = "https://api.github.com/repos/gamecorner-033/Pokeflower/releases?per_page=10"
        private val TAG_RE = Regex(""""tag_name"\s*:\s*"v?([0-9]+(?:\.[0-9]+){1,3}(?:-[0-9A-Za-z.]{1,20})?)"""")
    }

    /** [onNone] = nothing to offer: true when the site answered (this is the newest), false when it didn't. */
    fun check(betas: Boolean, onNone: (answered: Boolean) -> Unit = {}) {
        if (checking || current.isEmpty()) return
        val url = NSURL.URLWithString(GITHUB_RELEASES_API) ?: return
        checking = true
        val request = NSMutableURLRequest.requestWithURL(url, cachePolicy = 1u, timeoutInterval = 10.0)
        request.setValue("PokeFlower/$current", forHTTPHeaderField = "User-Agent")
        request.setValue("application/vnd.github+json", forHTTPHeaderField = "Accept")
        NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
            val ok = error == null && (response as? NSHTTPURLResponse)?.statusCode?.toInt() == 200
            val body = if (ok && data != null) NSString.create(data, NSUTF8StringEncoding)?.toString() else null
            val newest = body?.let { parseNewestGithubTag(it, betas) }
            dispatch_async(dispatch_get_main_queue()) {
                checking = false
                offer = newest
                if (offer == null) onNone(body != null)
            }
        }.resume()
    }

    private fun parseNewestGithubTag(json: String, betas: Boolean): String? =
        TAG_RE.findAll(json)
            .map { it.groupValues[1] }
            .filter { v ->
                val isPre = '-' in v
                betas || !isPre
            }
            .maxWithOrNull(UpdateList::compareVersions)
            ?.takeIf { UpdateList.compareVersions(it, current) > 0 }
}
