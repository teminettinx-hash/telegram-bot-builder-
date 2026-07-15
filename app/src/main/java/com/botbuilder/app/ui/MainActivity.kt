package com.botbuilder.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.botbuilder.app.data.local.AppDatabase
import com.botbuilder.app.data.local.SecureStore
import com.botbuilder.app.data.remote.TelegramApi
import com.botbuilder.app.databinding.ActivityMainBinding
import com.botbuilder.app.service.BotPollingService
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var secureStore: SecureStore
    private lateinit var db: AppDatabase

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op: bot still works without notification permission, just less visible */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        try {
            secureStore = SecureStore(applicationContext)
            db = AppDatabase.getInstance(applicationContext)
        } catch (e: Exception) {
            // Surface init failures instead of the app silently doing nothing
            Log.e("MainActivity", "Init failed", e)
            Toast.makeText(this, "Startup error: ${e.message}", Toast.LENGTH_LONG).show()
        }

        requestNotificationPermissionIfNeeded()

        binding.buttonSaveToken.setOnClickListener { saveToken() }
        binding.buttonStartBot.setOnClickListener { startBot() }
        binding.buttonStopBot.setOnClickListener { stopBot() }
        binding.buttonManageReplies.setOnClickListener {
            startActivity(Intent(this, com.botbuilder.app.ui.replies.AutoRepliesActivity::class.java))
        }

        // Restore saved token into the field so it's visible on relaunch
        secureStore.botToken?.let { binding.editTextToken.setText(it) }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun saveToken() {
        var token = binding.editTextToken.text.toString().trim()

        // Clean up common paste mistakes: accidental "bot" prefix, full URLs, @ symbols, stray spaces
        token = token
            .removePrefix("https://api.telegram.org/bot")
            .removePrefix("http://api.telegram.org/bot")
            .removePrefix("bot")
            .removePrefix("@")
            .replace(" ", "")
            .trim()

        val tokenPattern = Regex("""\d{6,10}:[A-Za-z0-9_-]{30,40}""")
        if (token.isEmpty()) {
            setStatus("Paste your bot token first", isError = true)
            return
        }
        if (!tokenPattern.matches(token)) {
            setStatus("That doesn't look like a bot token. In BotFather, use /mybots → your bot → API Token, and paste just that (starts with numbers, then a colon).", isError = true)
            return
        }

        setStatus("Checking token with Telegram…", isError = false)
        lifecycleScope.launch {
            try {
                val api = TelegramApi.create()
                val me = api.getMe(TelegramApi.getMeUrl(token))
                if (me.ok && me.result != null) {
                    secureStore.botToken = token
                    setStatus("Connected as @${me.result.username}", isError = false)
                    Toast.makeText(this@MainActivity, "Bot token saved", Toast.LENGTH_SHORT).show()
                } else {
                    setStatus("Telegram rejected this token — double check it in BotFather", isError = true)
                }
            } catch (e: Exception) {
                Log.e("MainActivity", "Token check failed", e)
                val friendly = when {
                    e.message?.contains("Unable to resolve host") == true -> "No internet connection"
                    e.message?.contains("timeout", ignoreCase = true) == true -> "Telegram took too long to respond, try again"
                    else -> "Couldn't connect: ${e.message}"
                }
                setStatus(friendly, isError = true)
            }
        }
    }

    private fun startBot() {
        if (secureStore.botToken.isNullOrBlank()) {
            setStatus("Save a valid bot token first", isError = true)
            return
        }
        try {
            val intent = Intent(this, BotPollingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            setStatus("Bot starting…", isError = false)
        } catch (e: Exception) {
            Log.e("MainActivity", "Failed to start service", e)
            setStatus("Couldn't start bot: ${e.message}", isError = true)
        }
        refreshStatus()
    }

    private fun stopBot() {
        stopService(Intent(this, BotPollingService::class.java))
        setStatus("Bot stopped", isError = false)
        refreshStatus()
    }

    private fun setStatus(text: String, isError: Boolean) {
        binding.textStatus.text = text
    }

    private fun refreshStatus() {
        lifecycleScope.launch {
            try {
                val ruleCount = db.replyRuleDao().count()
                binding.textRuleCount.text = ruleCount.toString()
                binding.textAiStatus.text = if (secureStore.aiEnabled) "ON" else "OFF"
            } catch (e: Exception) {
                Log.e("MainActivity", "Status refresh failed", e)
            }
        }
    }
}

