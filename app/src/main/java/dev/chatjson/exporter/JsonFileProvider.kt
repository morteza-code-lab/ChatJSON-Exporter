package dev.chatjson.exporter

import android.net.Uri
import androidx.core.content.FileProvider

class JsonFileProvider : FileProvider() {
    // Some platforms use application/octet-stream for the .json extension.
    override fun getType(uri: Uri): String? =
        if (uri.lastPathSegment?.endsWith(".json") == true) "application/json" else super.getType(uri)
}
