package com.bratai.assistant.wake

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.Intent as SpeechIntent

// Не используем платные wake-word SDK: непрерывный цикл SpeechRecognizer
// с проверкой слова-активатора (WakeWordDetector). ForegroundService
// с типом microphone — обязательное условие на Android 14+.
class WakeWordService : Service(), RecognitionListener {

    companion object {
        const val ACTION_START = "com.bratai.assistant.wake.START"
        const val ACTION_STOP = "com.bratai.assistant.wake.STOP"
        const val ACTION_RESUME = "com.bratai.assistant.wake.RESUME"

        const val CHANNEL_ID = "brat_wake"
        const val NOTIFICATION_ID = 42

        // Ошибки подряд, после которых цикл останавливается.
        const val MAX_CONSECUTIVE_ERRORS = 5

        // Батарея ниже этого процента — режим «постоянно» выключается.
        const val BATTERY_LIMIT = 15

        private const val KEY_BATTERY_NOTIFIED = "battery_notified"

        // Живой флаг для UI: сфера и пилюля знают, что служба слушает.
        @Volatile
        var isRunning = false
    }

    private var recognizer: SpeechRecognizer? = null

    private var consecutiveErrors = 0

    private var userStopped = false

    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onCreate() {
        super.onCreate()

        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "БРАТ слушает",
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {

            ACTION_STOP -> {
                userStopped = true
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                startLoop()
                return START_STICKY
            }

            else -> {
                isRunning = true
                startForegroundWithNotification()
                checkBattery()
                startLoop()
                return START_STICKY
            }
        }
    }

    private fun startLoop() {

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(this)
        }

        startListening()
    }

    private fun startListening() {

        val intent = SpeechIntent(
            RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                800L
            )
        }

        try {
            recognizer?.startListening(intent)
        } catch (e: Exception) {
            scheduleRestart()
        }
    }

    private fun scheduleRestart() {
        handler.postDelayed({ startListening() }, 400)
    }

    override fun onResults(results: Bundle?) {

        consecutiveErrors = 0

        val phrase = results
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()

        if (!phrase.isNullOrBlank()) {

            when (WakeWordDetector.detect(phrase)) {

                WakeWordDetector.Detection.WAKE_ONLY -> {
                    signalActivation()
                    launchMainActivity()
                    return
                }

                WakeWordDetector.Detection.COMMAND -> {
                    signalActivation()
                    launchMainActivity(stripActivator = phrase)
                    return
                }

                WakeWordDetector.Detection.NONE -> {
                    // Чужой разговор — просто продолжаем слушать.
                }
            }
        }

        startListening()
    }

    override fun onError(error: Int) {

        consecutiveErrors++

        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            stopSelf()
            return
        }

        scheduleRestart()
    }

    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    // Короткий звук и вибро при срабатывании активатора.
    private fun signalActivation() {

        @Suppress("DEPRECATION")
        val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator

        vibrator.vibrate(
            VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)
        )

        try {
            val tone = android.media.ToneGenerator(
                android.media.AudioManager.STREAM_NOTIFICATION,
                80
            )

            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 150)

            handler.postDelayed({ tone.release() }, 300)
        } catch (e: Exception) {
            // Без звука тоже работаем.
        }
    }

    private fun launchMainActivity(stripActivator: String? = null) {

        val intent = Intent(this, com.bratai.assistant.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("wake_command", stripActivator ?: "")
            putExtra("wake_start_listening", stripActivator == null)
        }

        try {
            startActivity(intent)
        } catch (e: Exception) {
            // Активность недоступна — продолжаем слушать.
        }

        // Пока говорит Activity, свой цикл останавливаем, чтобы микрофон
        // не конфликтовал.
        recognizer?.destroy()
        recognizer = null
    }

    private fun startForegroundWithNotification() {

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, com.bratai.assistant.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WakeWordService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("БРАТ слушает")
            .setContentText("Скажи «Брат» — и я начну слушать")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Выключить",
                    stopIntent
                ).build()
            )
            .setOngoing(true)
            .build()

        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )
    }

    // Батарея < 15% → режим «постоянно» переключается на «только на экране»,
    // сообщаем один раз.
    private fun checkBattery() {

        val batteryManager = getSystemService(BATTERY_SERVICE) as BatteryManager

        val percent = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

        if (percent in 1..BATTERY_LIMIT) {

            val preferences = getSharedPreferences("brat_settings", MODE_PRIVATE)

            val notified = preferences.getBoolean(KEY_BATTERY_NOTIFIED, false)

            if (!notified) {

                preferences.edit()
                    .putInt("wake_mode", WakeMode.toNumber(WakeMode.SCREEN))
                    .putBoolean(KEY_BATTERY_NOTIFIED, true)
                    .apply()

                val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

                val notice = Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("БРАТ: экономлю батарею")
                    .setContentText("Заряд ниже 15% — прослушивание переключено на «только на экране»")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .build()

                manager.notify(NOTIFICATION_ID + 1, notice)

                stopSelf()
            }
        }
    }

    // Перезапуск после смерти службы — не чаще раза в минуту.
    override fun onDestroy() {

        isRunning = false

        recognizer?.destroy()
        recognizer = null

        if (!userStopped) {

            val restart = PendingIntent.getService(
                this,
                2,
                Intent(this, WakeWordService::class.java).apply {
                    action = ACTION_RESUME
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val alarmManager = getSystemService(ALARM_SERVICE) as android.app.AlarmManager

            alarmManager.set(
                android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                android.os.SystemClock.elapsedRealtime() + 60_000,
                restart
            )
        }

        super.onDestroy()
    }
}
