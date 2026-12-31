package com.shieldrj.radar

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Bundle
import android.util.Log
import android.view.View as Widget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The last hour of radar, playing full screen, with the next hour in words. Opens from a tap on the face.
 * It lets the screen sleep, as a stray tap opens it.
 *
 * To see somewhere else, start it with `--ef lat 39.1 --ef lon -84.5`, and with `--ez here true` to go back.
 */
class LoopActivity : Activity() {

    private class Shot(val picture: Bitmap, val minute: Long)

    private var scope: CoroutineScope? = null
    private lateinit var screen: LoopView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = LoopView(this)
        setContentView(screen)
        read(intent)
        if (!Store.allowed(this)) requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
        else askForAlways()
    }

    /** The face updates while this screen is closed, and Android asks for that separately. */
    private fun askForAlways() {
        if (checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 1 && Store.allowed(this)) askForAlways()
        load(force = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
        load(force = true)
    }

    private fun read(intent: Intent) {
        if (intent.hasExtra("lat")) {
            Store.pretend(this, Place(intent.getFloatExtra("lat", 0f).toDouble(), intent.getFloatExtra("lon", 0f).toDouble()))
        } else if (intent.getBooleanExtra("here", false)) Store.pretend(this, null)
    }

    override fun onStart() {
        super.onStart()
        load(force = false)
    }

    override fun onStop() {
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun load(force: Boolean) {
        scope?.cancel()
        scope = MainScope().also { s ->
            s.launch {
                val app = applicationContext
                screen.say("Loading radar")
                val shots = withContext(Dispatchers.Default) { runCatching { shots(app) }.onFailure { Log.w(TAG, "No loop: $it") }.getOrNull() }
                when {
                    shots == null -> screen.say("No signal")
                    shots.isEmpty() -> screen.say("Location is off")
                    else -> s.launch { play(shots, app) }
                }
                // The face gets the same fresh news. Not in this screen's scope, so closing it does not stop it halfway.
                Store.scope.async { if (Store.refresh(app, force)) Store.tellFace(app) }.await()
                screen.words = Store.words(app)
                screen.invalidate()
            }
        }
    }

    private suspend fun shots(c: Context): List<Shot> {
        val place = Store.place(c) ?: return emptyList()
        val view = Art.wideView(place)
        val ground = Art.ground(c, view, java.io.File(c.filesDir, "ground"), Store.cities(c), 408f, 236f)
        val frames = Store.lastHour(c, place.rounded())
        check(frames.isNotEmpty()) { "No radar pictures" }
        return frames.map { Shot(Art.map(ground, Art.rainLayer(view, place.rounded(), it.rain), view, null, c), it.minute) }
    }

    private suspend fun play(shots: List<Shot>, c: Context) {
        screen.words = Store.words(c)
        while (true) shots.forEachIndexed { i, shot ->
            screen.show(shot.picture, Store.clock(shot.minute))
            delay(if (i == shots.lastIndex) 1800 else 450)
        }
    }

    private class LoopView(context: Context) : Widget(context) {
        private var picture: Bitmap? = null
        private var time = ""
        var words = ""

        fun say(s: String) { if (picture == null) { words = s; invalidate() } }

        fun show(b: Bitmap, at: String) {
            picture = b
            time = at
            contentDescription = "Radar at $at. $words"
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.scale(width / 480f, height / 480f)
            canvas.drawColor(0xFF071019.toInt())
            val b = picture
            if (b == null) return Art.pill(context, canvas, words, 240f, 30f)
            canvas.drawBitmap(b, null, RectF(0f, 0f, 480f, 480f), null)
            Art.pill(context, canvas, time, 34f, 28f)
            Art.pill(context, canvas, words, 432f, 27f)
        }
    }
}
