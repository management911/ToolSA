package com.example.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ComponentShortcutActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComponentShortcutTest {

    @Test
    fun buildComponentShortcutId_isBoundedAndDistinctForLongNames() {
        val pkg = "com.example.verylong.package.identifier.for_testing"
        val compA = "$pkg.ui.activities.DeepNestedSettingsFragmentHostActivityA"
        val compB = "$pkg.ui.activities.DeepNestedSettingsFragmentHostActivityB"

        val idA = AppManagerRepository.buildComponentShortcutId(pkg, compA)
        val idB = AppManagerRepository.buildComponentShortcutId(pkg, compB)

        assertTrue(idA.length <= 96)
        assertTrue(idB.length <= 96)
        assertNotEquals(idA, idB)
        assertEquals(idA, AppManagerRepository.buildComponentShortcutId(pkg, compA))
    }

    @Test
    fun buildComponentShortcutIntent_targetsTrampolineWithUniqueDataAndExtras() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intentA = AppManagerRepository.buildComponentShortcutIntent(
            context = context,
            packageName = "com.android.settings",
            componentClass = "com.android.settings.Settings\$WifiSettingsActivity",
            type = AppComponentType.ACTIVITY
        )
        val intentB = AppManagerRepository.buildComponentShortcutIntent(
            context = context,
            packageName = "com.android.settings",
            componentClass = "com.android.settings.Settings\$BluetoothSettingsActivity",
            type = AppComponentType.SERVICE
        )

        assertEquals(ComponentShortcutActivity.ACTION_LAUNCH_COMPONENT_SHORTCUT, intentA.action)
        assertEquals(ComponentShortcutActivity::class.java.name, intentA.component?.className)
        assertEquals("com.android.settings", intentA.getStringExtra(ComponentShortcutActivity.EXTRA_PACKAGE_NAME))
        assertEquals(
            "com.android.settings.Settings\$WifiSettingsActivity",
            intentA.getStringExtra(ComponentShortcutActivity.EXTRA_COMPONENT_CLASS)
        )
        assertEquals(AppComponentType.ACTIVITY.name, intentA.getStringExtra(ComponentShortcutActivity.EXTRA_COMPONENT_TYPE))
        assertEquals(AppComponentType.SERVICE.name, intentB.getStringExtra(ComponentShortcutActivity.EXTRA_COMPONENT_TYPE))
        assertNotEquals(intentA.data, intentB.data)
    }

    @Test
    fun shortcutAndLaunch_rejectProvidersAndUnsafeTokens() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppManagerRepository(context)

        val providerShortcut = repo.createDesktopComponentShortcut(
            packageName = "com.example.demo",
            componentClass = "com.example.demo.MyProvider",
            componentType = AppComponentType.PROVIDER,
            shortcutLabel = "Provider"
        )
        assertFalse(providerShortcut.success)

        val unsafeShortcut = repo.createDesktopComponentShortcut(
            packageName = "com.example.demo; rm -rf /",
            componentClass = "com.example.demo.MainActivity",
            componentType = AppComponentType.ACTIVITY,
            shortcutLabel = "Bad"
        )
        assertFalse(unsafeShortcut.success)

        val providerLaunch = repo.launchComponent(
            packageName = "com.example.demo",
            componentClass = "com.example.demo.MyProvider",
            type = AppComponentType.PROVIDER
        )
        assertFalse(providerLaunch.success)

        val unsafeLaunch = repo.launchComponent(
            packageName = "com.example.demo",
            componentClass = "com.example.demo.MainActivity && id",
            type = AppComponentType.ACTIVITY
        )
        assertFalse(unsafeLaunch.success)
    }
}
