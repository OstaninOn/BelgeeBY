package by.belgeeby.linkbridge.car

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import java.util.Locale

// Android requires an enabled listener to query other apps' active media sessions.
// No notification callbacks, storage, forwarding or notification actions.
class FtMusicAccess : NotificationListenerService()

internal class FtSongControls(context: Context) {
    private val app = context.applicationContext
    private val listener = ComponentName(app, FtMusicAccess::class.java)
    private val sessions = app.getSystemService(MediaSessionManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    data class Ui(val reason: String, val seek: Boolean = false, val canLike: Boolean = false,
                  val liked: Boolean? = null, val position: Long? = null, val duration: Long = 0,
                  val canDislike: Boolean = false, val disliked: Boolean = false)
    private data class Target(val ui: Ui, val controller: MediaController? = null,
                              val action: PlaybackState.CustomAction? = null, val ratingType: Int = 0,
                              val negative: PlaybackState.CustomAction? = null)

    private fun clean(value: String?) = value.orEmpty().trim().lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")

    // +1 adds a favourite, -1 removes it. Never treat a dislike as an unlike.
    private fun kind(action: PlaybackState.CustomAction): Int {
        val label = clean(action.name.toString())
        val id = clean(action.action).replace(Regex("[^a-z0-9]+"), "_")
        fun token(s: String) = id == s || id.endsWith("_" + s)
        if (label.startsWith("отменить дизлайк") || token("remove_dislike") || token("undislike")) return -2
        if (label == "не нравится" || label == "мне не нравится" || label == "dislike" ||
            label == "меньше такого" || token("not_like") || token("dislike") || token("dislike_track")) return 2
        if (id.contains("dislike") || label.contains("не нравится")) return 0
        if (label.startsWith("убрать из любим") || label.startsWith("убрать из избран") ||
            label.startsWith("удалить из любим") || label.startsWith("убрать лайк") ||
            label.startsWith("снять лайк") || label == "unlike" || label.startsWith("remove from favorites") ||
            token("remove_like") || token("unlike") || token("unlike_track")) return -1
        if (label == "нравится" || label == "мне нравится" || label == "поставить лайк" ||
            label.startsWith("добавить в любим") || label.startsWith("добавить в избран") ||
            label == "like" || label == "add to favorites" ||
            (!id.contains("toggle") && (token("like") || token("like_track") || token("add_like")))) return 1
        return 0
    }

    private fun resolve(song: MusicReading?): Target {
        fun missing(s: String) = Target(Ui(s))
        if (notifications?.isNotificationListenerAccessGranted(listener) != true)
            return missing("На телефоне разрешите доступ к уведомлениям для AA-FreeTUGA")
        if (song == null || song.title.isBlank()) return missing("Включите трек в Яндекс Музыке")
        val c = sessions?.getActiveSessions(listener)?.firstOrNull { candidate ->
            if (candidate.packageName != "ru.yandex.music") return@firstOrNull false
            val m = candidate.metadata ?: return@firstOrNull false
            val title = m.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            val artist = clean(m.getString(MediaMetadata.METADATA_KEY_ARTIST))
            val current = clean(song.artist)
            clean(title) == clean(song.title) && (artist.isEmpty() || current.isEmpty() ||
                artist.contains(current) || current.contains(artist)) &&
                (song.state != "playing" || candidate.playbackState?.state == PlaybackState.STATE_PLAYING)
        } ?: return missing("Проверьте, что в Android Auto выбрана Яндекс Музыка")
        val state = c.playbackState ?: return missing("Нет данных о воспроизведении")
        val m = c.metadata ?: return missing("Подождите загрузки трека")
        val length = m.getLong(MediaMetadata.METADATA_KEY_DURATION).takeIf { it > 0 } ?: (song.totalSec * 1000L)
        val seek = length > 0 && (state.actions and PlaybackState.ACTION_SEEK_TO) != 0L
        val rating = m.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
        val known = when (rating?.ratingStyle) {
            Rating.RATING_HEART -> rating?.hasHeart()
            Rating.RATING_THUMB_UP_DOWN -> rating?.isThumbUp
            else -> null
        }
        val choices = state.customActions.orEmpty().filter { kotlin.math.abs(kind(it)) == 1 }
        val down = rating != null && rating.ratingStyle == Rating.RATING_THUMB_UP_DOWN &&
            rating.isRated && !rating.isThumbUp
        val negative = state.customActions.orEmpty().filter { kotlin.math.abs(kind(it)) == 2 }
            .let { actions -> actions.singleOrNull() ?: actions.firstOrNull { kind(it) == (if (down) -2 else 2) } }
        val action = if (known == null) choices.singleOrNull()
            else choices.firstOrNull { kind(it) == (if (known) -1 else 1) }
        val ratingType = if ((c.ratingType == Rating.RATING_HEART || c.ratingType == Rating.RATING_THUMB_UP_DOWN) &&
            (state.actions and PlaybackState.ACTION_SET_RATING) != 0L) c.ratingType else 0
        val liked = known ?: action?.let { kind(it) == -1 }
        val pos = if (state.position < 0 || length <= 0) null else {
            val delta = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0)
                ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else 0L
            (state.position + delta).coerceIn(0L,length)
        }
        return Target(Ui("",seek,action != null || ratingType != 0,liked,pos,length,
            negative != null || ratingType == Rating.RATING_THUMB_UP_DOWN,
            down || negative?.let { kind(it) == -2 } == true),c,action,ratingType,negative)
    }

