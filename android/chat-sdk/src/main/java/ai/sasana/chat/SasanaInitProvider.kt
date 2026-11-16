package ai.sasana.chat

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Captures the application context at app start (before any host code runs), so that
 * [Sasana.reset] can forget stored ids even when the app logs out before calling configure().
 * It exposes no data.
 */
internal class SasanaInitProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.applicationContext?.let { if (Sasana.appContext == null) Sasana.appContext = it }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
