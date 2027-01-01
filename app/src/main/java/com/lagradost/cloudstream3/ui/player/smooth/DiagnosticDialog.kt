package com.lagradost.cloudstream3.ui.player.smooth

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.ui.applyGlass

fun diagnosticReport(context: Context): String = buildString {
    appendLine("CS Smooth ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
    appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    appendLine("ABI ${Build.SUPPORTED_ABIS.joinToString()}")
    appendLine("Smooth Motion: ${if (SmoothSettings.isEnabled(context)) "aktif" else "nonaktif"}, " +
            "didukung: ${SmoothSettings.isSupported(context)}, ${SmoothSettings.load(context)}")
    appendLine()
    append(DiagnosticLog.text().ifEmpty { context.getString(R.string.diagnostic_empty) })
}

fun showDiagnosticDialog(activity: Activity) {
    val report = diagnosticReport(activity)
    val pad = (16 * activity.resources.displayMetrics.density).toInt()
    val text = TextView(activity).apply {
        this.text = report
        typeface = Typeface.MONOSPACE
        textSize = 11f
        setTextIsSelectable(true)
        setPadding(pad, pad, pad, pad)
    }
    val dialog = AlertDialog.Builder(activity, R.style.AlertDialogCustom)
        .setTitle(R.string.diagnostic)
        .setView(ScrollView(activity).apply { addView(text) })
        .setPositiveButton(R.string.diagnostic_copy) { _, _ ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            safe { clipboard?.setPrimaryClip(ClipData.newPlainText("diagnostik", report)) }
        }
        .setNeutralButton(R.string.diagnostic_share) { _, _ ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            safe { activity.startActivity(Intent.createChooser(send, null)) }
        }
        .setNegativeButton(R.string.diagnostic_clear) { _, _ -> DiagnosticLog.clear() }
        .create()
    dialog.show()
    dialog.applyGlass()
}
