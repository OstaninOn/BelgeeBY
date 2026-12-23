package by.belgeeby.linkbridge.car

import android.Manifest
import android.media.AudioManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.content.res.ColorStateList
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import kotlin.math.*

internal enum class DashboardKind(val title: String, val styles: List<String>, val key: String) {
    WEATHER("Погода", listOf("Компактный", "Классический", "Подробный"), "weather"),
    BATTERY("Заряд телефона", listOf("Цифровой", "Кольцо", "Батарея"), "battery"),
    SPEED("GPS-спидометр", listOf("Цифровой", "Стрелочный"), "speed"),
    MUSIC("Яндекс Музыка", listOf("Обложка с названием и управление", "Обложка, трек и управление"), "music"),
    VOLUME("Громкость", listOf("Горизонтально","Вертикально"),"volume"),
    LIGHT("Яркость", listOf("Горизонтально","Вертикально"),"light");
    val isLevel get() = this == VOLUME || this == LIGHT
}

private const val TRACK_FROM = 55f
private const val TRACK_TO = 192f
private const val LONG_SIDE = 260f
private const val SHORT_SIDE = 72f


private data class WeatherReading(val temp: Int, val feels: Int, val humidity: Int, val wind: Int, val code: Int, val time: Long)
private data class WidgetReading(val battery: Int? = null, val charging: Boolean = false, val speed: Int? = null, val weather: WeatherReading? = null, val music: MusicReading? = null)
internal enum class MusicCommand { PREVIOUS, TOGGLE, NEXT }
private val green = 0xFF00C853.toInt()
private val muted = 0xFFB8C6D0.toInt()

/** The same Canvas renderer draws actual widgets and gallery samples. */
private class DashboardTile(context: Context, private val kind: DashboardKind, var style: Int, private val sample: Boolean = false): View(context) {
    // The launcher and the style previews use the same wallpaper switch.
    private val wallpaperPrefs = context.applicationContext.getSharedPreferences(
        WallpaperPickerActivity.PREFS, Context.MODE_PRIVATE
    )
    private var nightMode = wallpaperPrefs.getBoolean(FtWallpapers.MODE, false)
    private fun tone(night: Int, day: Int) = if (nightMode) night else day
    private val widgetInk get() = tone(Color.WHITE, 0xFF10202C.toInt())
    private val secondary get() = tone(muted, 0xFF344A59.toInt())
    private val accent get() = tone(green, 0xFF006B39.toInt())

    private fun updateWidgetTheme() {
        nightMode = wallpaperPrefs.getBoolean(FtWallpapers.MODE, false)
        invalidate()
    }

