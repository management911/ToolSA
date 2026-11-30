package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import rikka.shizuku.Shizuku

data class ShizukuStatus(
    val isInstalled: Boolean = false,
    val isBinderAlive: Boolean = false,
    val hasPermission: Boolean = false,
    val shouldShowRationale: Boolean = false,
    val uid: Int? = null,
    val apiVersion: Int? = null,
    val statusText: String = "غير مفعل"
)

/**
 * Manages Shizuku binder lifecycle, permission checks, and user-authorized permission requests.
 */
object ShizukuBridge {

    const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
    const val SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases"
    const val REQUEST_CODE_SHIZUKU = 1001

    private var binderReceivedListener: Shizuku.OnBinderReceivedListener? = null
    private var binderDeadListener: Shizuku.OnBinderDeadListener? = null
    private var permissionResultListener: Shizuku.OnRequestPermissionResultListener? = null

    fun isShizukuInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun readStatus(context: Context): ShizukuStatus {
        val installed = isShizukuInstalled(context)
        val binderAlive = try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

        if (!binderAlive) {
            return ShizukuStatus(
                isInstalled = installed,
                isBinderAlive = false,
                hasPermission = false,
                shouldShowRationale = false,
                uid = null,
                apiVersion = null,
                statusText = if (installed) {
                    "تطبيق Shizuku مثبت ولكن الخدمة غير مشغّلة حالياً"
                } else {
                    "تطبيق Shizuku غير مثبت على الجهاز"
                }
            )
        }

        val granted = try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }

        val rationale = if (!granted) {
            try {
                Shizuku.shouldShowRequestPermissionRationale()
            } catch (_: Throwable) {
                false
            }
        } else {
            false
        }

        val version = try {
            Shizuku.getVersion()
        } catch (_: Throwable) {
            null
        }

        val uid = if (granted) {
            try {
                Shizuku.getUid()
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        val label = when {
            granted -> "تم منح صلاحية Shizuku بنجاح (UID: ${uid ?: "?"})"
            rationale -> "تم رفض صلاحية Shizuku مسبقاً — اسمح بها من داخل تطبيق Shizuku"
            else -> "خدمة Shizuku نشطة وبانتظار منح الصلاحية"
        }

        return ShizukuStatus(
            isInstalled = installed,
            isBinderAlive = true,
            hasPermission = granted,
            shouldShowRationale = rationale,
            uid = uid,
            apiVersion = version,
            statusText = label
        )
    }

    fun registerListeners(onStatusUpdated: (grantedCode: Int?) -> Unit) {
        unregisterListeners()

        val received = Shizuku.OnBinderReceivedListener { onStatusUpdated(null) }
        val dead = Shizuku.OnBinderDeadListener { onStatusUpdated(null) }
        val permResult = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                onStatusUpdated(grantResult)
            }
        }

        binderReceivedListener = received
        binderDeadListener = dead
        permissionResultListener = permResult

        try {
            Shizuku.addBinderReceivedListenerSticky(received)
            Shizuku.addBinderDeadListener(dead)
            Shizuku.addRequestPermissionResultListener(permResult)
        } catch (_: Throwable) {
        }
    }

    fun unregisterListeners() {
        try {
            binderReceivedListener?.let { Shizuku.removeBinderReceivedListener(it) }
            binderDeadListener?.let { Shizuku.removeBinderDeadListener(it) }
            permissionResultListener?.let { Shizuku.removeRequestPermissionResultListener(it) }
        } catch (_: Throwable) {
        } finally {
            binderReceivedListener = null
            binderDeadListener = null
            permissionResultListener = null
        }
    }

    fun requestPermission(context: Context): String {
        val status = readStatus(context)
        if (!status.isBinderAlive) {
            return if (status.isInstalled) {
                "يرجى فتح تطبيق Shizuku وتشغيل الخدمة أولاً عبر التصحيح اللاسلكي أو ADB."
            } else {
                "يرجى تثبيت تطبيق Shizuku وتشغيل خدمته أولاً لطلب الصلاحية."
            }
        }

        if (status.hasPermission) {
            return "صلاحية Shizuku ممنوحة بالفعل لهذا التطبيق."
        }

        if (status.shouldShowRationale) {
            return "تم رفض الصلاحية مسبقاً. يمكنك تفعيلها يدوياً من قائمة التطبيقات المصرح لها داخل Shizuku."
        }

        return try {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            "تم إرسال طلب صلاحية Shizuku..."
        } catch (e: Throwable) {
            "تعذر طلب صلاحية Shizuku: ${e.localizedMessage ?: "خطأ غير معروف"}"
        }
    }

    fun openShizukuApp(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE_NAME)
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } else {
            try {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_RELEASES_URL)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            } catch (_: Exception) {
            }
            false
        }
    }
}
