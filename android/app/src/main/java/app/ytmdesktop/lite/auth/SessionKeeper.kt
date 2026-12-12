package app.ytmdesktop.lite.auth

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import app.ytmdesktop.lite.data.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Keeps the YouTube session alive, like the desktop app's hidden session-keeper window.
 *
 * The backend only gets the cookies once, at sign-in. YouTube rotates the short-lived
 * `*SIDTS` / `*PSIDCC` cookies, and only a real browser engine receives the rotations, so the
 * stored copy goes stale after a while and requests fail with 401 ("Expected OAuth 2 access
 * token, login cookie…"). This loads YouTube Music in an invisible WebView that shares the
 * sign-in cookie jar and pushes the rotated cookies to the backend.
 */
object SessionKeeper {
    private const val MUSIC_URL = "https://music.youtube.com/"
    private const val SETTLE_MS = 3_500L
    private val lock = Mutex()

    /** Returns true when rotated cookies were applied to the backend. */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun refresh(context: Context, profile: String): Boolean {
        if (!lock.tryLock()) return false
        var web: WebView? = null
        try {
            withContext(Dispatchers.Main) {
                val cookies = CookieManager.getInstance()
                cookies.setAcceptCookie(true)
                web = WebView(context.applicationContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    cookies.setAcceptThirdPartyCookies(this, true)
                    webViewClient = WebViewClient()
                    BrowserIdentity.apply(this)
                    loadUrl(MUSIC_URL)
                }
            }
            delay(SETTLE_MS)
            val cookie = withContext(Dispatchers.Main) {
                CookieManager.getInstance().flush()
                CookieManager.getInstance().getCookie(MUSIC_URL).orEmpty()
            }
            if (!cookie.contains("SAPISID=")) return false
            Api.refreshCookies(cookie, LoginActivity.BACKEND_USER_AGENT, profile)
            return true
        } catch (_: Exception) {
            return false
        } finally {
            withContext(Dispatchers.Main) { web?.destroy() }
            lock.unlock()
        }
    }
}
