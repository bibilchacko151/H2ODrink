package `in`.k15labs.health.h2odrink

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.k15labs.health.h2odrink.components.AlarmReceiver
import `in`.k15labs.health.h2odrink.ui.theme.H2ODrinkTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            H2ODrinkTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    AlarmScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun AlarmScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sharedPref = remember { context.getSharedPreferences("H2O_PREFS", Context.MODE_PRIVATE) }
    
    var intervalInput by remember { mutableStateOf(sharedPref.getInt("interval", 30).toString()) }
    var isAlarmActive by remember { mutableStateOf(sharedPref.getBoolean("is_active", false)) }
    var lastSetTime by remember { mutableStateOf(sharedPref.getLong("last_set_time", 0L)) }
    var nextTriggerTime by remember { mutableStateOf(sharedPref.getLong("next_trigger_time", 0L)) }

    LaunchedEffect(Unit) {
        while (true) {
            isAlarmActive = sharedPref.getBoolean("is_active", false)
            lastSetTime = sharedPref.getLong("last_set_time", 0L)
            nextTriggerTime = sharedPref.getLong("next_trigger_time", 0L)
            delay(1000)
        }
    }

    val timeFormatter = SimpleDateFormat("hh:mm:ss a", Locale.getDefault())

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            val interval = intervalInput.toIntOrNull() ?: 30
            startAlarmFlow(context, interval, sharedPref)
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = "H2O Drink Reminder", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        
        Spacer(modifier = Modifier.height(32.dp))

        if (isAlarmActive) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Reminder Info:", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Last Started: ${if (lastSetTime > 0) timeFormatter.format(Date(lastSetTime)) else "N/A"}")
                    Text("Next Alert: ${if (nextTriggerTime > 0) timeFormatter.format(Date(nextTriggerTime)) else "Waiting..."}")
                    Text("Interval: ${sharedPref.getInt("interval", 0)} minutes")
                }
            }
        }

        OutlinedTextField(
            value = intervalInput,
            onValueChange = { intervalInput = it },
            label = { Text("Interval (minutes)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            enabled = !isAlarmActive
        )

        Spacer(modifier = Modifier.height(24.dp))

        if (!isAlarmActive) {
            Button(
                onClick = {
                    val interval = intervalInput.toIntOrNull() ?: 30
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                            requestBackgroundPermissionsAndStart(context, interval, sharedPref)
                        } else {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } else {
                        requestBackgroundPermissionsAndStart(context, interval, sharedPref)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Start Reminders")
            }
        } else {
            Button(
                onClick = {
                    cancelAlarm(context, sharedPref)
                    Toast.makeText(context, "Reminders Stopped", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Stop Reminders")
            }
        }
    }
}

private fun requestBackgroundPermissionsAndStart(context: Context, interval: Int, sharedPref: SharedPreferences) {
    // 1. Check for Exact Alarm permission (Android 12+)
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
        Toast.makeText(context, "Please allow 'Alarms & Reminders'", Toast.LENGTH_LONG).show()
        context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
        return
    }

    // 2. Suggest disabling battery optimization for true background work
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (!powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
            Toast.makeText(context, "To ensure reminders work in background, please disable battery optimization", Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
            // We don't return here because we want to start the alarm anyway, even if they don't disable it yet
        }
    }

    startAlarmFlow(context, interval, sharedPref)
}

private fun startAlarmFlow(context: Context, intervalMinutes: Int, sharedPref: SharedPreferences) {
    setRepeatingAlarm(context, intervalMinutes, sharedPref)
}

private fun setRepeatingAlarm(context: Context, intervalMinutes: Int, sharedPref: SharedPreferences) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, AlarmReceiver::class.java)
    val pendingIntent = PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val currentTime = System.currentTimeMillis()
    val triggerTime = currentTime + (intervalMinutes * 60 * 1000L)

    sharedPref.edit()
        .putInt("interval", intervalMinutes)
        .putBoolean("is_active", true)
        .putLong("last_set_time", currentTime)
        .putLong("next_trigger_time", triggerTime)
        .apply()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
    } else {
        alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
    }
    Toast.makeText(context, "Reminder set for every $intervalMinutes mins!", Toast.LENGTH_SHORT).show()
}

private fun cancelAlarm(context: Context, sharedPref: SharedPreferences) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, AlarmReceiver::class.java)
    val pendingIntent = PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    alarmManager.cancel(pendingIntent)
    sharedPref.edit()
        .putBoolean("is_active", false)
        .putLong("next_trigger_time", 0L)
        .apply()
}
