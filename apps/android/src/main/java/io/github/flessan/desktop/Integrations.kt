package io.github.flessan.desktop

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URISyntaxException

/**
 * The Custom external app: a link (a URI scheme, an https link, or an `intent:` URI) opened in an
 * app of the user's choice, optionally pinned to one package. Nothing is launched without a valid
 * link, and every failure comes back as a message for the user.
 */
object CustomApp {
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val linkPattern = Regex("[A-Za-z][A-Za-z0-9+.\\-]*:\\S+")

    /** A message for a package name that cannot be one, or null. A blank package is allowed. */
    fun packageError(value: String): String? {
        val trimmed = value.trim()
        return when {
            trimmed.isEmpty() -> null
            packagePattern.matches(trimmed) -> null
            else -> "Package names look like com.example.app, with no spaces."
        }
    }

    /** A message for a link that will not open, or null. Used before saving and before opening. */
    fun linkError(value: String): String? {
        val trimmed = value.trim()
        return when {
            trimmed.isEmpty() -> "Enter a link, such as vscode://file or https://example.com."
            trimmed.startsWith("intent:", ignoreCase = true) -> null
            linkPattern.matches(trimmed) -> null
            else -> "Use a link with a scheme, such as vscode://file or https://example.com."
        }
    }

    /** The intent that opens [link], aimed at [packageName] when one is set. */
    fun intentFor(link: String, packageName: String): Intent {
        val trimmed = link.trim()
        val intent = if (trimmed.startsWith("intent:", ignoreCase = true)) {
            Intent.parseUri(trimmed, Intent.URI_INTENT_SCHEME)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(trimmed))
        }
        if (packageName.isNotBlank()) intent.setPackage(packageName.trim())
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Opens the link. Returns null when an app opened, or the message to show when none did. */
    fun launch(context: Context, link: String, packageName: String): String? {
        linkError(link)?.let { return it }
        packageError(packageName)?.let { return it }
        return try {
            context.startActivity(intentFor(link, packageName))
            null
        } catch (_: ActivityNotFoundException) {
            if (packageName.isBlank()) {
                "No app on this device can open that link."
            } else {
                "${packageName.trim()} isn't installed, or it can't open that link."
            }
        } catch (_: URISyntaxException) {
            "That intent link isn't valid."
        } catch (_: SecurityException) {
            "Android blocked opening that link."
        }
    }
}
