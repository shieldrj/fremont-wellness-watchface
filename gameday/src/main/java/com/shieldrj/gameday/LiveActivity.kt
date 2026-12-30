package com.shieldrj.gameday

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint as Brush
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The same field, full screen. Tap it to set the TV delay. It lets the screen sleep, as a stray tap opens it.
 *
 * To try the app on another live game (Android ids are ESPN's), start it with
 * `--es league college-football --es team 97 --es event 401874427`, and with `--ez bengals true` to go back.
 * `--ez touchdown true` shows the touchdown screen for 20 seconds.
 */
class LiveActivity : Activity() {

    private var scope: CoroutineScope? = null
    private lateinit var field: View
    private lateinit var panel: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.load(this)
        field = FieldView(this).apply {
            contentDescription = "Live game. Tap to set the TV delay."
            setOnClickListener { panel.visibility = View.VISIBLE }
        }
        panel = delayPanel().apply { visibility = View.GONE }
        setContentView(FrameLayout(this).apply {
            addView(field)
            addView(panel)
        })
        readTestGame(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTestGame(intent)
    }

    private fun readTestGame(intent: Intent) {
        if (intent.getBooleanExtra("touchdown", false)) Store.celebrate(this)
        val event = intent.getStringExtra("event")
        if (event == null && !intent.getBooleanExtra("bengals", false)) return
        stopService(Intent(this, GameService::class.java))
        Store.follow(this, intent.getStringExtra("league"), intent.getStringExtra("team"), event)
        scope?.launch { catchUp() }
    }

    override fun onStart() {
        super.onStart()
        Store.onChange = { field.postInvalidate() }
        scope = MainScope().apply {
            launch { catchUp() }
            launch { while (true) { field.invalidate(); delay(1000) } }
        }
    }

    private suspend fun catchUp() {
        Store.refresh(this)
        GameService.startIfOn(this)
        WakeReceiver.arm(this)
    }

    override fun onStop() {
        Store.onChange = null
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun delayPanel(): View {
        val value = TextView(this).apply { textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; minWidth = 150 }
        fun show() { value.text = if (Store.delaySeconds == 0) "None" else "${Store.delaySeconds} s" }
        fun button(label: String, words: String, width: Int, tap: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFF0A0908.toInt())
            background = GradientDrawable().apply { cornerRadius = 48f; setColor(0xFFFB4F14.toInt()) }
            contentDescription = words
            layoutParams = LinearLayout.LayoutParams(width, 96)
            setOnClickListener { tap() }
        }
        fun step(label: String, words: String, by: Int) =
            button(label, words, 96) { Store.setDelay(this, Store.delaySeconds + by); show() }
        show()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xF20A0908.toInt())
            isClickable = true
            addView(TextView(context).apply { text = "TV delay"; textSize = 18f; setTextColor(0xFFFB4F14.toInt()); gravity = Gravity.CENTER })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                addView(step("−", "Less delay", -5))
                addView(value)
                addView(step("+", "More delay", 5))
            })
            addView(TextView(context).apply {
                text = "Holds the score back so it\ndoes not spoil the TV"
                textSize = 13f; setTextColor(0xFFC7D3CA.toInt()); gravity = Gravity.CENTER
            })
            addView(button("Done", "Done", 180) { panel.visibility = View.GONE }.apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = 16
            })
        }
    }

    private class FieldView(context: Context) : View(context) {
        private val grass = context.assets.open("field.png").use(BitmapFactory::decodeStream)
        private val time = Brush(Brush.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFF6EE.toInt()
            typeface = resources.getFont(R.font.barlow_bold)
            textSize = 78f
            textAlign = Brush.Align.CENTER
        }

        override fun onDraw(canvas: Canvas) {
            canvas.scale(width / 480f, height / 480f)
            canvas.drawBitmap(grass, null, RectF(0f, 0f, 480f, 480f), null)
            FieldArt.draw(context, canvas, Store.game, Store.celebrating())
            canvas.drawText(LocalTime.now().format(DateTimeFormatter.ofPattern("h:mm", Locale.US)), 320f, 184f, time)
        }
    }
}
