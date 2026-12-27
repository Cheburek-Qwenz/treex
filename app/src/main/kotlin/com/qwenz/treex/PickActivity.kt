package com.qwenz.treex

import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.os.Bundle
import android.provider.DocumentsContract
import com.qwenz.treex.docs.DOCUMENTS
import com.qwenz.treex.docs.mimeOf
import java.io.File

/** Treex as a file chooser: another app asks for content, the user picks, it gets read access. */
class PickActivity : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type)
        model.picker = PickRequest(
            multiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false),
            accepts = { path ->
                val mime = mimeOf(File(path).name)
                types.isEmpty() || types.any { ClipDescription.compareMimeTypes(mime, it) }
            },
            onPick = ::give,
            onCancel = ::finish,
        )
    }

    private fun give(paths: List<String>) {
        val uris = paths.map { DocumentsContract.buildDocumentUri(DOCUMENTS, it) }
        val result = Intent().setData(uris.first()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        result.clipData = ClipData.newRawUri(null, uris.first())
            .apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}
