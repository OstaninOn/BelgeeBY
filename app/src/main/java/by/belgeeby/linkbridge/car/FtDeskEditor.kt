package by.belgeeby.linkbridge.car

import android.content.SharedPreferences
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.*

internal class FtDeskEditor(
    private val host: FrameLayout,
    private val prefs: SharedPreferences,
    widgets: Map<String,View>,
    clock: View, date: View,
    private val icons: CarIconController,
    private val allowed: () -> Boolean,
    private val activate: () -> Unit,
    private val changed: () -> Unit
) {
    private class Part(val key:String, val view:View, val widget:Boolean) {
        var sx=1f
        var sy=1f
        var originalX=0f
        var originalY=0f
    }
    private val parts = widgets.map { Part(it.key,it.value,true) } +
        listOf(Part("clockPosition",clock,false), Part("datePosition",date,false))
    private fun visible() = parts.filter { it.view.isShown && it.view.width>0 && it.view.height>0 }
    private var moving:Part?=null
    private var pointer = -1
    private var downX=0f
    private var downY=0f
    private var startX=0f
    private var startY=0f
    private var exitTap=false
    private var started=0L
    private val slop=ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
    var editing=false
        private set

    // Coordinates in the menu before the temporary wiggle transform.
    private fun box(part:Part):RectF {
        val v=part.view
        val parent=v.parent as View
        val dx=if(parent===host) 0f else parent.x
        val dy=if(parent===host) 0f else parent.y
        val sx=if(editing) part.sx else v.scaleX
        val sy=if(editing) part.sy else v.scaleY
        val x=dx+v.x+v.pivotX*(1f-sx)
        val y=dy+v.y+v.pivotY*(1f-sy)
        if (part.widget) return RectF(x,y,x+v.width*sx,y+v.height*sy)
        val ink=v.ftLocalInk()
        return RectF(x+ink.left*sx,y+ink.top*sy,x+ink.right*sx,y+ink.bottom*sy)
    }
    fun obstacles() = visible().map { box(it) }

    private fun place(part:Part, x:Float, y:Float, blocks:List<RectF>):Boolean {
        val old=box(part)
        val w=old.width()
        val h=old.height()
        val edge=4f
        val right=host.width-w-edge
        val bottom=host.height-h-edge
        if(right<edge || bottom<edge) return false
        var tx=x.coerceIn(edge,right)
        var ty=y.coerceIn(edge,bottom)
        // Snap a near miss only during a drag, never on a layout refresh.
        if (editing && moving===part) {
            val radius=10f
            val nearX=mutableListOf(edge,right)
            val nearY=mutableListOf(edge,bottom)
            for(b in blocks) {
                if(ty<b.bottom && ty+h>b.top) {
                    nearX.add(b.left-w-4f); nearX.add(b.right+4f)
                }
                if(tx<b.right && tx+w>b.left) {
                    nearY.add(b.top-h-4f); nearY.add(b.bottom+4f)
                }
            }
            nearX.filter { it in edge..right }.minByOrNull { abs(it-tx) }?.let {
                if(abs(it-tx)<=radius) tx=it
            }
            nearY.filter { it in edge..bottom }.minByOrNull { abs(it-ty) }?.let {
                if(abs(it-ty)<=radius) ty=it
            }
        }
        val xs=mutableListOf(tx,edge,right)
        val ys=mutableListOf(ty,edge,bottom)
        for(b in blocks) {
            xs.add(b.left-w-4f); xs.add(b.right+4f)
            ys.add(b.top-h-4f); ys.add(b.bottom+4f)
        }
        var best=Float.POSITIVE_INFINITY
        var left=0f
        var top=0f
        for(a in xs) for(b in ys) {
            if(a<edge || a>right || b<edge || b>bottom) continue
            val score=(a-tx)*(a-tx)+(b-ty)*(b-ty)
            if(score>=best) continue
            if(blocks.any { a+w+3.99f>it.left && a<it.right+3.99f &&
                            b+h+3.99f>it.top && b<it.bottom+3.99f }) continue
            left=a; top=b; best=score
            if(score==0f) break
        }
        if(!best.isFinite()) return false
        part.view.translationX += left-old.left
        part.view.translationY += top-old.top
        return true
    }

    // Repair old overlapping defaults after a layout change, without saving until a tap.
    private val repair = Runnable {
        if (!editing && !icons.deskIconEditing && host.isShown && host.width>0) {
            val blocks=icons.deskBoxes().toMutableList()
            val ordered=visible().sortedByDescending {
                prefs.contains(it.key + if(it.widget) "x" else "X")
            }
            for(part in ordered) {
                val r=box(part)
                place(part,r.left,r.top,blocks)
                blocks.add(box(part))
            }
            changed()
        }
    }
    fun refresh() {
        host.removeCallbacks(repair)
        if (!editing && host.isAttachedToWindow) host.postOnAnimation(repair)
    }
    private val raised=mutableListOf<Pair<View,Float>>()
    private var beforeX=0f
    private var beforeY=0f

    private fun lift(part:Part) {
        val v=part.view
        beforeX=v.translationX
        beforeY=v.translationY
        val r=box(part)
        startX=r.left
        startY=r.top
        // Tiles live in a layer below the icon grid. Raise both levels temporarily.
        var child:View=v
        while(child!==host) {
            val parent=child.parent as? ViewGroup ?: break
            var topZ=child.z
            for(i in 0 until parent.childCount) topZ=max(topZ,parent.getChildAt(i).z)
            raised.add(child to child.translationZ)
            child.translationZ=topZ+1f-child.elevation
            child=parent
        }
    }

    private fun move(p: TouchPointers.Pointer) {
        val part=moving ?: return
        val r=box(part)
        val right=host.width-r.width()-4f
        val bottom=host.height-r.height()-4f
        if(right<4f || bottom<4f) return
        // Follow the finger across occupied areas. Only the screen edges constrain motion.
        part.view.translationX=beforeX+((startX+p.x-downX).coerceIn(4f,right)-startX)
        part.view.translationY=beforeY+((startY+p.y-downY).coerceIn(4f,bottom)-startY)
        changed()
    }
    private val wiggle=object:Runnable {
        override fun run() {
            if(!editing) return
            if(!allowed() || !host.isShown) { cancel(); return }
            val phase=(SystemClock.uptimeMillis()-started)/1000.0*PI*7
            parts.forEachIndexed { i,part ->
                val v=part.view
                if(v.visibility==View.VISIBLE && v.width>0 && v.height>0) {
                    v.rotation=(sin(phase+i*1.5)*2.1).toFloat()
                }
            }
            changed()
            host.postDelayed(this,16L)
        }
    }
    private val hold=Runnable {
        val part=moving
        if(part!=null && part.view.isShown && allowed() && !icons.deskIconEditing) {
            activate()
            host.removeCallbacks(repair)
            // Match the launcher icons: reserve space once, animate only rotation.
            val radians=2.1*PI/180.0
            val c=cos(radians)
            val sine=sin(radians)
            for(item in parts) {
                val v=item.view
                item.sx=v.scaleX; item.sy=v.scaleY
                item.originalX=v.translationX; item.originalY=v.translationY
                if(v.visibility==View.VISIBLE && v.width>0 && v.height>0) {
                    val w=(v.width*item.sx).toDouble().coerceAtLeast(1.0)
                    val h=(v.height*item.sy).toDouble().coerceAtLeast(1.0)
                    val fit=min(1.0,min(w/(w*c+h*sine),h/(w*sine+h*c))).toFloat()
                    v.scaleX=item.sx*fit
                    v.scaleY=item.sy*fit
                }
            }
            editing=true
            lift(part)
            started=SystemClock.uptimeMillis()
            host.post(wiggle)
        }
    }
    private fun release(drop:TouchPointers.Pointer?=null) {
        host.removeCallbacks(hold)
        val part=moving
        if(part!=null && raised.isNotEmpty()) {
            var placed=false
            if(drop!=null && part.view.isShown) {
                val blocks=icons.deskBoxes()+visible().filter { it!==part }.map { box(it) }
                placed=place(part,startX+drop.x-downX,startY+drop.y-downY,blocks)
            }
            if(!placed) {
                part.view.translationX=beforeX
                part.view.translationY=beforeY
            }
        }
        for((v,z) in raised) v.translationZ=z
        if(raised.isNotEmpty()) changed()
        raised.clear()
        moving=null; pointer=-1; exitTap=false
    }
    private fun finish(save:Boolean) {
        release()
        host.removeCallbacks(wiggle)
        if(!editing) return
        val editor=prefs.edit()
        for(part in parts) {
            val v=part.view
            v.rotation=0f; v.scaleX=part.sx; v.scaleY=part.sy
            if(!save) {
                v.translationX=part.originalX; v.translationY=part.originalY
            } else if(v.isShown && v.width>0 && v.height>0 && host.width>0 && host.height>0) {
                val b=box(part)
                val x=(b.centerX()/host.width).coerceIn(0f,1f)
                val y=(b.centerY()/host.height).coerceIn(0f,1f)
                editor.putFloat(part.key + if(part.widget) "x" else "X",x)
                editor.putFloat(part.key + if(part.widget) "y" else "Y",y)
            }
        }
        editing=false
        if(save) editor.apply()
        refresh()
        changed()
    }
    fun cancel() { host.removeCallbacks(repair); finish(false) }

    fun handle(e: TouchPointers.Event, reserved:Boolean):Boolean {
        val wasEditing=editing
        if(!allowed() || icons.deskIconEditing) {
            if(editing || moving!=null) cancel()
            return wasEditing
        }
        if(e.action==MotionEvent.ACTION_DOWN) {
            release()
            val p=e.pointers.firstOrNull() ?: return editing
            if(reserved || icons.hasIconAt(p)) return editing
            pointer=p.id; downX=p.x; downY=p.y
            val part=visible().asReversed().firstOrNull { box(it).contains(p.x-host.left,p.y-host.top) }
            moving=part
            if(part==null) exitTap=editing
            else if(editing) {
                lift(part)
            } else host.postDelayed(hold,800L)
            return editing
        }
        val p=e.pointers.firstOrNull { it.id==pointer }
        if(p==null || e.action==MotionEvent.ACTION_CANCEL ||
            e.action==MotionEvent.ACTION_POINTER_DOWN || e.action==MotionEvent.ACTION_POINTER_UP) {
            release()
            return editing
        }
        val moved=hypot(p.x-downX,p.y-downY)>slop
        if(e.action==MotionEvent.ACTION_MOVE) {
            if(moved) exitTap=false
            if(editing) move(p) else if(moved) release()
        } else if(e.action==MotionEvent.ACTION_UP) {
            if(editing && exitTap && !moved) finish(true)
            else release(if(editing) p else null)
        }
        return wasEditing
    }
    init {
        parts.filterNot { it.widget }.forEach { part ->
            part.view.ftClockRenderer()?.onInkChanged = { refresh() }
        }
        host.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View) { refresh() }
            override fun onViewDetachedFromWindow(v:View) { cancel() }
        })
        host.addOnLayoutChangeListener { _,l,t,r,b,ol,ot,orr,ob ->
            if(r-l!=orr-ol || b-t!=ob-ot) { cancel(); refresh() }
        }
        refresh()
    }
}