    fun read(song: MusicReading?) = runCatching { resolve(song).ui }.getOrElse { Ui("Сеанс музыки недоступен") }

    data class Row(val id: Long, val label: String)
    fun queue(song: MusicReading?): Pair<List<Row>,String> = runCatching {
        val t = resolve(song)
        val rows = t.controller?.queue.orEmpty().map { item ->
            val desc = item.description
            Row(item.queueId,listOfNotNull(desc.title,desc.subtitle).joinToString("  ·  "))
        }
        rows to t.ui.reason.ifBlank { "Яндекс Музыка не передала очередь" }
    }.getOrElse { emptyList<Row>() to "Очередь недоступна" }

    fun select(song: MusicReading?, row: Row): String {
        return try {
            val t = resolve(song)
            val c = t.controller ?: return t.ui.reason
            if (row.id < 0 || ((c.playbackState?.actions ?: 0L) and PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM) == 0L)
                return "Плеер не разрешает выбор из очереди"
            if (c.queue.orEmpty().none { it.queueId == row.id &&
                listOfNotNull(it.description.title,it.description.subtitle).joinToString("  ·  ") == row.label })
                return "Очередь изменилась"
            c.transportControls.skipToQueueItem(row.id)
            ""
        } catch (_: RuntimeException) { "Не удалось переключить трек" }
    }

    fun send(song: MusicReading?, fraction: Float?, negative: Boolean = false): String {
        return try {
            val t = resolve(song)
            val controls = t.controller?.transportControls ?: return t.ui.reason
            if (fraction != null) {
                if (!t.ui.seek) return "Для этого трека перемотка недоступна"
                controls.seekTo((t.ui.duration * fraction.coerceIn(0f,1f).toDouble()).toLong())
            } else if (negative) {
                if (t.negative != null) controls.sendCustomAction(t.negative,t.negative.extras)
                else if (t.ratingType == Rating.RATING_THUMB_UP_DOWN) {
                    controls.setRating(if (t.ui.disliked) Rating.newUnratedRating(t.ratingType) else Rating.newThumbRating(false))
                } else return "Яндекс Музыка не передала команду дизлайка"
            } else if (t.action != null) {
                controls.sendCustomAction(t.action, t.action.extras)
            } else if (t.ratingType != 0) {
                val value = when {
                    t.ui.liked == true -> Rating.newUnratedRating(t.ratingType)
                    t.ratingType == Rating.RATING_HEART -> Rating.newHeartRating(true)
                    else -> Rating.newThumbRating(true)
                }
                controls.setRating(value)
            } else return "Яндекс Музыка не передала команду лайка"
            ""
        } catch (_: RuntimeException) { "Не удалось передать команду" }
    }
}
