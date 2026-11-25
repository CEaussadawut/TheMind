package com.themind.game.network

import android.content.Context
import io.ktor.http.ContentType
import io.ktor.http.withCharset
import java.io.InputStream

/**
 * Read-only access to the bundled Mobile Web Companion (`assets/web/`).
 * Abstracted so the embedded server can be exercised in plain JVM unit tests.
 */
fun interface WebAssetSource {
    /** Opens `web/<relativePath>`; returns null when the asset does not exist. */
    fun open(relativePath: String): InputStream?
}

/** Production source backed by the APK's AssetManager. */
class AndroidWebAssetSource(context: Context) : WebAssetSource {
    private val appContext = context.applicationContext ?: context

    override fun open(relativePath: String): InputStream? =
        runCatching { appContext.assets.open("$WEB_ROOT/$relativePath") }.getOrNull()

    private companion object {
        const val WEB_ROOT = "web"
    }
}

internal object WebAssets {
    /** Matches the 6 bespoke art files and any future companion images. */
    private val SAFE_ART_NAME = Regex("^[A-Za-z0-9_-]{1,64}\\.(jpg|jpeg|png|webp)$")

    /** Returns the filename if it is a plain, traversal-free art file name; otherwise null. */
    fun sanitizeArtName(raw: String?): String? {
        val name = raw?.trim().orEmpty()
        if (name.isEmpty() || ".." in name || '/' in name || '\\' in name) return null
        return name.takeIf { SAFE_ART_NAME.matches(it) }
    }

    fun contentTypeForArt(name: String): ContentType = when (name.substringAfterLast('.').lowercase()) {
        "png" -> ContentType.Image.PNG
        "webp" -> ContentType("image", "webp")
        else -> ContentType.Image.JPEG
    }

    val HTML: ContentType = ContentType.Text.Html.withCharset(Charsets.UTF_8)
    val CSS: ContentType = ContentType.Text.CSS.withCharset(Charsets.UTF_8)
    val JS: ContentType = ContentType.Application.JavaScript.withCharset(Charsets.UTF_8)
}
