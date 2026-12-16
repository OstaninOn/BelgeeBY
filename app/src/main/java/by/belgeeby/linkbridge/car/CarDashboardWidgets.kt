package by.belgeeby.linkbridge.car

import android.Manifest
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
    SPEED("GPS-спидометр", listOf("Цифровой", "Стрелочный"), "speed")
}

private data class WeatherReading(val temp: Int, val feels: Int, val humidity: Int, val wind: Int, val code: Int, val time: Long)
private data class WidgetReading(val battery: Int? = null, val charging: Boolean = false, val speed: Int? = null, val weather: WeatherReading? = null)
private val green = 0xFF00C853.toInt()
private val muted = 0xFFB8C6D0.toInt()

/** The same Canvas renderer draws actual widgets and gallery samples. */
private class DashboardTile(context: Context, private val kind: DashboardKind, var style: Int, private val sample: Boolean = false): View(context) {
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
    private fun text(c:Canvas,value:String,x:Float,y:Float,size:Float,color:Int=Color.WHITE,bold:Boolean=false,align:Paint.Align=Paint.Align.CENTER) {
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
        if(code==null){text(c,"?",x,y+12,32f,muted,true);return}
        if(code<=2){circle(c,x-7,y-7,18f,0xFFFFB020.toInt());for(i in 0..7){val a=i*PI/4;val dx=cos(a).toFloat();val dy=sin(a).toFloat();line(c,x-7+dx*23,y-7+dy*23,x-7+dx*29,y-7+dy*29,0xFFFFB020.toInt(),3f)}}
        if(code!=0){val col=0xFFDBE8F0.toInt();circle(c,x-18,y+7,15f,col);circle(c,x+1,y-2,20f,col);circle(c,x+21,y+8,13f,col);fill(c,col,x-31,y+4,x+34,y+22,11f)}
        if(code>=51){for(i in 0..2)line(c,x-17+i*17,y+28,x-21+i*17,y+36,0xFF69B8FF.toInt(),3f)}
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(width<=0||height<=0)return
        val w=if(kind==DashboardKind.SPEED&&style==1 || kind==DashboardKind.BATTERY&&style==1) 160f else 260f
        val h=if(kind==DashboardKind.WEATHER&&style==2) 146f else if(w==160f)160f else 120f
        val scale=min(width/w,height/h)
        val saved=canvas.save();canvas.translate((width-w*scale)/2f,(height-h*scale)/2f);canvas.scale(scale,scale)
        val data=if(sample)example else reading
        fill(canvas,0xEA101B24.toInt(),1f,1f,w-1,h-1,18f)
        p.color=0xFF455762.toInt();p.style=Paint.Style.STROKE;p.strokeWidth=1.5f;canvas.drawRoundRect(1f,1f,w-1,h-1,18f,18f,p);p.style=Paint.Style.FILL
        when(kind){
            DashboardKind.WEATHER->{
                val r=data.weather
                when(style){
                    0->{weatherIcon(canvas,63f,54f,r?.code);text(canvas,temp(r?.temp),174f,76f,57f,bold=true)}
                    1->{weatherIcon(canvas,53f,49f,r?.code);text(canvas,temp(r?.temp),174f,62f,46f,bold=true);text(canvas,condition(r?.code),174f,85f,15f,muted)}
                    else->{weatherIcon(canvas,47f,37f,r?.code);text(canvas,temp(r?.temp),152f,49f,43f,bold=true);text(canvas,condition(r?.code),155f,71f,14f,muted);line(canvas,16f,82f,244f,82f,0xFF43535E.toInt(),1f);text(canvas,"Ощущается ${temp(r?.feels)}",14f,100f,15f,align=Paint.Align.LEFT);text(canvas,"Влажность ${r?.humidity?.let { "$it%" } ?: "—"}",14f,120f,14f,muted,align=Paint.Align.LEFT);text(canvas,"Ветер ${r?.wind?.let { "$it км/ч" } ?: "—"}",246f,120f,14f,muted,align=Paint.Align.RIGHT)}
                }
                text(canvas,"Open-Meteo",w/2,h-7f,10f,muted)
            }
            DashboardKind.BATTERY->{
                val n=data.battery;val value=n?.let{"$it%"} ?: "—%";val col=if(n!=null&&n<=20)0xFFFFB020.toInt() else green
                when(style){
                    0->{text(canvas,value,130f,70f,53f,bold=true);text(canvas,if(data.charging)"Телефон · зарядка" else "Заряд телефона",130f,99f,15f,muted)}
                    1->{arc(canvas,RectF(15f,15f,145f,145f),-90f,360f,0xFF36444D.toInt(),11f);if(n!=null)arc(canvas,RectF(15f,15f,145f,145f),-90f,n*3.6f,col,11f);text(canvas,value,80f,84f,38f,bold=true);text(canvas,if(data.charging)"Зарядка" else "Телефон",80f,105f,13f,muted)}
                    else->{fill(canvas,0xFF394852.toInt(),20f,24f,228f,82f,12f);fill(canvas,0xFF82929C.toInt(),230f,42f,239f,64f,3f);if(n!=null&&n>0)fill(canvas,col,25f,29f,25f+198f*n/100,77f,8f);text(canvas,value,124f,65f,32f,Color.WHITE,true);text(canvas,if(data.charging)"Зарядка" else "Телефон",130f,105f,14f,muted)}
                }
            }
            DashboardKind.SPEED->{
                val n=data.speed;val value=n?.toString()?:"—"
                if(style==0){text(canvas,value,130f,77f,69f,bold=true);text(canvas,"GPS · км/ч",130f,105f,16f,muted)}
                else{
                    arc(canvas,RectF(14f,14f,146f,146f),135f,270f,0xFF455560.toInt(),4f)
                    for(i in 0..10){val a=(135+i*27)*PI/180;val cs=cos(a).toFloat();val sn=sin(a).toFloat();line(canvas,80+cs*55,80+sn*55,80+cs*65,80+sn*65,if(i>=8)0xFFFFB020.toInt() else muted,if(i%2==0)2.5f else 1.4f);if(i%2==0)text(canvas,(i*20).toString(),80+cs*43,84+sn*43,10f,muted)}
                    if(n!=null){val a=(135+n.coerceIn(0,200)*270/200f)*PI/180;line(canvas,80f,80f,80+cos(a).toFloat()*53,80+sin(a).toFloat()*53,green,4f);circle(canvas,80f,80f,5f,Color.WHITE)}
                    text(canvas,value,80f,124f,23f,bold=true);text(canvas,"GPS · км/ч",80f,141f,11f,muted)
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
    private val onChanged: () -> Unit
) {
    private val context=menu.context
    private val app=context.applicationContext
    private val location=app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val kinds=DashboardKind.values().toList()
    private val tiles=kinds.associateWith{DashboardTile(context,it,0)}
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
    private fun defaultX(k:DashboardKind)=when(k){DashboardKind.WEATHER,DashboardKind.SPEED->.13f;DashboardKind.BATTERY->.87f}
    private fun defaultY(k:DashboardKind)=if(k==DashboardKind.SPEED).80f else .20f
    private fun gap()=max(4f,menu.height*8f/720f)
    private fun clampX(x:Float,w:Int)=x.coerceIn(gap(),max(gap(),layer.width-w-gap()))
    private fun clampY(y:Float,h:Int)=y.coerceIn(gap(),max(gap(),layer.height-h-gap()))
    private fun place(k:DashboardKind,v:DashboardTile){
        if(layer.width<=0||layer.height<=0)return
        val s=style(k);v.visibility=if(s<0)View.GONE else View.VISIBLE;if(s<0)return
        v.style=s;val ratio=if(k==DashboardKind.SPEED&&s==1||k==DashboardKind.BATTERY&&s==1)1f else if(k==DashboardKind.WEATHER&&s==2)260f/146f else 260f/120f
        val edge=gap();val maxW=(layer.width-2*edge).coerceAtLeast(1f);val maxH=(layer.height-2*edge).coerceAtLeast(1f)
        val h=min(min(layer.height*(if(ratio==1f).23f else .18f)*size(k)/100f,maxH),maxW/ratio).roundToInt().coerceAtLeast(1)
        val w=(h*ratio).roundToInt().coerceAtLeast(1)
        val lp=v.layoutParams as FrameLayout.LayoutParams
        if(lp.width!=w||lp.height!=h){lp.width=w;lp.height=h;v.layoutParams=lp}
        v.translationX=clampX(prefs.getFloat("widget_${k.key}_x",defaultX(k))*layer.width-w/2f,w)
        v.translationY=clampY(prefs.getFloat("widget_${k.key}_y",defaultY(k))*layer.height-h/2f,h)
        v.reading=reading;v.invalidate()
    }
    fun refresh(){tiles.forEach{(k,v)->place(k,v)};onChanged()}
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
    private fun publish(){if(lastPublished==reading)return;lastPublished=reading;tiles.values.forEach{if(it.visibility==View.VISIBLE)it.reading=reading};onChanged()}
    private fun updateReadings(){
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
        tiles.values.forEach{v->v.visibility=View.GONE;layer.addView(v,FrameLayout.LayoutParams(0,0,Gravity.TOP or Gravity.LEFT))}
        layer.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->refresh()}
        menu.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{override fun onViewAttachedToWindow(v:View){refresh();sync()};override fun onViewDetachedFromWindow(v:View){stop()}})
        menu.post{refresh();sync()}
    }
    // Touches from both car protocols and the existing phone preview use the same event router.
    private var selected:DashboardKind?=null
    private var pointer=-1;private var consumed=false;private var dragging=false
    private var downX=0f;private var downY=0f;private var initialX=0f;private var initialY=0f
    private val slop=ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val hold=Runnable{val k=selected;if(k!=null&&canEdit()){dragging=true;tiles.getValue(k).alpha=.85f;onChanged()}}
    private fun x(p:TouchPointers.Pointer)=p.x-menu.left-layer.left
    private fun y(p:TouchPointers.Pointer)=p.y-menu.top-layer.top
    private fun hit(p:TouchPointers.Pointer)=kinds.asReversed().firstOrNull{k->val v=tiles.getValue(k);v.isShown&&v.width>0&&x(p)>=v.translationX&&x(p)<=v.translationX+v.width&&y(p)>=v.translationY&&y(p)<=v.translationY+v.height}
    private fun move(p:TouchPointers.Pointer){selected?.let{k->val v=tiles.getValue(k);v.translationX=clampX(initialX+x(p)-downX,v.width);v.translationY=clampY(initialY+y(p)-downY,v.height);onChanged()}}
    private fun finish(save:Boolean){
        menu.removeCallbacks(hold)
        selected?.let{k->val v=tiles.getValue(k);if(dragging&&save&&layer.width>0&&layer.height>0){prefs.edit().putFloat("widget_${k.key}_x",((v.translationX+v.width/2f)/layer.width).coerceIn(0f,1f)).putFloat("widget_${k.key}_y",((v.translationY+v.height/2f)/layer.height).coerceIn(0f,1f)).apply()}else if(dragging){v.translationX=initialX;v.translationY=initialY}}
        tiles.values.forEach{it.alpha=1f};selected=null;pointer=-1;dragging=false;consumed=false;onChanged()
    }
    fun cancel(){finish(false)}
    fun handle(e:TouchPointers.Event,allowStart:Boolean):Boolean{
        if(e.action==MotionEvent.ACTION_DOWN){cancel();if(!allowStart||!canEdit())return false;val p=e.pointers.firstOrNull()?:return false;val k=hit(p)?:return false;val v=tiles.getValue(k);selected=k;pointer=p.id;downX=x(p);downY=y(p);initialX=v.translationX;initialY=v.translationY;consumed=true;menu.postDelayed(hold,800L);return true}
        if(!consumed)return false
        if(!canEdit()){cancel();return true}
        val p=e.pointers.firstOrNull{it.id==pointer}
        when(e.action){
            MotionEvent.ACTION_MOVE->{if(p==null)finish(false)else if(dragging)move(p)else if(hypot(x(p)-downX,y(p)-downY)>slop){menu.removeCallbacks(hold);selected=null}}
            MotionEvent.ACTION_UP->{if(dragging&&p!=null)move(p);finish(p!=null)}
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_POINTER_UP->finish(false)
        }
        return true
    }
    fun settingsView(settingsContext: Context = context): View = DashboardWidgetSettings(settingsContext, this)
}

private class DashboardWidgetSettings(context:Context,private val controller:CarDashboardWidgets):LinearLayout(context){
    private fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private fun label(t:String,s:Float=14f,bold:Boolean=false)=TextView(context).apply{text=t;textSize=s;setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL;if(bold)typeface=Typeface.DEFAULT_BOLD}
    private fun background(selected:Boolean)=GradientDrawable().apply{setColor(if(selected)0xFF16432D.toInt()else 0xFF202B34.toInt());cornerRadius=dp(8).toFloat();setStroke(dp(if(selected)2 else 1),if(selected)green else 0xFF46535E.toInt())}
    init{
        orientation=VERTICAL
        addView(label("Виджеты",16f,true),LayoutParams(-1,dp(30)))
        addView(label("Миниатюры — образцы оформления. Выбери один вариант в каждой категории.",11f).apply{setTextColor(muted)},LayoutParams(-1,-2))
        for(kind in DashboardKind.values()){
            addView(label(kind.title,14f,true),LayoutParams(-1,dp(29)))
            if (kind == DashboardKind.WEATHER) {
                addView(
                    label("Источник данных: Open-Meteo. Нужен интернет и геолокация.", 11f).apply {
                        setTextColor(muted)
                    },
                    LayoutParams(-1, -2)
                )
            }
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

            if(kind==DashboardKind.SPEED)addView(label("Скорость по GPS телефона, не по CAN. При отсутствии сигнала — прочерк. Не заменяет штатный спидометр.",11f).apply{setTextColor(muted)},LayoutParams(-1,-2))
        }
        addView(label("Для перемещения удерживай виджет 0,8 секунды и веди пальцем. Положение сохранится при отпускании. Настраивай только на стоящем автомобиле.",12f).apply{setTextColor(muted)},LayoutParams(-1,-2).apply{topMargin=dp(8);bottomMargin=dp(8)})
    }
}
