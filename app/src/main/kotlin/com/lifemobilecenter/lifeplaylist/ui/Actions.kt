package com.lifemobilecenter.lifeplaylist.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity

fun Context.openLink(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
} catch (e: ActivityNotFoundException) {
    Toast.makeText(this, "No app can open this link.", Toast.LENGTH_SHORT).show()
}

fun Context.shareFiles(files: List<DownloadEntity>) {
    val uris = ArrayList(files.mapNotNull { it.uri }.map(Uri::parse))
    if (uris.isEmpty()) return
    val type = when {
        files.all { it.isAudio } -> "audio/*"
        files.none { it.isAudio } -> "video/*"
        else -> "*/*"
    }
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        this.type = type
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        clipData = ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(intent, "Share"))
}
