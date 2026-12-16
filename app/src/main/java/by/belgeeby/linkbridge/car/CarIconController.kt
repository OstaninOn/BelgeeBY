package by.belgeeby.linkbridge.car

import android.content.SharedPreferences
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.*

/** One hit target per visible icon. Existing launcher callbacks remain authoritative. */
internal class CarIconController(
    private val host: FrameLayout,
    private val prefs: SharedPreferences,
    targets: List<View>,
    private val canEdit: () -> Boolean,
    private val onActivated: () -> Unit,
    private val onChanged: () -> Unit
) {
    private class Item(val kind: CarIconKind, val view: ImageView, val index: Int) {
        var w = 0; var h = 0; var x = 0f; var y = 0f
    }
    private val items = targets.mapIndexed { i, v -> Item(CarIconKind.values()[i], v as ImageView, i) }
    private val art = CarIconArt(host.context)
    var sizePercent = prefs.getInt("menuIconSize",100).coerceIn(50,150); private set
    var transparency = prefs.getInt("menuIconTransparency",0).coerceIn(0,80); private set
    var style = CarIconStyle.read(prefs.getString("menuIconStyle",null)); private set
    var showNames = prefs.getBoolean("menuIconNames",true); private set
    private val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
    private var selected: Item? = null
    private var pointer = -1
    private var downX=0f; private var downY=0f; private var startX=0f; private var startY=0f
    private var active=false; private var consumed=false; private var started=0L
    private var editing=false
    private var exitTap=false
    private var editOrigin: List<IconPoint>? = null
    private var dragOrigin: List<IconPoint>? = null
    private var dragOriginalZ = 0f
    private var gap = 8f
    private val moveDurationMs = 260L
    private var motion: IconMotion? = null
    private var motionAnchor = 0
    private data class IconMotion(
        val from: List<IconPoint>, val to: List<IconPoint>,
        val alpha: List<Float>, val hidden: Set<Int>,
        val route: List<List<IconPoint>>?,
        val started: Long, val duration: Long
    )

    private data class IconPoint(val x: Float, val y: Float)

    /** Fixed top/left lattice with independent right/bottom edge slots.
     *  Never translate the entire grid in response to a drag.
     */
    private class IconPacking(
        val minX: Float, val minY: Float,
        val maxX: Float, val maxY: Float,
        val stepX: Float, val stepY: Float
    ) {
        fun clamp(p: IconPoint) = IconPoint(p.x.coerceIn(minX,maxX),p.y.coerceIn(minY,maxY))
        private fun axis(low: Float, high: Float, step: Float): List<Float> {
            val count=(floor((high-low+.001f)/step).toInt()+1).coerceAtLeast(1)
            val result=MutableList(count) { i -> (low+i*step).coerceAtMost(high) }
            // The final partial cell is a legal edge position, not a new grid origin.
            if (high-result.last()>.001f) result.add(high)
            return result
        }
        private val slots=axis(minY,maxY,stepY).flatMap { y ->
            axis(minX,maxX,stepX).map { x -> IconPoint(x,y) }
        }
        private fun distance(a: IconPoint,b: IconPoint): Double {
            val dx=(a.x-b.x).toDouble(); val dy=(a.y-b.y).toDouble()
            return dx*dx+dy*dy
        }
        private fun cost(a: IconPoint,b: IconPoint): Double {
            val dx=(a.x-b.x).toDouble(); val dy=(a.y-b.y).toDouble()
            return dx*dx+2.8*dy*dy
        }
        private fun conflicts(a: IconPoint,b: IconPoint) =
            abs(a.x-b.x)<stepX-.005f && abs(a.y-b.y)<stepY-.005f

        fun solve(preferred: List<IconPoint>, anchor: Int,
                  previous: IconPoint? = null): List<IconPoint> {
            val wanted=preferred.map(::clamp)
            require(slots.size>=wanted.size) { "Insufficient icon slots" }
            val ordered=slots.indices.sortedBy { distance(slots[it],wanted[anchor]) }.toMutableList()
            val nearest=ordered.first()
            val old=previous?.let { p -> slots.indexOfFirst { distance(it,p)<.01 } } ?: -1
            val hysteresis=min(stepX,stepY)*.045f
            val atEdgeX=abs(wanted[anchor].x-minX)<.01f || abs(wanted[anchor].x-maxX)<.01f
            val atEdgeY=abs(wanted[anchor].y-minY)<.01f || abs(wanted[anchor].y-maxY)<.01f
            if(old>=0 && (!atEdgeX || abs(slots[old].x-wanted[anchor].x)<.01f) &&
                (!atEdgeY || abs(slots[old].y-wanted[anchor].y)<.01f) &&
                sqrt(distance(slots[old],wanted[anchor]))<=sqrt(distance(slots[nearest],wanted[anchor]))+hysteresis) {
                ordered.remove(old); ordered.add(0,old)
            }
            val others=wanted.indices.filter { it!=anchor }
            // A partial edge slot may overlap a regular cell. Check the actual
            // rectangles instead of only requiring distinct cell indices.
            for(chosen in ordered) {
                val placed=arrayOfNulls<IconPoint>(wanted.size)
                placed[anchor]=slots[chosen]
                val candidates=others.associateWith { i ->
                    slots.filter { !conflicts(it,slots[chosen]) }.sortedBy { cost(it,wanted[i]) }
                }
                if(candidates.values.any { it.isEmpty() }) continue
                val order=others.sortedBy { candidates.getValue(it).size }
                var best: List<IconPoint>?=null
                var bestCost=Double.POSITIVE_INFINITY
                fun search(depth: Int,total: Double) {
                    if(total>=bestCost) return
                    if(depth==order.size) { best=placed.map { it!! }; bestCost=total; return }
                    val i=order[depth]
                    for(p in candidates.getValue(i)) {
                        val nextCost=total+cost(p,wanted[i])
                        if(nextCost>=bestCost) break
                        if(placed.any { it!=null && conflicts(it,p) }) continue
                        placed[i]=p
                        search(depth+1,nextCost)
                        placed[i]=null
                    }
                }
                search(0,0.0)
                // Prefer the nearest landing slot. If it is free and the other
                // icons already occupy legal slots, their total movement is zero.
                best?.let { return it }
            }
            error("Insufficient non-overlapping icon slots")
        }
    }

    private fun packing() = IconPacking(
        gap, gap,
        (host.width-items[0].w-gap).coerceAtLeast(gap),
        (host.height-items[0].h-gap).coerceAtLeast(gap),
        items[0].w+gap, items[0].h+gap
    )
    private fun arrange(preferred: List<IconPoint>, anchor: Int) {
        val box=packing()
        val result=box.solve(preferred,anchor)
        items.forEachIndexed { i,item -> place(item,result[i].x,result[i].y) }
    }
    private fun moveWithNeighbours(item: Item,x: Float,y: Float) {
        val box=packing()
        // Same direct finger tracking as the confirmed working version.
        val finger=box.clamp(IconPoint(x,y))
        item.view.translationX=finger.x
        item.view.translationY=finger.y
        item.view.alpha=baseAlpha()
        val preferred=(dragOrigin ?: items.map { IconPoint(it.x,it.y) }).toMutableList()
        preferred[item.index]=finger
        val result=box.solve(preferred,item.index,IconPoint(item.x,item.y))
        val neighboursChanged=items.indices.any { i -> i!=item.index &&
            (abs(items[i].x-result[i].x)>=.05f || abs(items[i].y-result[i].y)>=.05f) }
        items.forEachIndexed { i,moved -> moved.x=result[i].x; moved.y=result[i].y }
        motionAnchor=item.index
        if (neighboursChanged && motion?.hidden?.isNotEmpty()!=true && motion?.route==null) startMotion()
    }

    private fun visualPoints() = items.map { IconPoint(it.view.translationX,it.view.translationY) }
    private fun targetPoints() = items.map { IconPoint(it.x,it.y) }
    private fun isFingerItem(index: Int) = active && selected?.index==index
    private fun sameMotionPoints(a: List<IconPoint>,b: List<IconPoint>) = a.indices.all { i ->
        isFingerItem(i) || (abs(a[i].x-b[i].x)<.05f && abs(a[i].y-b[i].y)<.05f)
    }
    private fun baseAlpha() = 1f-transparency/100f
    private fun smooth(t: Float): Float { val u=t.coerceIn(0f,1f); return u*u*(3f-2f*u) }
    private fun mix(a: Float,b: Float,t: Float) = a+(b-a)*t

    // Continuous swept collision test, not just endpoint intersection.
    private fun pathsCross(a: IconPoint,b: IconPoint,c: IconPoint,d: IconPoint): Boolean {
        fun interval(start: Float,end: Float,limit: Float): Pair<Float,Float>? {
            val delta=end-start
            if (abs(delta)<.00001f) return if (abs(start)<limit) 0f to 1f else null
            val x=(-limit-start)/delta; val y=(limit-start)/delta
            return max(0f,min(x,y)) to min(1f,max(x,y))
        }
        val ix=interval(a.x-c.x,b.x-d.x,items[0].w+gap-.01f) ?: return false
        val iy=interval(a.y-c.y,b.y-d.y,items[0].h+gap-.01f) ?: return false
        return max(ix.first,iy.first)<min(ix.second,iy.second)-.00001f
    }
    private fun safeSegment(from: List<IconPoint>,to: List<IconPoint>) = items.indices.all { i ->
        isFingerItem(i) || (0 until i).none { j ->
            !isFingerItem(j) && pathsCross(from[i],to[i],from[j],to[j])
        }
    }
    private fun findDetour(from: List<IconPoint>,to: List<IconPoint>,crossing: Set<Int>): List<List<IconPoint>>? {
        if(crossing.size!=1) return null
        val i=crossing.first(); val box=packing()
        val ys=(listOf(box.minY,box.maxY)+ (from+to).flatMap { listOf(it.y-box.stepY,it.y+box.stepY) }).map { it.coerceIn(box.minY,box.maxY) }.distinct()
        val xs=(listOf(box.minX,box.maxX)+ (from+to).flatMap { listOf(it.x-box.stepX,it.x+box.stepX) }).map { it.coerceIn(box.minX,box.maxX) }.distinct()
        val candidates=ys.map { lane -> IconPoint(from[i].x,lane) to IconPoint(to[i].x,lane) } +
            xs.map { lane -> IconPoint(lane,from[i].y) to IconPoint(lane,to[i].y) }
        for((a,b) in candidates.sortedBy { (a,b) -> abs(a.x-from[i].x)+abs(a.y-from[i].y)+abs(b.x-to[i].x)+abs(b.y-to[i].y) }) {
            val first=from.toMutableList().apply { set(i,a) }
            val second=to.toMutableList().apply { set(i,b) }
            if(safeSegment(from,first)&&safeSegment(first,second)&&safeSegment(second,to)) return listOf(from,first,second,to)
        }
        return null
    }
    private fun startMotion() {
        host.removeCallbacks(motionTick)
        val from=visualPoints()
        val to=targetPoints().mapIndexed { i,p -> if(isFingerItem(i)) from[i] else p }
        val alpha=items.map { it.view.alpha }
        if (sameMotionPoints(from,to)) { settleMotion(); return }
        val hidden=mutableSetOf<Int>()
        for (i in items.indices) for (j in 0 until i) {
            if (isFingerItem(i) || isFingerItem(j) || i in hidden || j in hidden) continue
            if (pathsCross(from[i],to[i],from[j],to[j])) {
                // In a narrow row two icons cannot physically pass one another.
                // Keep the dragged icon visible and briefly fade the crossing neighbour.
                hidden.add(when { i==motionAnchor -> j; j==motionAnchor -> i; alpha[i]<=alpha[j] -> i; else -> j })
            }
        }
        val route=if(hidden.isNotEmpty()) findDetour(from,to,hidden) else null
        motion=IconMotion(from,to,alpha,if(route!=null) emptySet() else hidden,route,SystemClock.uptimeMillis(),if(route!=null) 340L else moveDurationMs)
        host.post(motionTick)
    }
    private val motionTick=object: Runnable {
        override fun run() {
            val plan=motion ?: return
            if (!host.isShown || !host.isAttachedToWindow) { settleMotion(); return }
            val t=((SystemClock.uptimeMillis()-plan.started).toFloat()/plan.duration).coerceIn(0f,1f)
            val crossing=plan.hidden.isNotEmpty()
            // Fade only when paths cross. Ordinary pushes use a continuous slide.
            val progress=if(crossing) smooth((t-.18f)/.64f) else 1f-(1f-t)*(1f-t)*(1f-t)
            val route=plan.route
            val routeStep=if(t<.25f) 0 else if(t<.75f) 1 else 2
            val routeT=smooth(when(routeStep) { 0 -> t/.25f; 1 -> (t-.25f)/.5f; else -> (t-.75f)/.25f })
            items.forEachIndexed { i,item ->
                if (isFingerItem(i)) return@forEachIndexed
                val a=route?.get(routeStep)?.get(i) ?: plan.from[i]
                val b=route?.get(routeStep+1)?.get(i) ?: plan.to[i]
                val f=if(route!=null) routeT else progress
                item.view.translationX=mix(a.x,b.x,f)
                item.view.translationY=mix(a.y,b.y,f)
                item.view.alpha=if(i in plan.hidden) {
                    when { t<.18f -> mix(plan.alpha[i],0f,smooth(t/.18f)); t<=.82f -> 0f; else -> baseAlpha()*smooth((t-.82f)/.18f) }
                } else mix(plan.alpha[i],baseAlpha(),smooth(t))
            }
            onChanged()
            if(t<1f) host.postDelayed(this,16L)
            else { motion=null; if(!sameMotionPoints(plan.to,targetPoints())) startMotion() else settleMotion() }
        }
    }
    private fun settleMotion() {
        host.removeCallbacks(motionTick); motion=null
        items.forEach { item ->
            if (!isFingerItem(item.index)) {
                item.view.translationX=item.x; item.view.translationY=item.y; item.view.alpha=baseAlpha()
            }
        }
        onChanged()
    }

    init {
        require(items.size == 4)
        items.forEach { item ->
            require(item.view.parent == null) { "Icon already has a parent" }
            host.addView(item.view, FrameLayout.LayoutParams(0,0, Gravity.TOP or Gravity.LEFT))
            item.view.scaleType = ImageView.ScaleType.FIT_CENTER
            item.view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> onChanged() }
        }
        updateArt()
        host.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,orr,ob ->
            if (r-l != orr-ol || b-t != ob-ot) { if (editing || selected!=null) cancel(); refresh() }
        }
        host.addOnAttachStateChangeListener(object: View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { refresh() }
            override fun onViewDetachedFromWindow(v: View) { cancel() }
        })
        refresh()
    }
    fun thumbnail(kind: CarIconKind, style: CarIconStyle) = CarIconDrawable(art,kind,style,true)
    private fun updateArt() {
        items.forEach { it.view.setImageDrawable(CarIconDrawable(art,it.kind,style,showNames)); it.view.alpha = 1f-transparency/100f }
        onChanged()
    }
    fun setSize(value: Int) {
        sizePercent=value.coerceIn(50,150); prefs.edit().putInt("menuIconSize",sizePercent).apply(); refresh()
    }
    fun setTransparency(value: Int) {
        transparency=value.coerceIn(0,80); prefs.edit().putInt("menuIconTransparency",transparency).apply()
        settleMotion()
    }
    fun setStyle(value: CarIconStyle) {
        style=value; prefs.edit().putString("menuIconStyle",value.name).apply(); updateArt()
    }
    fun setShowNames(value: Boolean) {
        showNames=value; prefs.edit().putBoolean("menuIconNames",value).apply(); updateArt()
    }
    private fun key(item: Item) = "menuIconPosition_${item.kind.name}"
    private fun place(item: Item, x: Float, y: Float) {
        item.x=x.coerceIn(gap,(host.width-item.w-gap).coerceAtLeast(gap))
        item.y=y.coerceIn(gap,(host.height-item.h-gap).coerceAtLeast(gap))
        item.view.translationX=item.x; item.view.translationY=item.y
    }
    fun refresh() {
        if (host.width<4 || host.height<4 || editing) return
        settleMotion()
        val ratio=470f/319f
        val baseWidth=min(host.width*.22f,host.height*.45f*ratio)
        // Logical 8 px at 720p, with the same inset on all four edges.
        gap=max(1f,(8f*host.height/720f).roundToInt().toFloat())
        gap=min(gap,((min(host.width,host.height)-4)/5f).coerceAtLeast(0f))
        val usableW=host.width-2*gap
        val usableH=host.height-2*gap
        // Guarantee four legal cells even at the largest icon setting.
        val rowW=min(floor((usableW-3*gap)/4f),floor(usableH)*ratio)
        val gridW=min(floor((usableW-gap)/2f),floor((usableH-gap)/2f)*ratio)
        val colW=min(floor(usableW),floor((usableH-3*gap)/4f)*ratio)
        val limit=max(rowW,max(gridW,colW)).coerceAtLeast(1f)
        val width=min((baseWidth*sizePercent/100f).roundToInt(),floor(limit).toInt()).coerceAtLeast(1)
        val height=(width/ratio).roundToInt().coerceIn(1,host.height)
        val preferred=items.map { item ->
            item.w=width; item.h=height
            val lp=item.view.layoutParams as FrameLayout.LayoutParams
            if (lp.width!=width || lp.height!=height) {
                lp.width=width; lp.height=height; item.view.layoutParams=lp
            }
            val centerX=prefs.getFloat(key(item)+"X",.14f+item.index*.24f).coerceIn(0f,1f)*host.width
            val centerY=prefs.getFloat(key(item)+"Y",.445f).coerceIn(0f,1f)*host.height
            IconPoint(centerX-width/2f,centerY-height/2f)
        }
        arrange(preferred,0)
        onChanged()
    }
    private fun hit(x: Float,y: Float): Item? = items.asReversed().firstOrNull { item ->
        if (!item.view.isShown || item.w<=0 || item.h<=0) false
        else if (item.view.alpha<=.01f) false
        else if (style==CarIconStyle.CIRCLE) {
            val dx=x-item.view.translationX-item.w/2f; val dy=y-item.view.translationY-item.h/2f
            dx*dx+dy*dy <= (item.h/2f)*(item.h/2f)
        } else x>=item.view.translationX && x<item.view.translationX+item.w && y>=item.view.translationY && y<item.view.translationY+item.h
    }
    private fun localX(p: TouchPointers.Pointer) = p.x-host.left-((host.parent as? View)?.left ?: 0)
    private fun localY(p: TouchPointers.Pointer) = p.y-host.top-((host.parent as? View)?.top ?: 0)
    fun owns(view: View) = items.any { it.view === view }
    fun contains(view: View,p: TouchPointers.Pointer) = hit(localX(p),localY(p))?.view === view
    fun hasIconAt(p: TouchPointers.Pointer) = hit(localX(p),localY(p)) != null

    private fun beginDrag(item: Item) {
        settleMotion()
        dragOrigin=targetPoints()
        selected=item
        active=true; consumed=true; startX=item.x; startY=item.y
        dragOriginalZ=item.view.translationZ
        item.view.translationZ=dragOriginalZ+max(1f,gap*2f)
        onActivated()
    }
    private val hold = Runnable {
        val item=selected
        if (item!=null && canEdit() && host.isShown) {
            editOrigin=targetPoints()
            editing=true
            beginDrag(item)
            started=SystemClock.uptimeMillis()
            // Same constant inset and slow +/-2.1 degree swing as before.
            val radians=2.1*PI/180.0
            val c=cos(radians); val s=sin(radians)
            items.forEach {
                val w=it.w.toDouble().coerceAtLeast(1.0); val h=it.h.toDouble().coerceAtLeast(1.0)
                val scale=min(1.0,min(w/(w*c+h*s),h/(w*s+h*c))).toFloat()
                it.view.scaleX=scale; it.view.scaleY=scale
            }
            host.post(wiggle)
        } else { selected=null; pointer=-1 }
    }
    private val wiggle = object: Runnable {
        override fun run() {
            if (!editing) return
            if (!canEdit() || !host.isShown) { finishEditing(false); return }
            val phase=(SystemClock.uptimeMillis()-started)/1000.0*PI*7
            items.forEach { it.view.rotation = (sin(phase+it.index*1.5)*2.1).toFloat() }
            onChanged(); host.postDelayed(this,16L)
        }
    }
    // Release just the lifted icon. Keep the edit session and wiggle alive.
    private fun finishDrag(keep: Boolean) {
        host.removeCallbacks(hold)
        val item=selected
        val wasActive=active && item!=null
        if (wasActive && item!=null) {
            item.view.translationZ=dragOriginalZ
            if (!keep) dragOrigin?.let { origin ->
                host.removeCallbacks(motionTick); motion=null
                items.forEachIndexed { i,moved -> place(moved,origin[i].x,origin[i].y); moved.view.alpha=baseAlpha() }
            }
        }
        dragOrigin=null; selected=null; pointer=-1; active=false; exitTap=false
        if (wasActive && keep) startMotion()
        onChanged()
    }
    private fun finishEditing(save: Boolean) {
        finishDrag(save)
        host.removeCallbacks(wiggle)
        if (editing) {
            if (save && canEdit() && host.width>0 && host.height>0) {
                val editor=prefs.edit()
                items.forEach { moved ->
                    editor.putFloat(key(moved)+"X",((moved.x+moved.w/2f)/host.width).coerceIn(0f,1f))
                        .putFloat(key(moved)+"Y",((moved.y+moved.h/2f)/host.height).coerceIn(0f,1f))
                }
                editor.apply()
            } else editOrigin?.let { origin ->
                items.forEachIndexed { i,moved -> place(moved,origin[i].x,origin[i].y) }
            }
        }
        editOrigin=null; editing=false
        items.forEach { it.view.rotation=0f; it.view.scaleX=1f; it.view.scaleY=1f }
        settleMotion()
    }
    fun cancel() { finishEditing(false); consumed=false }
    fun handle(e: TouchPointers.Event, allowStart: Boolean): Boolean {
        if (e.action==MotionEvent.ACTION_DOWN) {
            finishDrag(false); consumed=false
            if (!canEdit() || !host.isShown) {
                if (editing) finishEditing(false)
                return false
            }
            val p=e.pointers.firstOrNull() ?: return false
            downX=localX(p); downY=localY(p)
            if (editing) {
                pointer=p.id; consumed=true
                val item=if (allowStart) hit(downX,downY) else null
                if (item!=null) beginDrag(item) else {
                    exitTap=true
                    onActivated()
                }
                return true // Never launch an app or start a clock drag in icon edit mode.
            }
            if (!allowStart) return false
            selected=hit(downX,downY) ?: return false
            pointer=p.id; host.postDelayed(hold,800L)
            return false // preserve the normal app-launch tap
        }
        val wasConsumed=consumed
        if (!canEdit() || !host.isShown) {
            finishEditing(false)
            if (e.action==MotionEvent.ACTION_UP || e.action==MotionEvent.ACTION_CANCEL) consumed=false
            return wasConsumed
        }
        val p=e.pointers.firstOrNull { it.id==pointer }
        when(e.action) {
            MotionEvent.ACTION_MOVE -> {
                val item=selected
                if (p==null) finishDrag(false)
                else {
                    val dx=localX(p)-downX; val dy=localY(p)-downY
                    if (active && item!=null) { moveWithNeighbours(item,startX+dx,startY+dy); onChanged() }
                    else if (dx*dx+dy*dy>slop*slop) finishDrag(false)
                }
            }
            MotionEvent.ACTION_UP -> {
                val item=selected
                if (exitTap && p!=null && editing) {
                    val dx=localX(p)-downX; val dy=localY(p)-downY
                    if (dx*dx+dy*dy<=slop*slop) finishEditing(true) else finishDrag(false)
                } else {
                    if (active && item!=null && p!=null) moveWithNeighbours(item,startX+localX(p)-downX,startY+localY(p)-downY)
                    finishDrag(p!=null)
                }
                consumed=false
            }
            MotionEvent.ACTION_CANCEL -> { finishDrag(false); consumed=false }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> finishDrag(false)
        }
        return wasConsumed
    }
}
