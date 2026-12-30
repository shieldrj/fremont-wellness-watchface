package com.shieldrj.gameday

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.util.Log
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountDownTimeReference
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** What the Bengals face asks for. Each answer also keeps the alarms and the game service alive. */
abstract class Source : SuspendingComplicationDataSourceService() {

    abstract fun answer(game: Game?): ComplicationData

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        Store.load(this)
        return answer(Store.game)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        Store.load(this)
        if (!GameService.running) {
            withTimeoutOrNull(8000) { Store.refresh(this@Source) }
            GameService.startIfOn(this)
            WakeReceiver.arm(this)
        }
        return answer(Store.game).also { Log.i(TAG, "${javaClass.simpleName} sent ${Store.game?.clock}") }
    }

    protected fun plain(text: String): ComplicationText = PlainComplicationText.Builder(text).build()

    protected fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, LiveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    protected fun picture(words: String, draw: (Canvas) -> Unit): ComplicationData {
        val bitmap = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        // As a PNG it is a few kilobytes on its way to the watch face, not a few hundred.
        val png = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
        bitmap.recycle()
        return PhotoImageComplicationData.Builder(Icon.createWithData(png.toByteArray(), 0, png.size()), plain(words))
            .setTapAction(openApp()).build()
    }

    protected fun words(game: Game?) =
        game?.let { "${it.us.name} ${it.us.score}, ${it.them.name} ${it.them.score}" } ?: "No game"
}

class FieldService : Source() {
    override fun answer(game: Game?) = picture(words(game)) { FieldArt.draw(this, it, game, Store.celebrating()) }
}

class AsleepFieldService : Source() {
    override fun answer(game: Game?) = picture(words(game)) { FieldArt.drawAsleep(this, it, game) }
}

/** The kickoff line. It has data only between games, and the face shows the weather and steps with it. */
class KickoffService : Source() {
    override fun answer(game: Game?): ComplicationData {
        val now = ZonedDateTime.now()
        val text = when {
            game == null -> plain("No game scheduled")
            game.phase != Phase.BEFORE -> return NoDataComplicationData()
            !game.timeSet || game.kickoff <= Instant.now() -> plain(game.kickoffText(now))
            else -> TimeDifferenceComplicationText.Builder(
                TimeDifferenceStyle.SHORT_DUAL_UNIT, CountDownTimeReference(game.kickoff)
            ).setMinimumTimeUnit(TimeUnit.MINUTES).setText("${game.kickoffText(now)}, in ^1").build()
        }
        return ShortTextComplicationData.Builder(text, plain("Next kickoff")).setTapAction(openApp()).build()
    }
}
