package com.prismwall.app.integration

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.prismwall.app.PrismWallApplication
import com.prismwall.app.R
import com.prismwall.app.domain.engine.ChangeReason
import kotlinx.coroutines.launch

class ShortcutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent?.action == Intent.ACTION_CREATE_SHORTCUT) {
            val launchIntent = Intent(this, ShortcutActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra(EXTRA_ACTION_TYPE, "NEXT")
            }
            @Suppress("DEPRECATION")
            val result = Intent().apply {
                putExtra(Intent.EXTRA_SHORTCUT_INTENT, launchIntent)
                putExtra(Intent.EXTRA_SHORTCUT_NAME, getString(R.string.action_next_wallpaper))
                putExtra(
                    Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                    Intent.ShortcutIconResource.fromContext(this@ShortcutActivity, R.drawable.ic_shortcut_next)
                )
            }
            setResult(Activity.RESULT_OK, result)
            finish()
            return
        }

        val actionType = intent?.getStringExtra(EXTRA_ACTION_TYPE) ?: "NEXT"
        val container = (application as PrismWallApplication).container

        lifecycleScope.launch {
            when (actionType) {
                "PAUSE_RESUME" -> {
                    val paused = container.rotationCoordinator.togglePause()
                    Toast.makeText(
                        this@ShortcutActivity,
                        if (paused) R.string.toast_paused else R.string.toast_resumed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                "PREVIOUS" -> {
                    container.rotationCoordinator.previousWallpaper()
                }
                else -> {
                    container.rotationCoordinator.nextWallpaper(ChangeReason.WIDGET)
                }
            }
            PrismWallWidgetProvider.refreshAllWidgets(applicationContext)
            finish()
        }
    }

    companion object {
        const val EXTRA_ACTION_TYPE = "action_type"
    }
}
