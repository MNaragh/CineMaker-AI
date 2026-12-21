package com.cinemaker.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CineMakerHome() }
    }
}

@Composable
fun CineMakerHome() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("CineMaker AI", style = MaterialTheme.typography.headlineLarge)
                Text("استودیوی ویدئوسازی سینمایی", style = MaterialTheme.typography.titleMedium)
                Text(
                    "نسخه آغازین؛ ابزارهای تدوین آفلاین در اولویت هستند و قابلیت‌های هوش مصنوعی آنلاین به‌صورت مرحله‌ای اضافه می‌شوند.",
                    style = MaterialTheme.typography.bodyMedium
                )
                var selectedMode by remember { mutableStateOf("ساخت ویدئو از عکس") }
                var status by remember { mutableStateOf("برای شروع، یک ابزار را انتخاب کنید.") }
                listOf("ساخت ویدئو از عکس", "تدوین ویدئو", "افکت‌های سینمایی", "حرکت دوربین").forEach { mode ->
                    OutlinedButton(
                        onClick = {
                            selectedMode = mode
                            status = "بخش «$mode» در حال آماده‌سازی است."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(mode) }
                }
                Text("انتخاب فعلی: $selectedMode", style = MaterialTheme.typography.titleSmall)
                Text(status, style = MaterialTheme.typography.bodySmall)
                Text("نسخه 0.1.0", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
