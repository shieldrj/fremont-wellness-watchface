package com.shieldrj.gameday

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.Instant

/** Asks for the score every few seconds while a game is on, then stops by itself. */
class GameService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wristUp = Channel<Unit>(Channel.CONFLATED)
    private lateinit var power: PowerManager
    private lateinit var wake: PowerManager.WakeLock

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            wristUp.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("game", "Live game", NotificationManager.IMPORTANCE_MIN))
        startForeground(
            1,
            Notification.Builder(this, "game").setSmallIcon(R.drawable.ic_football)
                .setContentTitle("Following the game").setOngoing(true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        power = getSystemService(PowerManager::class.java)
        wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gameday:live")
        wake.acquire(7 * 60 * 60 * 1000L)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON))
        scope.launch { follow() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false
        scope.cancel()
        unregisterReceiver(screen)
        if (wake.isHeld) wake.release()
        super.onDestroy()
    }

    private suspend fun follow() {
        Store.load(this)
        val held = TvDelay<JSONObject>()
        var latest: Game? = Store.game
        val shower = scope.launch {
            while (true) {
                val event = synchronized(held) { held.due(System.currentTimeMillis(), Store.delaySeconds * 1000L) }
                if (event != null && runCatching { Store.show(this@GameService, event) }.getOrDefault(false)) {
                    launch {
                        delay(20_500)
                        Store.redraw(this@GameService, all = false)
                    }
                }
                delay(250)
            }
        }
        var failures = 0
        while (latest?.isOn(Instant.now()) == true) {
            val id = latest.id
            runCatching {
                val event = Espn.event(Store.league(this), id)
                val next = Game.parse(event, Store.team(this))
                if (next != latest) {
                    Log.i(TAG, "seen ${next.them.score}-${next.us.score} ${next.period} ${next.clock} ${next.headline} ${next.spot}")
                    synchronized(held) { held.add(System.currentTimeMillis(), event) }
                    latest = next
                }
                failures = 0
            }.onFailure {
                failures++
                Log.w(TAG, "No answer ($failures): $it")
            }
            val wait = when {
                failures > 0 -> (3000L * failures).coerceAtMost(30_000)
                latest?.phase == Phase.BEFORE || latest?.period == "Halftime" -> 20_000L
                power.isInteractive -> 3_000L
                else -> 12_000L
            }
            // Raising the wrist asks again at once.
            withTimeoutOrNull(wait) { wristUp.receive() }
        }
        while (synchronized(held) { !held.isEmpty }) delay(500)
        delay(21_000) // a touchdown on the last play still gets its moment
        shower.cancel()
        WakeReceiver.arm(this)
        stopSelf()
    }

    companion object {
        @Volatile var running = false
            private set

        fun startIfOn(context: Context) {
            if (running || Store.game?.isOn(Instant.now()) != true) return
            // Refused when the app is in the background without an alarm. The next alarm tries again.
            runCatching { context.startForegroundService(Intent(context, GameService::class.java)) }
                .onFailure { Log.w(TAG, "Could not start following the game", it) }
        }
    }
}
