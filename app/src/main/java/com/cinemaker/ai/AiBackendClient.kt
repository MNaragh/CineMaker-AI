package com.cinemaker.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Provider-neutral health client.
 * The base URL is injected at build time; secrets never belong in the APK.
 */
object AiBackendClient {
    suspend fun checkHealth(): String = withContext(Dispatchers.IO) {
        val configured = BuildConfig.CINEMAKER_API_BASE_URL.trim().trimEnd('/')
        if (configured.isBlank()) {
            return@withContext "سرور هنوز تنظیم نشده است. اپ در حالت آفلاین قابل استفاده است؛ پس از انتخاب ارائه‌دهنده، آدرس HTTPS را وارد می‌کنیم."
        }
        require(configured.startsWith("https://", ignoreCase = true)) {
            "برای امنیت، آدرس سرور باید با HTTPS شروع شود."
        }
        val connection = (URL("$configured/v1/health").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code in 200..299) {
                "اتصال به سرور برقرار است. پاسخ سلامت سرویس دریافت شد (HTTP $code)."
            } else {
                "سرور پاسخ داد اما سرویس آماده نیست (HTTP $code)."
            }
        } finally {
            connection.disconnect()
        }
    }
}
