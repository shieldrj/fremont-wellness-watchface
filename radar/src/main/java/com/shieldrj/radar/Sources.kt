package com.shieldrj.radar

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.util.Log
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the Radar Ring face asks for, every 5 minutes and only while it is the face on the watch.
 * So with another face on, this app does nothing and uses no battery.
 */
abstract class Source : SuspendingComplicationDataSourceService() {

    abstract fun picture(): ByteArray?

    override fun getPreviewData(type: ComplicationType): ComplicationData? = answer()

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        val app = applicationContext
        val update = Store.scope.async { Store.refresh(app) }
        // The system stops waiting at 20 seconds. The first map of a new area can take longer, so send
        // what there is and ask again when it is done.
        if (withTimeoutOrNull(14_000) { update.await() } == null) {
            update.invokeOnCompletion { if (it == null) Store.tellFace(app) }
        }
        Log.i(TAG, "${javaClass.simpleName} sent")
        return answer()
    }

    private fun answer(): ComplicationData {
        val png = picture() ?: return NoDataComplicationData()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, LoopActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return PhotoImageComplicationData.Builder(
            Icon.createWithData(png, 0, png.size), PlainComplicationText.Builder(Store.words(this)).build()
        ).setTapAction(open).build()
    }
}

class MapService : Source() {
    override fun picture() = Store.map(this)
}

class RingService : Source() {
    override fun picture() = Store.ring(this)
}
