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
import org.json.JSONArray
import org.json.JSONObject

data class CineMakerErrorReport(
    val id: String,
    val timestamp: String,
    val stage: String,
    val category: String,
    val errorCode: String,
    val userMessage: String,
    val technicalDetails: String
) {
    fun asText(): String = buildString {
        appendLine("CineMaker AI error report")
        appendLine("Report ID: " + id)
        appendLine("Time: " + timestamp)
        appendLine("Stage: " + stage)
        appendLine("Category: " + category)
        appendLine("Error code: " + errorCode)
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
    private const val KEY_HISTORY = "error_report_history"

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
            errorCode = (error as? CineMakerActionException)?.diagnosticCode?.code
                ?: CineMakerErrorCode.resolve(stage, category).code,
            userMessage = error.message?.takeIf { it.isNotBlank() } ?: "علت دقیق خطا از پیام سیستم مشخص نشد.",
            technicalDetails = writer.toString()
        )
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = JSONArray()
        history.put(JSONObject().put("id", report.id).put("time", report.timestamp)
            .put("stage", report.stage).put("category", report.category).put("errorCode", report.errorCode).put("report", report.asText()))
        val previous = try { JSONArray(prefs.getString(KEY_HISTORY, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        for (index in 0 until minOf(previous.length(), 19)) {
            history.put(previous.optJSONObject(index) ?: JSONObject())
        }
        prefs.edit().putString(KEY_REPORT, report.asText())
            .putString(KEY_HISTORY, history.toString()).apply()
        Log.e("CineMakerDiagnostics", report.asText(), error)
        return report
    }

    fun latestText(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_REPORT, null)

    fun clearLatest(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_REPORT).apply()
    }
}