    private val themeObserver = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == FtWallpapers.MODE || key == null) updateWidgetTheme()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        wallpaperPrefs.registerOnSharedPreferenceChangeListener(themeObserver)
        updateWidgetTheme()
    }

    override fun onDetachedFromWindow() {
        wallpaperPrefs.unregisterOnSharedPreferenceChangeListener(themeObserver)
        super.onDetachedFromWindow()
    }

    var reading = WidgetReading()
        set(value) { field = value; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val example = WidgetReading(87, true, 68, WeatherReading(-3,-7,74,16,2,0))
    private fun fill(c: Canvas, color: Int, l: Float,t: Float,r: Float,b: Float, radius: Float) {
        p.style=Paint.Style.FILL; p.color=color; c.drawRoundRect(l,t,r,b,radius,radius,p)
    }
    private fun line(c:Canvas,x:Float,y:Float,x2:Float,y2:Float,color:Int,width:Float) {
        p.color=color; p.strokeWidth=width; p.style=Paint.Style.STROKE; p.strokeCap=Paint.Cap.ROUND; c.drawLine(x,y,x2,y2,p); p.style=Paint.Style.FILL
    }
    private fun text(c:Canvas,value:String,x:Float,y:Float,size:Float,color:Int=widgetInk,bold:Boolean=false,align:Paint.Align=Paint.Align.CENTER) {
        p.style=Paint.Style.FILL;p.color=color;p.textSize=size;p.textAlign=align;p.typeface=if(bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(value,x,y,p)
    }
    private fun arc(c:Canvas,r:RectF,start:Float,sweep:Float,color:Int,stroke:Float) {
        p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=stroke;p.strokeCap=Paint.Cap.ROUND;c.drawArc(r,start,sweep,false,p);p.style=Paint.Style.FILL
    }
    private fun circle(c:Canvas,x:Float,y:Float,r:Float,color:Int){p.color=color;p.style=Paint.Style.FILL;c.drawCircle(x,y,r,p)}
    private fun temp(n:Int?)=n?.let{ if(it>0) "+$it°" else "$it°" } ?: "—°"
    private fun condition(code:Int?)=when(code){null->"Нет данных";0->"Ясно";1,2->"Перем. облачность";3->"Облачно";45,48->"Туман";in 51..67,in 80..82->"Дождь";in 71..77,85,86->"Снег";in 95..99->"Гроза";else->"Осадки"}
    private fun weatherIcon(c:Canvas,x:Float,y:Float,code:Int?) {
        if(code==null){text(c,"?",x,y+12,32f,secondary,true);return}
        if(code<=2){val sun=tone(0xFFFFB020.toInt(), 0xFFE78A00.toInt());circle(c,x-7,y-7,18f,sun);for(i in 0..7){val a=i*PI/4;val dx=cos(a).toFloat();val dy=sin(a).toFloat();line(c,x-7+dx*23,y-7+dy*23,x-7+dx*29,y-7+dy*29,sun,3f)}}
        if(code!=0){val col=tone(0xFFDBE8F0.toInt(), 0xFF577589.toInt());circle(c,x-18,y+7,15f,col);circle(c,x+1,y-2,20f,col);circle(c,x+21,y+8,13f,col);fill(c,col,x-31,y+4,x+34,y+22,11f)}
        if(code>=51){for(i in 0..2)line(c,x-17+i*17,y+28,x-21+i*17,y+36,tone(0xFF69B8FF.toInt(), 0xFF005C9F.toInt()),3f)}
    }
    private fun musicControls(c:Canvas,r:MusicReading?) {
        val centers=if(style==0) floatArrayOf(32f,80f,128f) else floatArrayOf(140f,184f,228f)
        val cy=if(style==0)136f else 98f
        centers.forEach { x -> fill(c,tone(0xED26323D.toInt(), 0x24304B60.toInt()),x-17f,cy-16f,x+17f,cy+16f,8f) }
        val col=widgetInk
        fun triangle(x:Float,dir:Float){
            val path=Path().apply{moveTo(x-dir*6f,cy-8f);lineTo(x+dir*6f,cy);lineTo(x-dir*6f,cy+8f);close()}
            p.style=Paint.Style.FILL;p.color=col;c.drawPath(path,p)
        }
        triangle(centers[0],-1f);line(c,centers[0]-8f,cy-8f,centers[0]-8f,cy+8f,col,2.5f)
        if(r?.state=="playing") {
            line(c,centers[1]-4f,cy-8f,centers[1]-4f,cy+8f,col,4f)
            line(c,centers[1]+4f,cy-8f,centers[1]+4f,cy+8f,col,4f)
        } else triangle(centers[1],1f)
        triangle(centers[2],1f);line(c,centers[2]+8f,cy-8f,centers[2]+8f,cy+8f,col,2.5f)
    }
    fun musicCommand(localX:Float,localY:Float):MusicCommand? {
        if(kind!=DashboardKind.MUSIC || width<=0 || height<=0)return null
        val w=if(style==0)160f else 260f;val h=if(style==0)160f else 120f
        val scale=min(width/w,height/h)
        val x=(localX-(width-w*scale)/2f)/scale;val y=(localY-(height-h*scale)/2f)/scale
        val cy=if(style==0)136f else 98f
        if(abs(y-cy)>24f)return null
        val centers=if(style==0)floatArrayOf(32f,80f,128f)else floatArrayOf(140f,184f,228f)
        val index=centers.indexOfFirst{abs(x-it)<=22f}
        return when(index){
            0 -> MusicCommand.PREVIOUS
            1 -> MusicCommand.TOGGLE
            2 -> MusicCommand.NEXT
            else -> null
        }
    }
    var percent = 65
        set(value) {
            if (value != field) { field = value; invalidate() }
        }

    // Same axis for painting and hit testing. Up and right increase the level.
    fun levelAt(x: Float, y: Float, clamp: Boolean): Int? {
        if (width <= 0 || height <= 0) return null
        val axis = if (style == 1) (1f - y / height) * LONG_SIDE else x / width * LONG_SIDE
        if (!clamp && (axis < TRACK_FROM - 13f || axis > TRACK_TO + 13f)) return null
        return ((axis - TRACK_FROM) * 100f / (TRACK_TO - TRACK_FROM)).roundToInt().coerceIn(0,100)
    }

    private fun drawLevel(c: Canvas) {
        val vertical = style == 1
        val w = if (vertical) SHORT_SIDE else LONG_SIDE
        val h = if (vertical) LONG_SIDE else SHORT_SIDE
        val saved = c.save()
        if (sample) {
            val fit = min(width / w, height / h)
            c.translate((width - fit*w)/2f, (height - fit*h)/2f)
            c.scale(fit, fit)
        } else c.scale(width / w, height / h)
        fill(c,tone(0xEA101B24.toInt(),0xCCFFFFFF.toInt()),1f,1f,w-1,h-1,18f)
        p.color=tone(0xFF455762.toInt(),0x66304B60.toInt())
        p.style=Paint.Style.STROKE
        p.strokeWidth=1.5f
        c.drawRoundRect(1f,1f,w-1,h-1,18f,18f,p)
        val light = kind == DashboardKind.LIGHT
        val ink = if (light) tone(0xFFFFB020.toInt(),0xFFAE5500.toInt()) else accent
        val x=if(vertical) 36f else 25f
        val y=if(vertical) 233f else 36f
        if (light) {
            circle(c,x,y,7f,ink)
            for(i in 0..7) {
                val dx=cos(i*PI/4).toFloat()
                val dy=sin(i*PI/4).toFloat()
                line(c,x+dx*10,y+dy*10,x+dx*14,y+dy*14,ink,2.4f)
            }
        } else {
            val shape=Path().apply {
                moveTo(x-12,y-5);lineTo(x-6,y-5);lineTo(x+1,y-11)
                lineTo(x+1,y+11);lineTo(x-6,y+5);lineTo(x-12,y+5);close()
            }
            p.style=Paint.Style.FILL
            p.color=widgetInk
            c.drawPath(shape,p)
            if(percent>0) {
                arc(c,RectF(x-5,y-8,x+9,y+8),-50f,100f,widgetInk,2.4f)
                if(percent>45) arc(c,RectF(x-10,y-13,x+14,y+13),-50f,100f,widgetInk,2.4f)
            } else {
                line(c,x+6,y-4,x+13,y+4,widgetInk,2f)
                line(c,x+6,y+4,x+13,y-4,widgetInk,2f)
            }
        }
        val value = TRACK_FROM + (TRACK_TO-TRACK_FROM)*percent.coerceIn(0,100)/100f
        fun track(end: Float,color: Int) {
            if(vertical) line(c,36f,h-TRACK_FROM,36f,h-end,color,9f)
            else line(c,TRACK_FROM,36f,end,36f,color,9f)
        }
        track(TRACK_TO,tone(0xFF455762.toInt(),0x40304B60))
        if(percent>0) track(value,ink)
        val cx=if(vertical) 36f else value
        val cy=if(vertical) h-value else 36f
        circle(c,cx,cy,10f,ink)
        circle(c,cx,cy,5f,Color.WHITE)
        text(c,if(percent<0) "—" else "$percent%",if(vertical) 36f else 229f,
            if(vertical) 36f else 42f,18f,widgetInk,true)
        c.restoreToCount(saved)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(width<=0||height<=0)return
        if(kind.isLevel) { drawLevel(canvas); return }
        val w=if(kind==DashboardKind.SPEED&&style==1 || kind==DashboardKind.BATTERY&&style==1 || kind==DashboardKind.MUSIC&&style==0) 160f else 260f
        val h=if(kind==DashboardKind.WEATHER&&style==2) 146f else if(w==160f)160f else 120f
        val scale=min(width/w,height/h)
        val saved=canvas.save();canvas.translate((width-w*scale)/2f,(height-h*scale)/2f);canvas.scale(scale,scale)
        val data=if(sample)example else reading
        fill(canvas,tone(0xEA101B24.toInt(), 0xCCFFFFFF.toInt()),1f,1f,w-1,h-1,18f)
        p.color=tone(0xFF455762.toInt(), 0x66304B60.toInt());p.style=Paint.Style.STROKE;p.strokeWidth=1.5f;canvas.drawRoundRect(1f,1f,w-1,h-1,18f,18f,p);p.style=Paint.Style.FILL
        when(kind){
            DashboardKind.LIGHT, DashboardKind.VOLUME -> Unit
            DashboardKind.WEATHER->{
                val r=data.weather
                when(style){
                    0->{weatherIcon(canvas,63f,54f,r?.code);text(canvas,temp(r?.temp),174f,76f,57f,bold=true)}
                    1->{weatherIcon(canvas,53f,49f,r?.code);text(canvas,temp(r?.temp),174f,62f,46f,bold=true);text(canvas,condition(r?.code),174f,85f,15f,secondary)}
                    else->{weatherIcon(canvas,47f,37f,r?.code);text(canvas,temp(r?.temp),152f,49f,43f,bold=true);text(canvas,condition(r?.code),155f,71f,14f,secondary);line(canvas,16f,82f,244f,82f,tone(0xFF43535E.toInt(), 0x66304B60.toInt()),1f);text(canvas,"Ощущается ${temp(r?.feels)}",14f,100f,15f,align=Paint.Align.LEFT);text(canvas,"Влажность ${r?.humidity?.let { "$it%" } ?: "—"}",14f,120f,14f,secondary,align=Paint.Align.LEFT);text(canvas,"Ветер ${r?.wind?.let { "$it км/ч" } ?: "—"}",246f,120f,14f,secondary,align=Paint.Align.RIGHT)}
                }
                text(canvas,"Open-Meteo",w/2,h-7f,10f,secondary)
            }
            DashboardKind.BATTERY->{
                val n=data.battery;val value=n?.let{"$it%"} ?: "—%";val col=if(n!=null&&n<=20)tone(0xFFFFB020.toInt(), 0xFFAE5000.toInt()) else accent
                when(style){
                    0->{text(canvas,value,130f,70f,53f,bold=true);text(canvas,if(data.charging)"Телефон · зарядка" else "Заряд телефона",130f,99f,15f,secondary)}
                    1->{arc(canvas,RectF(15f,15f,145f,145f),-90f,360f,tone(0xFF36444D.toInt(), 0x50516B7D.toInt()),11f);if(n!=null)arc(canvas,RectF(15f,15f,145f,145f),-90f,n*3.6f,col,11f);text(canvas,value,80f,84f,38f,bold=true);text(canvas,if(data.charging)"Зарядка" else "Телефон",80f,105f,13f,secondary)}
                    else->{fill(canvas,tone(0xFF394852.toInt(), 0xFF465967.toInt()),20f,24f,228f,82f,12f);fill(canvas,tone(0xFF82929C.toInt(), 0xFF465967.toInt()),230f,42f,239f,64f,3f);if(n!=null&&n>0)fill(canvas,col,25f,29f,25f+198f*n/100,77f,8f);text(canvas,value,124f,65f,32f,Color.WHITE,true);text(canvas,if(data.charging)"Зарядка" else "Телефон",130f,105f,14f,secondary)}
                }
            }
            DashboardKind.MUSIC->{
                val r=data.music
                val imageRect=if(style==0) RectF(35f,5f,125f,95f) else RectF(8f,8f,112f,112f)
                val image=r?.cover
                if(image!=null){
                    val savedImage=canvas.save();val clip=Path().apply{addRoundRect(imageRect,10f,10f,Path.Direction.CW)}
                    canvas.clipPath(clip);p.style=Paint.Style.FILL;p.color=Color.WHITE;p.isFilterBitmap=true
                    canvas.drawBitmap(image,null,imageRect,p);canvas.restoreToCount(savedImage)
                }else{
                    fill(canvas,0xFF2C3039.toInt(),imageRect.left,imageRect.top,imageRect.right,imageRect.bottom,10f)
                    drawMusicStar(canvas,p,imageRect.centerX(),imageRect.centerY(),imageRect.width()*.34f)
                }
                if(style==0){
                    p.textSize=13f;p.typeface=Typeface.DEFAULT_BOLD
                    val label=r?.title ?: if(sample) "Название трека" else "Нет трека"
                    val line=android.text.TextUtils.ellipsize(label,android.text.TextPaint(p),146f,android.text.TextUtils.TruncateAt.END)
                    text(canvas,line.toString(),80f,111f,13f,bold=true)
                }
                if(style==1){
                    fun fit(value:String,maxWidth:Float,size:Float):String{
                        p.textSize=size;p.typeface=Typeface.DEFAULT
                        return android.text.TextUtils.ellipsize(value,android.text.TextPaint(p),maxWidth,android.text.TextUtils.TruncateAt.END).toString()
                    }
                    text(canvas,r?.source ?: "Android Auto",122f,26f,12f,tone(0xFFFFCF38.toInt(), 0xFF845000.toInt()),true,Paint.Align.LEFT)
                    text(canvas,fit(r?.title?.takeIf{it.isNotBlank()}?:if(sample)"Название трека" else "Нет трека",130f,17f),122f,53f,17f,bold=true,align=Paint.Align.LEFT)
                    text(canvas,fit(r?.artist?.takeIf{it.isNotBlank()}?:r?.album?.takeIf{it.isNotBlank()}?:if(sample)"Исполнитель" else if(r==null)"Открой музыку" else "",130f,13f),122f,76f,13f,secondary,align=Paint.Align.LEFT)
                }
                musicControls(canvas,r)
                if (r != null && r.totalSec > 0) {
                    val end = if(style == 0) 140f else 240f
                    val y = if(style == 0) 155f else 116f
                    line(canvas,20f,y,end,y,tone(0xff455762.toInt(), 0x66516B7D.toInt()),2f)
                    if(r.elapsedSec > 0) line(canvas,20f,y,20f+(end-20f)*r.elapsedSec/r.totalSec,y,tone(0xffffcf38.toInt(), 0xFF975800.toInt()),2f)
                }
            }
            DashboardKind.SPEED->{
                val n=data.speed;val value=n?.toString()?:"—"
                if(style==0){text(canvas,value,130f,77f,69f,bold=true);text(canvas,"GPS · км/ч",130f,105f,16f,secondary)}
                else{
                    arc(canvas,RectF(14f,14f,146f,146f),135f,270f,tone(0xFF455560.toInt(), 0x66516B7D.toInt()),4f)
                    for(i in 0..10){val a=(135+i*27)*PI/180;val cs=cos(a).toFloat();val sn=sin(a).toFloat();line(canvas,80+cs*55,80+sn*55,80+cs*65,80+sn*65,if(i>=8)tone(0xFFFFB020.toInt(), 0xFFAE5000.toInt()) else secondary,if(i%2==0)2.5f else 1.4f);if(i%2==0)text(canvas,(i*20).toString(),80+cs*43,84+sn*43,10f,secondary)}
                    if(n!=null){val a=(135+n.coerceIn(0,200)*270/200f)*PI/180;line(canvas,80f,80f,80+cos(a).toFloat()*53,80+sin(a).toFloat()*53,accent,4f);circle(canvas,80f,80f,5f,widgetInk)}
                    text(canvas,value,80f,124f,23f,bold=true);text(canvas,"GPS · км/ч",80f,141f,11f,secondary)
                }
            }
        }
        canvas.restoreToCount(saved)
    }
}

/** Reads only phone data. No car bus, no background location permission or service. */
internal class CarDashboardWidgets(
    private val menu: FrameLayout,
    private val layer: FrameLayout,
    private val prefs: SharedPreferences,
    private val canEdit: () -> Boolean,
    private val onChanged: () -> Unit,
    private val onMusicTap: () -> Unit = {},
    private val onMusicCommand: (MusicCommand) -> Unit = {}
) {
    private val context=menu.context
    private val app=context.applicationContext
    private val location=app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val kinds=DashboardKind.values().toList()
    private val tiles=kinds.associateWith{DashboardTile(context,it,0)}
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var brightness = prefs.getInt("ftDeskLight",100).coerceIn(0,100)
    private val shade = View(context).apply {
        setBackgroundColor(Color.BLACK)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
    }

    private fun applyBrightness() {
        val shown = style(DashboardKind.LIGHT) >= 0
        shade.visibility = if (shown && brightness < 100) View.VISIBLE else View.GONE
        // Keep controls visible at the bottom of the range.
        shade.alpha = (100 - brightness) * .007f
        tiles.getValue(DashboardKind.LIGHT).percent = brightness
    }

    private fun mediaLevel(request: Int? = null): Int {
        val manager = audio ?: return -1
        return try {
            val stream = AudioManager.STREAM_MUSIC
            val maxLevel = manager.getStreamMaxVolume(stream)
            val minLevel = if (android.os.Build.VERSION.SDK_INT >= 28) manager.getStreamMinVolume(stream) else 0
            val range = maxLevel - minLevel
            if (range <= 0 || manager.isVolumeFixed) return -1
            if (request != null) {
                val target = minLevel + (range * request / 100f).roundToInt()
                if(manager.getStreamVolume(stream) != target) manager.setStreamVolume(stream,target,0)
            }
            ((manager.getStreamVolume(stream)-minLevel)*100f/range).roundToInt().coerceIn(0,100)
        } catch (_: RuntimeException) { -1 }
    }

    private fun readVolume() {
        val tile = tiles.getValue(DashboardKind.VOLUME)
        if (tile.visibility == View.VISIBLE) {
            val current = mediaLevel()
            if (tile.percent != current) { tile.percent = current; onChanged() }
        }
    }

    fun vertical(k: DashboardKind) = prefs.getBoolean("widget_${k.key}_vertical",false)

    fun configureLevel(k: DashboardKind, enabled: Boolean, vertical: Boolean) {
        prefs.edit().putBoolean("widget_${k.key}_vertical",vertical).apply()
        setStyle(k,if (!enabled) -1 else if(vertical) 1 else 0)
    }

    fun movableTiles(): Map<String,View> =
        kinds.associate { "widget_${it.key}_" to tiles.getValue(it) }

    fun musicAnchor(): View = tiles.getValue(DashboardKind.MUSIC)
    private var reading=WidgetReading()
    private var lastPublished:WidgetReading?=null
    private var latestLocation:Location?=null
    private var latestSpeed:Location?=null
    private var registered=false
    private var registeredSpeed=false
    private var registeredWeather=false
    private var active=false
    private var weatherInFlight=false
    private var lastAttempt=0L
    private var weatherGeneration=0
    private var lastBattery=0L
    private val listener=object:LocationListener {
        override fun onLocationChanged(loc:Location){
            if(loc.provider==LocationManager.GPS_PROVIDER) latestSpeed=loc
            if(latestLocation==null||loc.elapsedRealtimeNanos>=latestLocation!!.elapsedRealtimeNanos)latestLocation=loc
            if(active)updateReadings()
        }
        override fun onProviderEnabled(provider:String){}
        override fun onProviderDisabled(provider:String){if(provider==LocationManager.GPS_PROVIDER)latestSpeed=null}
        override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
    }
    fun style(kind:DashboardKind)=prefs.getInt("widget_${kind.key}_style",-1).coerceIn(-1,kind.styles.lastIndex)
    fun size(kind:DashboardKind)=prefs.getInt("widget_${kind.key}_size",100).coerceIn(50,150)
    fun setStyle(kind:DashboardKind,value:Int){
        prefs.edit().putInt("widget_${kind.key}_style",value.coerceIn(-1,kind.styles.lastIndex)).apply()
        if(kind==DashboardKind.WEATHER&&value<0){weatherGeneration++;reading=reading.copy(weather=null);lastAttempt=0L}
        refresh(); sync()
    }
    fun setSize(kind:DashboardKind,value:Int){prefs.edit().putInt("widget_${kind.key}_size",value.coerceIn(50,150)).apply();refresh()}
    private fun defaultX(k:DashboardKind)=when(k){DashboardKind.WEATHER,DashboardKind.SPEED->.13f;DashboardKind.BATTERY->.87f;DashboardKind.MUSIC->.13f;DashboardKind.LIGHT->.86f;DashboardKind.VOLUME->.59f}
    private fun defaultY(k:DashboardKind)=if(k.isLevel) .86f else if(k==DashboardKind.SPEED||k==DashboardKind.MUSIC).80f else .20f
    private fun gap()=4f
    private fun clampX(x:Float,w:Int)=x.coerceIn(gap(),max(gap(),layer.width-w-gap()))
    private fun clampY(y:Float,h:Int)=y.coerceIn(gap(),max(gap(),layer.height-h-gap()))
    private fun place(k:DashboardKind,v:DashboardTile){
        if(layer.width<=0||layer.height<=0)return
        val s=style(k);v.visibility=if(s<0)View.GONE else View.VISIBLE;if(s<0)return
        v.style=s
        val ratio=if(k.isLevel) {
            if(s==1) SHORT_SIDE/LONG_SIDE else LONG_SIDE/SHORT_SIDE
        } else if(k==DashboardKind.SPEED&&s==1||k==DashboardKind.BATTERY&&s==1||k==DashboardKind.MUSIC&&s==0)1f else if(k==DashboardKind.WEATHER&&s==2)260f/146f else 260f/120f
        val edge=gap();val maxW=(layer.width-2*edge).coerceAtLeast(1f);val maxH=(layer.height-2*edge).coerceAtLeast(1f)
        val fraction = if (k.isLevel) {
            if (s==1) .38f else .38f*SHORT_SIDE/LONG_SIDE
        } else if(ratio==1f) .23f else .18f
        val h=min(min(layer.height*fraction*size(k)/100f,maxH),maxW/ratio).roundToInt().coerceAtLeast(1)
        val w=(h*ratio).roundToInt().coerceAtLeast(1)
        val lp=v.layoutParams as FrameLayout.LayoutParams
        if(lp.width!=w||lp.height!=h){lp.width=w;lp.height=h;v.layoutParams=lp}
        v.translationX=clampX(prefs.getFloat("widget_${k.key}_x",defaultX(k))*layer.width-w/2f,w)
        v.translationY=clampY(prefs.getFloat("widget_${k.key}_y",defaultY(k))*layer.height-h/2f,h)
        v.reading=reading;v.invalidate()
    }
    var onTilesPlaced: () -> Unit = {}
    fun refresh(){tiles.forEach{(k,v)->place(k,v)};applyBrightness();readVolume();onChanged();onTilesPlaced()}
    private fun has(permission:String)=app.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED
    private fun needLocation()=style(DashboardKind.WEATHER)>=0||style(DashboardKind.SPEED)>=0
    private fun startLocation(){
        val speed=style(DashboardKind.SPEED)>=0
        val weather=style(DashboardKind.WEATHER)>=0
        if(registered&&registeredSpeed==speed&&registeredWeather==weather)return
        stopLocation()
        val lm=location?:return
        val fine=has(Manifest.permission.ACCESS_FINE_LOCATION);val coarse=has(Manifest.permission.ACCESS_COARSE_LOCATION)
        if(!fine&&!coarse)return
        if(fine){runCatching{lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,if(speed)1000L else 60000L,if(speed)0f else 1000f,listener,Looper.getMainLooper());registered=true}}
        if(style(DashboardKind.WEATHER)>=0&&(fine||coarse)){
            runCatching{lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,60000L,1000f,listener,Looper.getMainLooper());registered=true}
            listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER).forEach { provider->runCatching{lm.getLastKnownLocation(provider)}.getOrNull()?.let { l->if(latestLocation==null||l.elapsedRealtimeNanos>latestLocation!!.elapsedRealtimeNanos)latestLocation=l } }
        }
        registeredSpeed=speed;registeredWeather=weather
    }
    private fun stopLocation(){if(registered)runCatching{location?.removeUpdates(listener)};registered=false;latestSpeed=null;latestLocation=null}
    private fun age(l:Location)=TimeUnit.NANOSECONDS.toMillis(SystemClock.elapsedRealtimeNanos()-l.elapsedRealtimeNanos)
    private fun requestWeather(now:Long){
        if(style(DashboardKind.WEATHER)<0||weatherInFlight||lastAttempt!=0L&&now-lastAttempt<900000L)return
        val l=latestLocation?.takeIf{age(it) in 0..1800000L}?:return
        // The user explicitly selects a weather widget; round coordinates to ~1 km.
        val lat=String.format(Locale.US,"%.2f",l.latitude);val lon=String.format(Locale.US,"%.2f",l.longitude)
        lastAttempt=now;weatherInFlight=true;val generation=weatherGeneration
        Thread({
            val result=runCatching{
                val url=URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code")
                val conn=url.openConnection() as HttpsURLConnection
                try{conn.connectTimeout=10000;conn.readTimeout=10000;conn.instanceFollowRedirects=false
                    val json=JSONObject(conn.inputStream.bufferedReader().use{it.readText()}).getJSONObject("current")
                    WeatherReading(json.getDouble("temperature_2m").roundToInt(),json.getDouble("apparent_temperature").roundToInt(),json.getDouble("relative_humidity_2m").roundToInt(),json.getDouble("wind_speed_10m").roundToInt(),json.getInt("weather_code"),SystemClock.elapsedRealtime())
                }finally{conn.disconnect()}
            }.getOrNull()
            android.os.Handler(Looper.getMainLooper()).post {
                weatherInFlight=false
                if(active&&generation==weatherGeneration&&style(DashboardKind.WEATHER)>=0&&result!=null){reading=reading.copy(weather=result);publish()}
            }
        },"BelgeeWeather").start()
    }
    fun setMusic(value:MusicReading?){reading=reading.copy(music=value);publish()}
    private fun publish(){if(lastPublished==reading)return;lastPublished=reading;tiles.values.forEach{if(it.visibility==View.VISIBLE)it.reading=reading};onChanged()}
    private fun updateReadings(){
        readVolume()
        if(!active)return
        val now=SystemClock.elapsedRealtime()
        if(style(DashboardKind.BATTERY)>=0&&(lastBattery==0L||now-lastBattery>=5000L)){
            lastBattery=now
            val b=runCatching{app.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))}.getOrNull()
            val level=b?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1;val scale=b?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
            val status=b?.getIntExtra(BatteryManager.EXTRA_STATUS,-1)
            reading=reading.copy(battery=if(level>=0&&scale>0)(level*100f/scale).roundToInt().coerceIn(0,100)else null,charging=status==BatteryManager.BATTERY_STATUS_CHARGING||status==BatteryManager.BATTERY_STATUS_FULL)
        }
        val speed=if(style(DashboardKind.SPEED)>=0)latestSpeed?.takeIf{it.hasSpeed()&&age(it) in 0..5000L}?.speed?.times(3.6f)?.roundToInt()?.coerceAtLeast(0) else null
        if(reading.weather?.let{now-it.time>3600000L}==true)reading=reading.copy(weather=null)
        reading=reading.copy(speed=speed);requestWeather(now);publish()
    }
    private val tick=object:Runnable{override fun run(){if(!active)return;if(!menu.isShown){stop();return};if(needLocation())startLocation() else stopLocation();updateReadings();menu.postDelayed(this,1000L)}}
    fun sync(){
        val wanted=menu.isAttachedToWindow&&menu.isShown&&kinds.any{style(it)>=0}
        if(!wanted){stop();return}
        if(!active){active=true;lastBattery=0L;menu.post(tick)}else{if(needLocation())startLocation()else stopLocation();updateReadings()}
    }
    fun stop(){active=false;menu.removeCallbacks(tick);stopLocation();weatherGeneration++;if(weatherInFlight)lastAttempt=0L;reading=reading.copy(speed=null);cancel();publish()}
    init{
        menu.addView(shade,FrameLayout.LayoutParams(-1,-1))
        applyBrightness()
        tiles.values.forEach{v->v.visibility=View.GONE;layer.addView(v,FrameLayout.LayoutParams(0,0,Gravity.TOP or Gravity.LEFT))}
        layer.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->refresh()}
        menu.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{override fun onViewAttachedToWindow(v:View){refresh();sync()};override fun onViewDetachedFromWindow(v:View){stop()}})
        menu.post{refresh();sync()}
    }
    // Touches from both car protocols and the existing phone preview use the same event router.
    private var selected:DashboardKind?=null
    private var pointer=-1;private var consumed=false
    private var downX=0f;private var downY=0f
    private val slop=ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private fun x(p:TouchPointers.Pointer)=p.x-menu.left-layer.left
    private fun y(p:TouchPointers.Pointer)=p.y-menu.top-layer.top
    private fun hit(p:TouchPointers.Pointer)=kinds.asReversed().firstOrNull{k->val v=tiles.getValue(k);v.isShown&&v.width>0&&x(p)>=v.translationX&&x(p)<=v.translationX+v.width&&y(p)>=v.translationY&&y(p)<=v.translationY+v.height}
    private var sliding = false
    private var trackTouch = false
    private fun adjustLevel(point: TouchPointers.Pointer) {
        val k = selected ?: return
        if (!k.isLevel || !trackTouch) return
        val tile = tiles.getValue(k)
        val value = tile.levelAt(x(point)-tile.translationX,y(point)-tile.translationY,true) ?: return
        if (k == DashboardKind.LIGHT) {
            brightness = value
            applyBrightness()
        } else tile.percent = mediaLevel(value)
        sliding = true
        onChanged()
    }

    private fun finish(save:Boolean){
        if (sliding && selected == DashboardKind.LIGHT) {
            prefs.edit().putInt("ftDeskLight",brightness).apply()
        }
        sliding=false
        trackTouch=false
        selected=null;pointer=-1;consumed=false;onChanged()
    }
    fun cancel(){musicOwnsTouch=false;finish(false)}
    private var musicOwnsTouch=false
    fun handleMusicFirst(e:TouchPointers.Event):Boolean{
        if(e.action==MotionEvent.ACTION_DOWN){
            musicOwnsTouch=false
            val p=e.pointers.firstOrNull()?:return false
            if(hit(p)!=DashboardKind.MUSIC || !canEdit())return false
            val tile=tiles.getValue(DashboardKind.MUSIC)
            if(tile.musicCommand(x(p)-tile.translationX,y(p)-tile.translationY)==null)return false
            musicOwnsTouch=handle(e,true)
            return musicOwnsTouch
        }
        if(!musicOwnsTouch)return false
        handle(e,true)
        if(e.action==MotionEvent.ACTION_UP||e.action==MotionEvent.ACTION_CANCEL)musicOwnsTouch=false
        return true
    }
    fun handle(e:TouchPointers.Event,allowStart:Boolean):Boolean{
        if(e.action==MotionEvent.ACTION_DOWN){cancel();if(!allowStart||!canEdit())return false;val p=e.pointers.firstOrNull()?:return false;val k=hit(p)?:return false;val v=tiles.getValue(k);selected=k;pointer=p.id;downX=x(p);downY=y(p)
            trackTouch = k.isLevel && v.levelAt(downX-v.translationX,downY-v.translationY,false)!=null
            consumed=true;return true}
        if(!consumed)return false
        if(!canEdit()){cancel();return true}
        val p=e.pointers.firstOrNull{it.id==pointer}
        when(e.action){
            MotionEvent.ACTION_MOVE -> {
                if (p==null) finish(false)
                else if (sliding || hypot(x(p)-downX,y(p)-downY)>slop) {
                    if(trackTouch) adjustLevel(p) else selected=null
                }
            }
            MotionEvent.ACTION_UP->{
                if (p!=null &&  trackTouch) adjustLevel(p)
                val launch=selected==DashboardKind.MUSIC&&p!=null&&hypot(x(p)-downX,y(p)-downY)<=slop
                val command=if(launch)tiles.getValue(DashboardKind.MUSIC).let{it.musicCommand(downX-it.translationX,downY-it.translationY)}else null
                finish(p!=null)
                if(launch){if(command!=null)onMusicCommand(command)else onMusicTap()}
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP->finish(false)
        }
        return true
    }
    fun settingsView(settingsContext: Context = context): DashboardWidgetSettings = DashboardWidgetSettings(settingsContext, this)
}

