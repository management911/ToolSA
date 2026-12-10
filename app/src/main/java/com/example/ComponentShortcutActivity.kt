package com.example

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.data.AppComponentType
import com.example.data.AppManagerRepository
import java.util.concurrent.Executors

/**
 * Translucent trampoline activity launched directly when the user taps a pinned
 * component shortcut on the home screen. Dispatches the target Activity, Service,
 * or BroadcastReceiver (using direct Intent or Shizuku/Root fallback) and finishes
 * cleanly without disturbing the main app task.
 */
class ComponentShortcutActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(launchIntent: Intent?) {
        val packageName = launchIntent?.getStringExtra(EXTRA_PACKAGE_NAME)
            ?: launchIntent?.data?.pathSegments?.getOrNull(0)
            ?: ""
        val componentClass = launchIntent?.getStringExtra(EXTRA_COMPONENT_CLASS)
            ?: launchIntent?.data?.pathSegments?.getOrNull(1)
            ?: ""
        val typeName = launchIntent?.getStringExtra(EXTRA_COMPONENT_TYPE)
            ?: AppComponentType.ACTIVITY.name

        if (packageName.isBlank() || componentClass.isBlank()) {
            Toast.makeText(
                applicationContext,
                "بيانات الاختصار غير مكتملة.",
                Toast.LENGTH_SHORT
            ).show()
            finish()
            return
        }

        val componentType = runCatching { AppComponentType.valueOf(typeName) }
            .getOrDefault(AppComponentType.ACTIVITY)

        val appContext = applicationContext
        val mainHandler = Handler(Looper.getMainLooper())

        shortcutExecutor.execute {
            val result = AppManagerRepository(appContext).launchComponent(
                packageName = packageName,
                componentClass = componentClass,
                type = componentType
            )
            mainHandler.post {
                if (!result.success || componentType != AppComponentType.ACTIVITY) {
                    Toast.makeText(
                        appContext,
                        result.message,
                        if (result.success) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
                    ).show()
                }
                if (!isFinishing && !isDestroyed) {
                    finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_LAUNCH_COMPONENT_SHORTCUT = "com.example.ACTION_LAUNCH_COMPONENT_SHORTCUT"
        const val EXTRA_PACKAGE_NAME = "extra_shortcut_package_name"
        const val EXTRA_COMPONENT_CLASS = "extra_shortcut_component_class"
        const val EXTRA_COMPONENT_TYPE = "extra_shortcut_component_type"

        private val shortcutExecutor = Executors.newSingleThreadExecutor()
    }
}
