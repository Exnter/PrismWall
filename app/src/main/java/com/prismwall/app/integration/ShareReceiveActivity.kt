package com.prismwall.app.integration

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.ui.theme.PrismWallTheme
import kotlinx.coroutines.launch

class ShareReceiveActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uris = extractSharedUris(intent)
        if (uris.isEmpty()) {
            Toast.makeText(this, R.string.share_no_media, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val container = (application as PrismWallApplication).container

        setContent {
            PrismWallTheme {
                val albums by container.repository.albumsWithStatsFlow.collectAsState(initial = emptyList())
                val scope = rememberCoroutineScope()

                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(stringResource(R.string.share_add_to_album)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (albums.isEmpty()) {
                                Text(stringResource(R.string.no_albums_hint))
                            } else {
                                albums.forEach { album ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                scope.launch {
                                                    val added = container.repository.addMediaUris(album.id, uris)
                                                    Toast.makeText(
                                                        this@ShareReceiveActivity,
                                                        getString(R.string.added_items_count, added),
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    finish()
                                                }
                                            }
                                            .padding(vertical = 10.dp, horizontal = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(album.name, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text = "${album.itemCount}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        if (albums.isEmpty()) {
                            TextButton(onClick = {
                                scope.launch {
                                    val def = container.repository.ensureDefaultAlbum()
                                    val added = container.repository.addMediaUris(def.id, uris)
                                    Toast.makeText(
                                        this@ShareReceiveActivity,
                                        getString(R.string.added_items_count, added),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    finish()
                                }
                            }) {
                                Text(stringResource(R.string.action_confirm))
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { finish() }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
            }
            else -> emptyList()
        }
    }
}