internal class DashboardWidgetSettings(context:Context,private val controller:CarDashboardWidgets):LinearLayout(context){
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun label(t:String,s:Float=14f,bold:Boolean=false)=TextView(context).apply{text=t;textSize=s;setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL;if(bold)typeface=Typeface.DEFAULT_BOLD}
    private fun background(selected:Boolean)=GradientDrawable().apply{setColor(if(selected)0xFF16432D.toInt()else 0xFF202B34.toInt());cornerRadius=dp(8).toFloat();setStroke(dp(if(selected)2 else 1),if(selected)green else 0xFF46535E.toInt())}
    val levelControls = LinearLayout(context).apply {
        orientation = VERTICAL
        visibility = View.GONE
    }
    val levelSizes = LinearLayout(context).apply { orientation = HORIZONTAL; isBaselineAligned = false }
    init{
        orientation=VERTICAL
        addView(levelSizes, LayoutParams(-1, -2))
        addLevelControls(DashboardKind.VOLUME)
        addLevelControls(DashboardKind.LIGHT)
        for(kind in DashboardKind.values()){
            if(kind.isLevel) continue
            addView(label(kind.title,14f,true),LayoutParams(-1,dp(29)))
            val row=LinearLayout(context).apply{orientation=HORIZONTAL}
            val cards=mutableListOf<Pair<Int,LinearLayout>>()
            val caption=label("Размер: ${controller.size(kind)}%")
            val seek=SeekBar(context).apply{max=100;progress=controller.size(kind)-50;progressTintList=ColorStateList.valueOf(green);thumbTintList=progressTintList}
            val off=label("Не показывать",13f).apply{gravity=Gravity.CENTER;background=background(controller.style(kind)<0)}
            fun update(){cards.forEach{(i,v)->v.background=background(controller.style(kind)==i)};off.background=background(controller.style(kind)<0);caption.visibility=if(controller.style(kind)>=0)View.VISIBLE else View.GONE;seek.visibility=caption.visibility}
            kind.styles.forEachIndexed{i,name->
                val card=LinearLayout(context).apply{orientation=VERTICAL;gravity=Gravity.CENTER;setPadding(dp(3),dp(4),dp(3),dp(4))}
                card.addView(DashboardTile(context,kind,i,true),LayoutParams(-1,dp(65)))
                card.addView(label(name,11f).apply{gravity=Gravity.CENTER},LayoutParams(-1,dp(26)))
                cards.add(i to card);card.setOnClickListener{controller.setStyle(kind,i);update()}
                row.addView(card,LayoutParams(0,-2,1f).apply{marginStart=dp(2);marginEnd=dp(2)})
            }
            addView(row,LayoutParams(-1,-2))
            off.setOnClickListener{controller.setStyle(kind,-1);update()};addView(off,LayoutParams(-1,dp(32)).apply{topMargin=dp(3)})
            addView(caption,LayoutParams(-1,dp(27)));addView(seek,LayoutParams(-1,dp(36)))
            seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,fromUser:Boolean){caption.text="Размер: ${p+50}%";if(fromUser)controller.setSize(kind,p+50)};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){}})
            update()

        }
        addView(label("Удерживай виджет, часы или дату 0,8 секунды. Перемещай их по очереди. Нажми на пустое место для сохранения. Настраивай только на стоящем автомобиле.",12f).apply{setTextColor(muted)},LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(8)})
    }

    private fun addLevelControls(kind: DashboardKind) {
        val audio = kind == DashboardKind.VOLUME
        val title = if (audio) "Громкость" else "Подсветка"
        val sizeTitle = "$title · размер"
        val card = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(dp(5), 0, dp(5), 0)
        }
        val example = DashboardTile(context,kind,0,true)
        val controls = LinearLayout(context).apply { orientation = VERTICAL }
        card.addView(example, LayoutParams(0,-1,.27f).apply {
            rightMargin = dp(4)
            topMargin = dp(3)
            bottomMargin = dp(3)
        })
        card.addView(controls, LayoutParams(0,-1,.73f))
        card.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            example.visibility = if (right-left >= dp(190)) View.VISIBLE else View.GONE
        }
        levelControls.addView(card, LayoutParams(-1,0,1f).apply {
            if (!audio) topMargin = dp(4)
        })
        fun toggle(name: String, initial: Boolean, primary: Boolean) =
            android.widget.Switch(context).apply {
                text = name
                isChecked = initial
                textSize = if (primary) 13f else 11f
                setTextColor(if (primary) Color.WHITE else muted)
                if (primary) typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                minimumHeight = 0
                maxLines = 1
                setPadding(0,0,0,0)
                switchPadding = dp(2)
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(7,if(primary) 13 else 11,
                        1,android.util.TypedValue.COMPLEX_UNIT_SP)
                }
                controls.addView(this, LinearLayout.LayoutParams(-1,0,1f))
            }
        val visibleSwitch = toggle(title, controller.style(kind) >= 0, true)
        val direction = toggle("", controller.vertical(kind), false)
        val group = LinearLayout(context).apply { orientation = VERTICAL }
        levelSizes.addView(group,LayoutParams(0,-2,1f))
        val caption = label("$sizeTitle: ${controller.size(kind)}%",12f).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
            includeFontPadding = false
        }
        val scaleBar = SeekBar(context).apply {
            contentDescription = sizeTitle
            max = 100
            progress = controller.size(kind) - 50
            progressTintList = ColorStateList.valueOf(green)
            thumbTintList = progressTintList
        }
        group.addView(caption,LayoutParams(-1,dp(21)))
        group.addView(scaleBar,LayoutParams(-1,dp(32)))
        fun render() {
            val enabled = visibleSwitch.isChecked
            card.background = background(enabled)
            example.style = if (direction.isChecked) 1 else 0
            example.alpha = if (enabled) 1f else .45f
            example.invalidate()
            direction.text = if (direction.isChecked) "Вертикально" else "Горизонтально"
            direction.contentDescription = "$title, ${direction.text}"
            direction.isEnabled = enabled
            direction.alpha = if (enabled) 1f else .45f
            group.visibility = if (enabled) View.VISIBLE else View.GONE
            for (control in listOf(visibleSwitch,direction)) {
                control.thumbTintList = ColorStateList.valueOf(
                    if (control.isChecked) green else 0xFFA8B5C0.toInt())
            }
        }
        for (control in listOf(visibleSwitch,direction)) {
            control.setOnCheckedChangeListener { _, _ ->
                controller.configureLevel(kind,visibleSwitch.isChecked,direction.isChecked)
                render()
            }
        }
        scaleBar.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean) {
                caption.text="$sizeTitle: ${value+50}%"
                if(fromUser) controller.setSize(kind,value+50)
            }
            override fun onStartTrackingTouch(bar:SeekBar?) {}
            override fun onStopTrackingTouch(bar:SeekBar?) {}
        })
        render()
    }
}
