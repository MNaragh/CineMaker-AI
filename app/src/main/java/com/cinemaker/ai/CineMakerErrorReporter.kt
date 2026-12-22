package com.cinemaker.ai

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class CineMakerErrorReport(
    val id: String,
    val timestamp: String,
    val stage: String,
    val category: String,
    val userMessage: String,
    val technicalDetails: String
) {
    fun asText(): String = buildString {
        appendLine("CineMaker AI error report")
        appendLine("Report ID: " + id)
        appendLine("Time: " + timestamp)
        appendLine("Stage: " + stage)
        appendLine("Category: " + category)
        appendLine("Message: " + userMessage)
        appendLine("Device: " + Build.MANUFACTURER + " " + Build.MODEL)
        appendLine("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
        appendLine()
        appendLine("Technical details:")
        append(technicalDetails)
    }
}

object CineMakerErrorReporter {
    private const val PREFS = "cinemaker_diagnostics"
    private const val KEY_REPORT = "latest_error_report"

    fun record(context: Context, stage: String, error: Throwable, category: String = "UNCLASSIFIED"): CineMakerErrorReport {
        val id = UUID.randomUUID().toString().substring(0, 8).uppercase(Locale.US)
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        val report = CineMakerErrorReport(
            id = id,
            timestamp = timestamp,
            stage = stage,
            category = category,
            userMessage = error.message?.takeIf { it.isNotBlank() } ?: "علت دقیق خطا از پیام سیستم مشخص نشد.",
            technicalDetails = writer.toString()
        )
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_REPORT, report.asText()).apply()
        Log.e("CineMakerDiagnostics", report.asText(), error)
        return report
    }

    fun latestText(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REPORT, null)
}
