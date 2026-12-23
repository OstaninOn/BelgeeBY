package by.belgeeby.linkbridge;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.Gravity;
import android.view.MotionEvent;
import org.json.JSONObject;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class BrowserPanel extends FrameLayout {

    private final Runnable onClose;

    private static final String GOOGLE =
            "https://www.google.com/";

    private static final String YOUTUBE =
            "https://www.youtube.com/";

    private WebView web;
    private final TextView menuButton;
    private final TextView backButton;
    private final boolean youtube;
    private final boolean music;
    private MusicSizeButton resizeButton;

    private static final class MusicSizeButton extends View {
        private final android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path corner = new android.graphics.Path();
        private android.animation.ValueAnimator morph;
        private boolean expanded;
        private float fraction;
        MusicSizeButton(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            setContentDescription("Развернуть на весь экран");
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            corner.moveTo(-4f,4f);
            corner.lineTo(-4f,-1.5f);
            corner.quadTo(-4f,-4f,-1.5f,-4f);
            corner.lineTo(4f,-4f);
        }
        void setExpanded(boolean value) {
            if(value==expanded)return;
            expanded=value;
            setContentDescription(value?"Вернуть на половину экрана":"Развернуть на весь экран");
            if(morph!=null)morph.cancel();
            float end=value?1f:0f;
            if(!isShown()||getWidth()==0){fraction=end;invalidate();return;}
            morph=android.animation.ValueAnimator.ofFloat(fraction,end);
            morph.setDuration(320L);
            morph.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            morph.addUpdateListener(a->{fraction=(Float)a.getAnimatedValue();invalidate();});
            morph.start();
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
        @Override protected void onDetachedFromWindow(){
            if(morph!=null)morph.cancel();
            fraction=expanded?1f:0f;
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(android.graphics.Canvas c){
            super.onDraw(c);
            int save=c.save();
            c.translate(getWidth()/2f,getHeight()/2f);
            float s=Math.min(getWidth(),getHeight())/56f*(isPressed()?.93f:1f);
            c.scale(s,s);
            ink.setStyle(android.graphics.Paint.Style.FILL);
            ink.setColor(isPressed()?0xD4333944:0xA0101219);
            c.drawRoundRect(-22f,-22f,22f,22f,13f,13f,ink);
            ink.setStyle(android.graphics.Paint.Style.STROKE);
            ink.setStrokeWidth(2.6f);
            ink.setColor(0xFFFFFFFF);
            float offset=8f-1.6f*(float)Math.sin(Math.PI*fraction);
            for(int i=0;i<4;i++){
                int mark=c.save();
                c.translate(-offset,-offset);
                c.rotate(180f*fraction);
                c.drawPath(corner,ink);
                c.restoreToCount(mark);
                c.rotate(90f);
            }
            c.restoreToCount(save);
        }
    }

    private static final String MUSIC_SCRIPT="(function(){\n if(window!==top || !/^https:\\/\\/music\\.yandex\\.(ru|by|kz|uz|com)$/.test(location.origin)||window.__ft3)return;\n const ms=navigator.mediaSession, actions=Object.create(null), media=new Set();\n if(ms)try{\n   const register=ms.setActionHandler;\n   ms.setActionHandler=function(action,fn){\n     const result=register.call(this,action,fn);\n     if(this===ms) actions[action]=fn;\n     return result;\n   };\n }catch(e){}\n function remember(el){\n   if(el instanceof HTMLMediaElement){\n     media.delete(el);media.add(el);\n     if(media.size>4)media.delete(media.values().next().value);\n   }\n }\n document.addEventListener('play',e=>remember(e.target),true);\n // Some desktop players use an Audio element detached from the document.\n if(typeof HTMLMediaElement!=='undefined')try{\n   const play=HTMLMediaElement.prototype.play;\n   HTMLMediaElement.prototype.play=function(){\n     const result=play.apply(this,arguments);\n     remember(this);\n     return result;\n   };\n }catch(e){}\n let pausedByWidget=null;\n function current(){\n   const list=Array.from(new Set([...media,...document.querySelectorAll('audio,video')])).reverse().filter(e=>(e.currentSrc||e.src||e.srcObject)&&!e.ended);\n   const sound=list.filter(e=>e.tagName==='AUDIO');\n   return sound.find(e=>!e.paused&&!e.muted)||sound.find(e=>!e.paused)||\n     list.find(e=>!e.paused&&!e.muted)||\n     (pausedByWidget&&list.includes(pausedByWidget.el)?pausedByWidget.el:null)||\n     sound.find(e=>e.currentTime>0)||sound[0];\n }\n function playing(){\n   const el=current();\n   if(el&&el.tagName==='AUDIO'&&(!el.paused||pausedByWidget?.el===el))return !el.paused;\n   return ms&&ms.playbackState!=='none'?ms.playbackState==='playing':!!el&&!el.paused;\n }\n function button(action){\n   let best=null, max=-1;\n   for(const b of document.querySelectorAll('button,[role=\"button\"]')){\n     const rect=b.getBoundingClientRect();\n     if(!rect.width||!rect.height||b.disabled||b.getAttribute('aria-disabled')==='true'||getComputedStyle(b).visibility==='hidden')continue;\n     const label=[b.getAttribute('aria-label'),b.title].filter(Boolean).join(' ').toLowerCase().trim();\n     const id=[label,b.getAttribute('data-test-id'),b.getAttribute('data-testid'),b.querySelector('use')?.getAttribute('href')].filter(Boolean).join(' ').replace(/([a-z])([A-Z])/g,'$1 $2').toLowerCase().replace(/[-_]/g,' ');\n     if(/страниц|слайд|карусел|подборк|playlist|плейлист|альбом|очеред|shuffle|queue|repeat|seek|перемот|станци|подкаст/.test(id))continue;\n     const next=/следующ|\\bnext\\b/.test(id),prev=/предыдущ|\\bprev(ious)?\\b/.test(id);\n     const player=b.closest('[class*=\"player\" i],[class*=\"vibe\" i],[class*=\"playback\" i],[data-test-id*=\"player\" i],footer');\n     if(action==='nexttrack'||action==='previoustrack'){\n       if(next===prev||next!==(action==='nexttrack')||(!player&&!/трек|track/.test(id)))continue;\n     }else{\n       if(next||prev||!player)continue;\n       if(!/^(пауза|приостановить|продолжить|играть|воспроизвести|play|pause|resume)( трек| воспроизведение| track| playback)?$/.test(label)&&!/\\b(play pause|pause play)\\b/.test(id))continue;\n     }\n     const score=(player?10:0)+(/трек|track|player|play pause/.test(id)?5:0)+(rect.top>=0&&rect.bottom<=innerHeight?2:0);\n     if(score>max){best=b;max=score}\n   }\n   return best;\n }\n function dispatch(action){\n   if(typeof actions[action]==='function'){\n     try{actions[action]({action});return true}catch(e){return false}\n   }\n   const b=button(action);\n   if(!b)return false;\n   b.click();return true;\n }\n function command(cmd){\n   if(cmd==='NEXT'||cmd==='PREVIOUS'){\n     pausedByWidget=null;\n     return dispatch(cmd==='NEXT'?'nexttrack':'previoustrack');\n   }\n   const el=current();\n   if(cmd==='UP'||cmd==='DOWN'){\n     if(!el)return false;\n     const v=Math.max(0,Math.min(1,(el.muted?0:el.volume)+(cmd==='UP' ? 0.1 : -0.1)));\n     el.volume=v;el.muted=v===0;return true;\n   }\n   if(cmd!=='TOGGLE')return false;\n   if(el&&el.tagName==='AUDIO'){\n     const src=el.currentSrc||el.src||el.srcObject;\n     if(!el.paused){\n       pausedByWidget={el,src};\n       el.pause();return true;\n     }\n     if(pausedByWidget?.el===el&&pausedByWidget.src===src){\n       el.play().catch(()=>console.warn('Music resume blocked'));return true;\n     }\n   }\n   return dispatch(playing()?'pause':'play');\n }\n let touch=null;\n document.addEventListener('touchstart',e=>{\n   touch=null;\n   if(e.touches.length!==1)return;\n   const t=e.touches[0];\n   if(t.clientX>innerWidth*.46||e.target.closest('input,textarea,[role=slider],[contenteditable=true]'))return;\n   const chain=[];\n   for(let p=e.target;p&&p!==document.body;p=p.parentElement){\n     if(p.scrollHeight>p.clientHeight+3&&p.clientHeight>50&&p.clientWidth<innerWidth*.75)chain.push(p);\n   }\n   const box=chain.find(p=>/auto|scroll/.test(getComputedStyle(p).overflowY))||chain[0];\n   if(box||e.target.closest('[class*=\"vibe\" i],[class*=\"carousel\" i],[class*=\"swiper\" i]'))touch={target:e.target,box,y:t.clientY,x:t.clientX,last:t.clientY,active:false};\n },{capture:true,passive:true});\n document.addEventListener('touchmove',e=>{\n   if(!touch||e.touches.length!==1){touch=null;return}\n   const t=e.touches[0],dy=touch.y-t.clientY;\n   if(!touch.active){\n     if(Math.abs(dy)<5)return;\n     if(Math.abs(t.clientX-touch.x)>Math.abs(dy)){touch=null;return}\n     touch.active=true;\n   }\n   if(!e.cancelable)return;\n   e.preventDefault();\n   const box=touch.box,delta=touch.last-t.clientY;\n   touch.last=t.clientY;\n   if(box)box.scrollTop+=delta;\n   else touch.target.dispatchEvent(new WheelEvent('wheel',{deltaY:delta,clientX:t.clientX,clientY:t.clientY,bubbles:true,cancelable:true}));\n },{capture:true,passive:false});\n for(const type of ['touchend','touchcancel'])document.addEventListener(type,()=>{touch=null},true);\n window.__ft3={command,playing};\n})();\n";
    // Keep a desktop-size layout even when the host only occupies half the display.
    private MusicViewport musicViewport;
    private boolean musicExpanded;
    private boolean wavePage;
    private float waveAxis=.75f;
    public float musicSeamRadius(){
        int full=getParent() instanceof View ? ((View)getParent()).getWidth():0;
        float progress=full>0?Math.max(0f,Math.min(1f,(full-getWidth())/(float)Math.max(1,full-compactMusicWidth(full,0)))):
                (musicExpanded?0f:1f);
        return Math.min(dp(10),Math.min(getWidth(),getHeight())*.20f)*progress;
    }
    public boolean musicDockLeft(){return dockLeft;}
    private boolean dockLeft;
    public void setDockLeft(boolean left){
        if(left==dockLeft)return;
        dockLeft=left;
        invalidateOutline();
    }
    private float rowSpan;
    private Runnable widthListener;
    public void setWidthListener(Runnable listener){widthListener=listener;}
    public int compactMusicWidth(int full,int gap){
        int max=Math.max(1,full-2*gap);
        int fallback=Math.max(1,full/2-2*gap);
        if(rowSpan<=0)return fallback;
        return Math.min(max,Math.round(rowSpan*full)+2*dp(2));
    }
    private void updateSpan(float span){
        if(!Float.isFinite(span)||Math.abs(rowSpan-span)<.003f)return;
        rowSpan=span;
        if(widthListener!=null)post(widthListener);
    }
    private void updateWaveAxis(float axis){
        if(!Float.isFinite(axis)||axis<.54f||axis>.90f||Math.abs(axis-waveAxis)<.002f)return;
        waveAxis=axis;
        if(musicViewport!=null)musicViewport.requestLayout();
    }
    private final class MusicViewport extends FrameLayout {
        MusicViewport(Context c) {
            super(c);
            setClipChildren(true);
            setClipToPadding(true);
            setBackgroundColor(0xFF101014);
        }
        @Override protected void onMeasure(int ws,int hs) {
            int w=Math.max(1,MeasureSpec.getSize(ws)), h=Math.max(1,MeasureSpec.getSize(hs));
            setMeasuredDimension(w,h);
            if(getChildCount()==0)return;
            View child=getChildAt(0);
            View parent=BrowserPanel.this.getParent() instanceof View?(View)BrowserPanel.this.getParent():null;
            int fullWidth=parent==null?w:Math.max(w,parent.getWidth());
            // Use one physical-size WebView for the wave page. The half-window clips
            // the right part of this same page; expansion reveals the rest.
            boolean crop=wavePage&&inputTarget==NONE;
            int cw=crop?fullWidth:w;
            child.setPivotX(0);child.setPivotY(0);
            child.setScaleX(1f);child.setScaleY(1f);
            // Align the whole player, preserving WebView scale and touch coordinates.
            float half=Math.max(0f,Math.min(1f,(cw-w)/(float)Math.max(1,cw-compactMusicWidth(cw,0))));
            float offset=w*.5f-cw*(.5f+(waveAxis-.5f)*half);
            child.setTranslationX(crop?Math.max(w-cw,Math.min(0f,offset)):0f);
            child.setTranslationY(0f);
            child.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),
                          MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            if(getChildCount()==0)return;
            View child=getChildAt(0);
            child.layout(0,0,child.getMeasuredWidth(),child.getMeasuredHeight());
        }
    }

    // Translate vertical swipes on the desktop station list into wheel input.
    private boolean listPending, listScrolling;
    private float listX,listY,listLastY;
    private void wheel(float dy,long time) {
        MotionEvent.PointerProperties p=new MotionEvent.PointerProperties();
        p.id=0;p.toolType=MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();
        c.x=listX;c.y=listY;
        float unit=android.view.ViewConfiguration.get(getContext()).getScaledVerticalScrollFactor();
        c.setAxisValue(MotionEvent.AXIS_VSCROLL,1.30f*dy/Math.max(1f,unit));
        MotionEvent event=MotionEvent.obtain(time,time,MotionEvent.ACTION_SCROLL,1,
            new MotionEvent.PointerProperties[]{p},new MotionEvent.PointerCoords[]{c},
            0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_MOUSE,0);
        try{web.dispatchGenericMotionEvent(event);}finally{event.recycle();}
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(!music||released||web==null)return super.dispatchTouchEvent(e);
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            listX=e.getX();listY=listLastY=e.getY();
            listScrolling=false;
            listPending=musicExpanded&&musicHome&&inputTarget==NONE&&fullscreen==null
                    &&listX>getWidth()*.085f&&listX<getWidth()*.49f
                    &&web.getWidth()==getWidth();
        }
        if(listPending&&e.getPointerCount()!=1)listPending=false;
        if(listPending&&action==MotionEvent.ACTION_MOVE){
            float dx=Math.abs(e.getX()-listX),dy=Math.abs(e.getY()-listY);
            int slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if(dx>slop&&dx>=dy)listPending=false;
            else if(dy>slop&&dy>dx){
                listPending=false;listScrolling=true;
                MotionEvent cancel=MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
            }else return true;
        }
        if(listScrolling){
            if(action==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1){
                float delta=e.getY()-listLastY;
                if(Math.abs(delta)>=1f){wheel(delta,e.getEventTime());listLastY=e.getY();}
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)listScrolling=false;
            return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)listPending=false;
        return super.dispatchTouchEvent(e);
    }
    private boolean musicHome;
    private static final String MUSIC_TITLE_SCRIPT = "(function(){\n if(window!==top || !/^https:\\/\\/music\\.yandex\\.(ru|by|com|kz|uz)$/.test(location.origin))return null;\n const w=innerWidth,h=innerHeight;\n if(!w||!h)return null;\n const home=/^\\/(?:home|vibe|my-wave)?\\/?$/.test(location.pathname);\n // Only adjust the actual music site's viewport. Keep authorization pages untouched.\n // The viewport is wide enough for the native desktop player and fits the physical\n // WebView through WebView's overview mode.\n let meta=document.querySelector('meta[name=viewport]');\n if(!meta){meta=document.createElement('meta');meta.name='viewport';document.head.appendChild(meta);}\n const width=VIEWPORT_WIDTH;\n const content='width='+width+', initial-scale=INITIAL_SCALE';\n if(meta.content!==content)meta.content=content;\n let brand=null,bs=-1,wave=null,ws=-1;\n const exact=/^(яндекс\\s*музыка|yandex\\s*music)$/i;\n const vibe=/^(моя\\s*волна|my\\s*wave)$/i;\n const nodes=document.querySelectorAll('a,button,[role=link],[aria-label],[title],[class*=\"logo\" i],[class*=\"brand\" i],img[alt],h1,h2,h3,[class*=\"title\" i],[class*=\"vibe\" i]');\n let evidence=false;\n for(const el of nodes){\n   const b=el.getBoundingClientRect();\n   if(b.width<8||b.height<8||b.right<0||b.bottom<0||b.left>w||b.top>h)continue;\n   const c=getComputedStyle(el);\n   if(c.display==='none'||c.visibility==='hidden'||Number(c.opacity)===0)continue;\n   const label=[el.getAttribute('aria-label'),el.getAttribute('title'),el.getAttribute('alt')].filter(Boolean).join(' ');\n   const t=(el.textContent||'').trim();\n   const cls=typeof el.className==='string'?el.className:'';\n   const homeLink=el.tagName==='A' && (el.getAttribute('href')==='/'||el.getAttribute('href')==='https://'+location.host+'/');\n   if(b.left<w*.18&&b.top<Math.min(110,h*.15)&&b.width<w*.35&&b.height<Math.min(120,h*.20)){\n     let n=exact.test(label)||exact.test(t)?60:0;\n     if(/logo|brand/i.test(cls))n+=25;\n     if(homeLink)n+=30;\n     if(n>=25&&n>bs){brand=b;bs=n;}\n   }\n   if(home&&b.left+b.width/2>w*.53&&b.width<w*.55&&b.height<h*.35&&b.top<h*.75){\n     let n=vibe.test(label)||vibe.test(t)?100:0;\n     if(/vibe.*(?:title|heading)|(?:title|heading).*vibe/i.test(cls))n+=45;\n     if(/^H[123]$/.test(el.tagName)&&b.top>h*.1&&b.width>60)n+=15;\n     if(n>=45)evidence=true;\n     if(n>ws&&n>0){wave=b;ws=n;}\n   }\n }\n // Prefer the actual text bounds, even if a large animated wrapper moves.\n if(home&&document.body&&document.createRange){\n   const walker=document.createTreeWalker(document.body,4);\n   const range=document.createRange();\n   let node;\n   while((node=walker.nextNode())){\n     if(!vibe.test(node.nodeValue.trim()))continue;\n     const parent=node.parentElement;\n     if(!parent||parent.closest('script,style,noscript,template'))continue;\n     range.selectNodeContents(node);\n     const r=range.getBoundingClientRect();\n     if(r.width<30||r.height<10||r.top<0||r.bottom>h*.82||r.left+r.width/2<w*.52)continue;\n     const style=getComputedStyle(parent);\n     if(style.visibility==='hidden'||Number(style.opacity)===0)continue;\n     const rank=200+r.height;\n     if(rank>ws){wave=r;ws=rank;evidence=true;}\n   }\n }\n // The site's title can change during playback. Keep the wave crop active on\n // the same home route after the first real wave heading is found.\n if(!home)window.__ftWaveSeen=false;\n else if(evidence)window.__ftWaveSeen=true;\n const active=home&&!!window.__ftWaveSeen;\n function rect(b,pad){\n   return b?{left:Math.max(0,b.left-pad)/w,right:Math.min(w,b.right+pad)/w,top:Math.max(0,b.top-pad)/h,bottom:Math.min(h,b.bottom+pad)/h}:null;\n }\n function playerAxis(){\n   if(!active)return 0;\n   let play=null,cover=null;\n   const title=wave?(wave.left+wave.width/2)/w:0;\n   const middle=title>.54&&title<.91?title:.73;\n   for(const e of document.querySelectorAll('button,[role=\"button\"],img')){\n     const r=e.getBoundingClientRect();\n     const x=(r.left+r.width/2)/w,y=(r.top+r.height/2)/h;\n     if(x<.54||x>.9||Math.abs(x-middle)>.16||y<.32||y>.96||r.width<22||r.height<22||r.width>Math.min(w*.2,220))continue;\n     const st=getComputedStyle(e);\n     if(st.display==='none'||st.visibility==='hidden'||Number(st.opacity)<.1)continue;\n     const names=[e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-test-id'),e.getAttribute('class'),e.querySelector('use')?.getAttribute('href')].filter(Boolean).join(' ').replace(/([a-z])([A-Z])/g,'$1 $2').replace(/[-_]/g,' ').toLowerCase();\n     const score=Math.abs(x-middle)+Math.abs(y-(e.tagName==='IMG' ? .57 : .77))*.25;\n     if(e.tagName==='IMG'){\n       if(Math.abs(r.width-r.height)<r.width*.12&&r.width>=40&&y<.81&&(!cover||score<cover.score))cover={x,score};\n     }else if(/воспроизве|пауза|приостанов|слушать|\\bplay\\b|\\bpause\\b/.test(names)&&!/плейлист|playlist|shuffle/.test(names)&&(!play||score<play.score)){\n       play={x,score};\n     }\n   }\n   const anchors=[play?.x,cover?.x,title].filter(x=>x>.54&&x<.91).sort((a,b)=>a-b);\n   if(anchors.length===3)return anchors[1];\n   return play?.x||cover?.x||title||0;\n }\n function controls(axis){\n   if(!active||!axis)return null;\n   const buttons=[];\n   for(const e of document.querySelectorAll('button,[role=\"button\"]')){\n     const r=e.getBoundingClientRect(),x=(r.left+r.width/2)/w,y=(r.top+r.height/2)/h;\n     if(y<.36||y>.94||r.width<16||r.width>105||r.height<16||Math.abs(r.width-r.height)>r.height*.45||Math.abs(x-axis)>.31)continue;\n     const st=getComputedStyle(e);\n     if(st.visibility==='hidden'||Number(st.opacity)<.1)continue;\n     const name=[e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-test-id'),e.getAttribute('class'),e.querySelector('use')?.getAttribute('href')].filter(Boolean).join(' ').toLowerCase();\n     buttons.push({x,y,r,name});\n   }\n   let best=null,score=-1;\n   for(const l of buttons)for(const r of buttons){\n     if(l.x>axis-.06||r.x<axis+.06||Math.abs(l.y-r.y)*h>Math.max(7,l.r.height*.35)||Math.abs(l.x+r.x-2*axis)>.085)continue;\n     const row=buttons.filter(b=>Math.abs(b.y-l.y)*h<l.r.height*.4&&b.x>=l.x&&b.x<=r.x);\n     const volume=/громк|звук|volume|mute|speaker/.test(l.name);\n     const more=/ещё|еще|меню|действия|more|dots|ellipsis|option|menu/.test(r.name);\n     if(!(volume&&more)&&row.length<4)continue;\n     const span=(r.r.right-l.r.left)/w;\n     if(span<.17||span>.60)continue;\n     const rank=Number(volume)+Number(more)+span-Math.abs(l.y-.7)*.2;\n     if(rank>score){best={center:(l.r.left+r.r.right)/(2*w),span};score=rank}\n   }\n   return best;\n }\n const axis=playerAxis();\n return {verified:true,axis,edges:controls(axis),brand:rect(brand,8),wave:rect(wave,Math.max(18,h*.035)),wavePage:active,home:home,paused:!(window.__ft3&&window.__ft3.playing())};\n})();\n";
    private android.graphics.RectF musicTitleRect;
    private boolean musicTitleVerified;
    private long nextTitlePoll;
    private int titleGeneration;
    private void refreshMusicTitle(){
        if(!music||released||web==null)return;
        long now=android.os.SystemClock.uptimeMillis();
        if(now<nextTitlePoll)return;
        nextTitlePoll=now+450L;
        int generation=titleGeneration;
        float density=getResources().getDisplayMetrics().density;
        float px=Math.max(1,web.getWidth());
        // Keep a 1280 CSS-pixel minimum across the physical WebView. For wide
        // displays choose an aspect ratio close to the actual desktop page.
        int baseWidth=Math.max(1280,Math.round(px/Math.max(1f,density)));
        int vw=Math.round(baseWidth/.84f);
        String ratio=String.format(java.util.Locale.US,"%.5f",Math.max(.05f,px/(vw*density)));
        String js=MUSIC_TITLE_SCRIPT.replace("VIEWPORT_WIDTH",Integer.toString(vw)).replace("INITIAL_SCALE",ratio);
        web.evaluateJavascript(js,raw->{
            if(released||generation!=titleGeneration)return;
            boolean foundWave=false;
            try{
                JSONObject o=new JSONObject(raw);
                musicTitleVerified=o.optBoolean("verified");
                musicTitleRect=titleRect(o.optJSONObject("brand"));
                foundWave=o.optBoolean("wavePage");
                JSONObject edges=o.optJSONObject("edges");
                if(foundWave&&edges!=null){
                    updateWaveAxis((float)edges.optDouble("center",.75));
                    updateSpan((float)edges.optDouble("span",0));
                }else if(!foundWave){
                    updateWaveAxis(.75f);updateSpan(0);
                }else if(rowSpan==0)updateWaveAxis((float)o.optDouble("axis",0.0));
                musicHome=o.optBoolean("home");
            }catch(Exception e){musicHome=false;musicTitleVerified=false;musicTitleRect=null;}
            if(wavePage!=foundWave){
                wavePage=foundWave;
                if(musicViewport!=null)musicViewport.requestLayout();
            }
        });
    }
    private android.graphics.RectF titleRect(JSONObject o)throws org.json.JSONException{
        return o==null?null:new android.graphics.RectF((float)o.getDouble("left"),(float)o.getDouble("top"),
             (float)o.getDouble("right"),(float)o.getDouble("bottom"));
    }
    public boolean hitsSizeKey(float x,float y){
        return resizeButton!=null && resizeButton.isShown() &&
            x>=resizeButton.getX() && x<resizeButton.getX()+resizeButton.getWidth() &&
            y>=resizeButton.getY() && y<resizeButton.getY()+resizeButton.getHeight();
    }
    public void pressSizeKey(boolean down){
        if(resizeButton!=null)resizeButton.setPressed(down);
    }
    public boolean hitsMusicGrip(float x,float y) {
        if(!musicTitleVerified||web==null||!web.isShown()||inputTarget!=NONE)return false;
        int[] pos=new int[2];int[] origin=new int[2];
        web.getLocationOnScreen(pos);getLocationOnScreen(origin);
        float w=web.getWidth()*web.getScaleX(),h=web.getHeight()*web.getScaleY();
        if(w<=0||h<=0)return false;
        float xx=(x-(pos[0]-origin[0]))/w,yy=(y-(pos[1]-origin[1]))/h;
        if(musicTitleRect!=null)return musicTitleRect.contains(xx,yy);
        // Fallback limited to the brand slot in the upper left of the music site.
        return xx>=0&&xx<.18f&&yy>=0&&yy<.075f;
    }
    // Widget metadata still calls this; there is no native toolbar to update.
    public void showMusicPlaying(boolean playing) {}

    private final FrameLayout root;
    private final BelgeeKeyboard keyboard;
    private final LinearLayout.LayoutParams keyboardParams;
    private static final int NONE = 0, PAGE = 2;
    private int inputTarget = NONE;
    private int probeGeneration = 0;
    private boolean released = false;

    // Find the actual editable element (including open shadow roots and same-origin frames).
    private static final String ACTIVE_FIELD =
            "function field(){var d=document,e=d.activeElement;" +
            "for(var i=0;e&&i<12;i++){try{var n=e.shadowRoot&&e.shadowRoot.activeElement;" +
            "if(!n&&e.tagName==='IFRAME')n=e.contentDocument&&e.contentDocument.activeElement;" +
            "if(!n||n===e)break;e=n;}catch(x){break;}}" +
            "if(!e||e.disabled||e.readOnly)return null;" +
            "if(e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&" +
            "/^(text|search|url|tel|email|password|number)$/.test(e.type))||e.isContentEditable)return e;" +
            "return null;}";

    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private int dp(int value) {
        return Math.round(value *
                getResources().getDisplayMetrics().density);
    }

    public BrowserPanel(Context context, boolean youtube, Runnable onClose) {
        this(context, youtube, false, onClose, null);
    }

    public BrowserPanel(Context context, boolean youtube, boolean music,
                        Runnable onClose, Runnable onResize) {
        super(context);
        this.music = music;
        this.onClose = onClose;
        this.youtube = youtube;
        root = this;
        if(music){
            setOutlineProvider(new android.view.ViewOutlineProvider(){
                @Override public void getOutline(View view,android.graphics.Outline outline){
                    int w=view.getWidth(),h=view.getHeight();
                    if(w<=0||h<=0){outline.setEmpty();return;}
                    float radius=musicSeamRadius();
                    if(radius>0f){
                        // Push the two outer arcs beyond the clipped panel bounds.
                        int extra=(int)Math.ceil(radius);
                        outline.setRoundRect(dockLeft?-extra:0,0,dockLeft?w:w+extra,h,radius);
                    }
                    else outline.setRect(0,0,w,h);
                }
            });
            setClipToOutline(true);
        }
        root.setBackgroundColor(0xFF101419);

        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xFF101419);

        root.addView(layout, new FrameLayout.LayoutParams(
                -1, -1
        ));

        // Сам браузер
        web = new WebView(getContext());
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);
        web.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                ++probeGeneration;
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                scheduleFieldProbe();
            }
            return false;
        });

        WebSettings settings = web.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);

        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);

        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);

        settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        settings.setMediaPlaybackRequiresUserGesture(true);
        if (music) {
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
            settings.setBuiltInZoomControls(false);
            settings.setTextZoom(100);
            if(androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)){
                java.util.Set<String> origins=new java.util.HashSet<>();
                for(String country:new String[]{"ru","by","com","kz","uz"}) origins.add("https://music.yandex."+country);
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(web,MUSIC_SCRIPT,origins);
            }
            String ua = settings.getUserAgentString();
            java.util.regex.Matcher chrome = java.util.regex.Pattern.compile("Chrome/([0-9.]+)").matcher(ua);
            if (chrome.find()) settings.setUserAgentString(
                    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                    + chrome.group(1) + " Safari/537.36");
        }

        web.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view, WebResourceRequest request) {

                String scheme = request.getUrl().getScheme();

                return !"https".equalsIgnoreCase(scheme);
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                hideKeyboard(false);
                if(music){
                    titleGeneration++;musicHome=false;musicTitleVerified=false;musicTitleRect=null;wavePage=false;nextTitlePoll=0;
                    if(musicViewport!=null)musicViewport.requestLayout();
                    view.evaluateJavascript(MUSIC_SCRIPT,null);
                }
            }
            @Override public void onPageFinished(WebView view,String url){
                if(music&&!released){view.evaluateJavascript(MUSIC_SCRIPT,null);nextTitlePoll=0;refreshMusicTitle();}
            }

        });

        // Полноэкранный просмотр видео
        web.setWebChromeClient(new WebChromeClient() {

            @Override
            public void onShowCustomView(
                    View view, CustomViewCallback callback) {

                if (web == null || fullscreen != null) {
                    callback.onCustomViewHidden();
                    return;
                }

                hideKeyboard(true);
                fullscreen = view;
                fullscreenCallback = callback;

                // Keep the floating menu button above fullscreen content too.
                // The view is rendered inside the browser content area, never a separate display.
                web.setVisibility(View.GONE);
                layout.addView(view, new LinearLayout.LayoutParams(-1, 0, 1f));
            }

            @Override
            public void onHideCustomView() {
                closeFullscreen();
            }
        });

        if(music){
            musicViewport=new MusicViewport(getContext());
            web.setBackgroundColor(0xFF101014);
            musicViewport.addView(web,new FrameLayout.LayoutParams(-1,-1));
            layout.addView(musicViewport,new LinearLayout.LayoutParams(-1,0,1f));
        }else layout.addView(web,
                new LinearLayout.LayoutParams(-1, 0, 1f));

        keyboard = new BelgeeKeyboard(getContext(), new BelgeeKeyboard.Actions() {
            @Override public void insert(String value) { editInput(value, false); }
            @Override public void delete() { editInput("", true); }
            @Override public void search() { submitInput(); }
            @Override public void hide() { hideKeyboard(true); }
        });
        keyboardParams = new LinearLayout.LayoutParams(-1, dp(320));
        layout.addView(keyboard, keyboardParams);
        keyboard.setVisibility(View.GONE);
        // Overlay: the website fills the entire panel, without reserving a toolbar row.
        // The two positions correspond to the free spaces in the user's screenshots.
        menuButton = new TextView(getContext());
        menuButton.setText(music ? "BY" : "×");
        menuButton.setTextSize(music ? 20 : 35);
        menuButton.setTypeface(Typeface.DEFAULT_BOLD);
        menuButton.setTextColor(Color.WHITE);
        menuButton.setGravity(Gravity.CENTER);
        menuButton.setIncludeFontPadding(false);
        menuButton.setContentDescription("Вернуться в меню BelgeeBY");
        menuButton.setFocusable(false);
        StateListDrawable menuBackground = new StateListDrawable();
        menuBackground.addState(new int[]{android.R.attr.state_pressed}, menuShape(0xFF4B637A));
        menuBackground.addState(new int[]{}, menuShape(0xED242A32));
        menuButton.setBackground(music ? menuShape(0xFFE53935) : menuBackground);
        menuButton.setOnClickListener(v -> this.onClose.run());
        FrameLayout.LayoutParams menuParams = new FrameLayout.LayoutParams(dp(70), dp(40),
                Gravity.BOTTOM | Gravity.LEFT);
        menuParams.bottomMargin = dp(4);
        if(!music)root.addView(menuButton, menuParams);

        backButton = new TextView(getContext());
        backButton.setText("❮");
        backButton.setTextSize(21);
        backButton.setTypeface(Typeface.DEFAULT_BOLD);
        backButton.setTextColor(Color.WHITE);
        backButton.setGravity(Gravity.CENTER);
        backButton.setIncludeFontPadding(false);
        backButton.setContentDescription("Предыдущая страница");
        backButton.setFocusable(false);
        StateListDrawable backBackground = new StateListDrawable();
        backBackground.addState(new int[]{android.R.attr.state_pressed}, menuShape(0xFF4B637A));
        backBackground.addState(new int[]{}, menuShape(0xED242A32));
        backButton.setBackground(backBackground);
        backButton.setOnClickListener(v -> {
            if (released) return;
            if (inputTarget != NONE) hideKeyboard(true);
            goBack();
        });
        FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(dp(70), dp(40), Gravity.BOTTOM | Gravity.LEFT);
        backParams.bottomMargin = dp(4);
        if(!music)root.addView(backButton, backParams);
        if(music && onResize!=null){
            resizeButton=new MusicSizeButton(getContext());
            resizeButton.setOnClickListener(v->{if(!released)onResize.run();});
            FrameLayout.LayoutParams sizeParams=new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.RIGHT|Gravity.BOTTOM);
            sizeParams.rightMargin=dp(8);sizeParams.bottomMargin=dp(8);
            root.addView(resizeButton,sizeParams);
        }
        web.loadUrl(music ? "https://music.yandex.ru/" : youtube ? YOUTUBE : GOOGLE);
    }

    public void setMusicExpanded(boolean expanded) {
        musicExpanded=expanded;
        if(music)invalidateOutline();
        if(resizeButton!=null)resizeButton.setExpanded(expanded);
        if(musicViewport!=null)musicViewport.requestLayout();
        nextTitlePoll=0;
        refreshMusicTitle();
    }

    public void minimizeMusic() {
        hideKeyboard(true);
        closeFullscreen();
    }

    private static final String MUSIC_READING = "(function(){\n if(window!==top||!/^https:\\/\\/music\\.yandex\\.(ru|by|com|kz|uz)$/.test(location.origin))return null;\n const clean=s=>String(s||'').replace(/\\s+/g,' ').trim().slice(0,200);\n const valid=s=>s&&!/^(яндекс[ .]*музыка|yandex music|моя волна|my wave|музыка)$/i.test(s);\n let m={},state='none',title='',artist='',artwork='',album='';\n try{\n   const ms=navigator.mediaSession;\n   if(ms){m=ms.metadata||{};state=ms.playbackState||'none'}\n   if(window.__ft3)state=window.__ft3.playing()?'playing':'paused';\n   else if(document.querySelector('audio,video')&&state==='none')state=Array.from(document.querySelectorAll('audio,video')).some(e=>!e.paused&&!e.ended)?'playing':'paused';\n }catch(e){}\n function src(value){\n   if(!value)return '';\n   if(/^data:image\\/(jpeg|png|webp);base64,/i.test(value))return value.length<=100000?value:'';\n   try{\n     const u=new URL(value.replace(/%%/g,'300x300'),location.href);\n     if(u.protocol==='http:')u.protocol='https:';\n     if(u.protocol==='https:'&&u.href.length<=2048&&/^(avatars(\\.mds)?\\.yandex\\.net|avatars\\.dzeninfra\\.ru|([a-z0-9-]+\\.)*music\\.yandex\\.(net|ru|by|com|kz|uz))$/.test(u.hostname))return u.href;\n   }catch(e){}\n   return '';\n }\n title=clean(m.title);if(!valid(title))title='';\n artist=clean(m.artist);album=clean(m.album);\n for(const a of Array.from(m.artwork||[]).reverse()){artwork=src(a.src);if(artwork)break}\n if(!title||!artwork||!artist){\n   const text=e=>clean(e&&(e.innerText||e.textContent||e.title));\n   const pageTitle=clean(document.title).replace(/\\s*[-—–|·]\\s*(Яндекс[ .]*Музыка|Yandex Music).*$/i,'').replace(/^[▶►♫♪ ]+/,'');\n   const pair=s=>s.split(/\\s+[—–-]\\s+/);\n   const area='footer,[class*=\"PlayerBar\" i],[class*=\"PlayerDesktop\" i],[class*=\"PlayerMobile\" i],[class*=\"Player_root\" i],[class*=\"VibeBlock\" i],[class*=\"VibePlayer\" i],[class*=\"VibeTrack\" i],[class*=\"NowPlaying\" i],[data-test-id*=\"PLAYER\" i],[data-testid*=\"player\" i]';\n   const tracks='a[href*=\"/track/\"],[class*=\"trackTitle\" i],[class*=\"trackName\" i],[data-test-id*=\"track-title\" i],[class*=\"Meta_title\" i],[class*=\"Vibe\"][class*=\"track\" i]';\n   let best=-1,dt='',da='',du='';\n   function inspect(box,anchor,base){\n     const track=anchor||box.querySelector(tracks);\n     let name=text(track);\n     let singer=clean(Array.from(box.querySelectorAll('a[href*=\"/artist/\"]')).map(text).filter(Boolean).slice(0,3).join(', '))||text(box.querySelector('[class*=\"artist\" i],[data-test-id*=\"artist\" i]'));\n     let img=box.querySelector('img[src*=\"get-music-content\"],img[src*=\"get-music-user\"],[class*=\"cover\" i] img,img[class*=\"cover\" i]')||box.querySelector('img');\n     let url=img?src(img.currentSrc)||src(img.src):'';\n     if(!name&&img&&/\\s[—–-]\\s/.test(img.alt))name=clean(img.alt);\n     if(!name&&box.querySelector('button,[role=button]')){\n       const line=Array.from(box.querySelectorAll('span,div,p')).find(e=>e.childElementCount===0&&/\\s[—–-]\\s/.test(text(e))&&text(e).length<140);\n       name=text(line);\n     }\n     if(pair(name).length===2&&!singer)[singer,name]=pair(name);\n     if(!valid(name))name='';\n     if(!name&&!url)return;\n     const r=box.getBoundingClientRect();\n     const score=base+(r.width&&r.height?2:0)+(name?6:0)+(singer?2:0)+(url?4:0)+(name&&pageTitle.includes(name)?6:0)+(title&&name===title?15:0);\n     if(score>best){best=score;dt=name;da=singer;du=url}\n   }\n   for(const box of document.querySelectorAll(area)){\n     if(box.querySelectorAll('a[href*=\"/track/\"]').length>4)continue;\n     inspect(box,null,2);\n   }\n   if(!dt||!du){\n     for(const a of document.querySelectorAll('a[href*=\"/track/\"]')){\n       if(!text(a)||(!a.closest(area)&&!pageTitle.includes(text(a))&&title!==text(a)))continue;\n       let p=a.parentElement;\n       for(let i=0;p&&i<6;i++,p=p.parentElement){\n         if(p.querySelectorAll('a[href*=\"/track/\"]').length>3)break;\n         if(p.querySelector('img')){inspect(p,a,4);break}\n       }\n     }\n   }\n   if(!title||!dt||dt===title){\n     title=title||dt;artist=artist||da;artwork=artwork||du;\n   }\n   if(!title&&valid(pageTitle)&&(state==='playing'||artwork||pair(pageTitle).length===2)){\n     title=pageTitle;\n     if(pair(pageTitle).length===2){const [left,right]=pair(pageTitle);artist=artist||left;title=artist===right?left:right}\n   }\n }\n return {title,artist,album,artwork,state};\n})()\n";
    public void readMusicMetadata(android.webkit.ValueCallback<String> callback) {
        if (!music || released || web == null) { callback.onReceiveValue("null"); return; }
        if (isShown()) refreshMusicTitle();
        web.evaluateJavascript(MUSIC_READING, callback);
    }

    public void controlMusic(String command, android.webkit.ValueCallback<String> callback) {
        if(!music||released||web==null||command==null||!command.matches("PREVIOUS|NEXT|TOGGLE|UP|DOWN")){
            callback.onReceiveValue("false");return;
        }
        web.evaluateJavascript("(function(){try{return !!(window.__ft3 && window.__ft3.command("+JSONObject.quote(command)+"));}catch(e){return false}})()",callback);
    }

    private GradientDrawable menuShape(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setCornerRadius(dp(18));
        return shape;
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if(music)invalidateOutline();
        if (!music && menuButton != null && w > 0) {
            float edge = Math.max(0, Math.min(w * 0.005f, (w - 2f * dp(70)) / 2f));
            menuButton.setTranslationX(Math.max(0, w - dp(70) - edge));
            if (backButton != null) {
                backButton.setTranslationX(edge);
            }
        }
        if (keyboard != null && inputTarget != NONE && h > 0) {
            int size = Math.round(h * 0.53f);
            if (keyboardParams.height != size) {
                keyboardParams.height = size;
                keyboard.setLayoutParams(keyboardParams);
            }
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Keep browser navigation above the keyboard while it is visible.
        if (!music && menuButton != null && backButton != null) {
            float offset = keyboard != null && keyboard.getVisibility() == View.VISIBLE
                    ? -keyboard.getHeight() : 0f;
            menuButton.setTranslationY(offset);
            backButton.setTranslationY(offset);
        }
        if(resizeButton!=null){
            resizeButton.setTranslationY(keyboard!=null&&keyboard.getVisibility()==View.VISIBLE?-keyboard.getHeight():0f);
        }
    }

    private void hideSystemIme() {
        android.view.inputmethod.InputMethodManager imm =
                (android.view.inputmethod.InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && getWindowToken() != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    private void showKeyboard(int target) {
        if (released || keyboard == null || fullscreen != null) return;
        boolean changed = inputTarget != target || keyboard.getVisibility() != View.VISIBLE;
        inputTarget = target;
        if (changed) {
            keyboardParams.height = getHeight() > 0 ? Math.round(getHeight() * 0.53f) : dp(320);
            keyboard.setLayoutParams(keyboardParams);
            keyboard.setVisibility(View.VISIBLE);
            android.util.Log.d("BelgeeKeyboard", "show target=page");
            if (target == PAGE) postDelayed(() -> {
                if (!released && inputTarget == PAGE && web != null) {
                    web.evaluateJavascript("(function(){" + ACTIVE_FIELD +
                            "var e=field();if(e)e.scrollIntoView({block:'nearest',inline:'nearest'});})()", null);
                }
            }, 120);
        }
        hideSystemIme();
    }

    private void hideKeyboard(boolean blur) {
        ++probeGeneration;
        int previous = inputTarget;
        inputTarget = NONE;
        if (keyboard != null) {
            keyboard.closeLanguages();
            keyboard.setVisibility(View.GONE);
        }
        if (blur && previous == PAGE && web != null) {
            web.evaluateJavascript("(function(){" + ACTIVE_FIELD + "var e=field();if(e)e.blur();})()", null);
        }
        hideSystemIme();
        if (previous != NONE) android.util.Log.d("BelgeeKeyboard", "hide");
    }

    // QDLink injects touch into this panel. Check DOM focus after WebView handles the tap.
    // Delayed checks also cover the YouTube search button which opens an input asynchronously.
    private void scheduleFieldProbe() {
        final int generation = ++probeGeneration;
        for (long delay : new long[]{80, 260, 650, 1250}) {
            postDelayed(() -> {
                if (released || web == null || fullscreen != null || generation != probeGeneration) return;
                web.evaluateJavascript("(function(){" + ACTIVE_FIELD + "return !!field();})()", result -> {
                    if (released || generation != probeGeneration) return;
                    if ("true".equals(result)) showKeyboard(PAGE);
                    else if (delay == 1250 && inputTarget != NONE) hideKeyboard(false);
                });
            }, delay);
        }
    }

    private void editInput(String value, boolean delete) {
        if (released || web == null) return;
        if (inputTarget != PAGE) return;
        // Native value setter + input event keep controlled website fields in sync.
        String js = "(function(){" + ACTIVE_FIELD + "var e=field();if(!e)return;" +
                "var val=" + JSONObject.quote(value) + ",del=" + delete + ";" +
                "var doc=e.ownerDocument,w=doc.defaultView;" +
                "if(e.isContentEditable){doc.execCommand(del?'delete':'insertText',false,del?null:val);return;}" +
                "var old=e.value,a=e.selectionStart,b=e.selectionEnd;" +
                "if(a==null||b==null)a=b=old.length;" +
                "if(del&&a===b&&a>0)a-=Array.from(old.slice(0,a)).pop().length;" +
                "var next=old.slice(0,a)+(del?'':val)+old.slice(b);" +
                "var setter=Object.getOwnPropertyDescriptor(e.tagName==='TEXTAREA'?w.HTMLTextAreaElement.prototype:w.HTMLInputElement.prototype,'value').set;" +
                "setter.call(e,next);try{e.setSelectionRange(a+(del?0:val.length),a+(del?0:val.length));}catch(x){}" +
                "e.dispatchEvent(new w.InputEvent('input',{bubbles:true,composed:true,inputType:del?'deleteContentBackward':'insertText',data:del?null:val}));})()";
        web.evaluateJavascript(js, null);
    }

    private void submitInput() {
        if (released || web == null) return;
        if (inputTarget != PAGE) { hideKeyboard(true); return; }
        // Send Enter for normal page forms. Use dedicated search URLs for recognized Google/YouTube search fields.
        // No JavaScript bridge or arbitrary Java access is exposed to websites.
        String js = "(function(){" + ACTIVE_FIELD + "var e=field();if(!e)return;" +
                "var d=e.ownerDocument,w=d.defaultView,h=w.location.hostname.toLowerCase(),q=(e.value||'').trim();" +
                "var meta=[e.name,e.id,e.type,e.placeholder,e.getAttribute('aria-label')].join(' ').toLowerCase();" +
                "var search=e.type==='search'||/search|query|поиск/.test(meta);" +
                "if(q&&(h==='youtube.com'||h.endsWith('.youtube.com'))&&(search||e.name==='search_query')){" +
                "e.blur();w.location.assign('https://www.youtube.com/results?search_query='+encodeURIComponent(q));return;}" +
                "if(q&&(h==='google.com'||h.endsWith('.google.com')||/^(www\\.)?google\\.[a-z]{2,3}(\\.[a-z]{2})?$/.test(h))&&e.name==='q'){" +
                "e.blur();w.location.assign('https://www.google.com/search?q='+encodeURIComponent(q));return;}" +
                "var ev=new w.KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true});" +
                "var proceed=e.dispatchEvent(ev);e.dispatchEvent(new w.KeyboardEvent('keyup',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));" +
                "if(proceed&&e.form){if(e.form.requestSubmit)e.form.requestSubmit();else e.form.submit();}e.blur();})()";
        web.evaluateJavascript(js, null);
        hideKeyboard(false);
    }

    private void closeFullscreen() {

        if (fullscreen == null) return;

        if (fullscreen.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) fullscreen.getParent()).removeView(fullscreen);
        }
        fullscreen = null;

        if (web != null) web.setVisibility(View.VISIBLE);

        if (fullscreenCallback != null) {
            WebChromeClient.CustomViewCallback callback = fullscreenCallback;
            fullscreenCallback = null;
            callback.onCustomViewHidden();
        }
    }

    public boolean goBack() {
        if (inputTarget != NONE) { hideKeyboard(true); return true; }
        if (fullscreen != null) {
            closeFullscreen();
            return true;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return false;
    }

    public void pause() {
        hideKeyboard(true);
        closeFullscreen();
        if (web != null) {
            web.evaluateJavascript(
                    "document.querySelectorAll('video,audio').forEach(e => e.pause());", null);
            web.onPause();
        }
    }

    public void resume() {
        if (web != null) web.onResume();
    }

    /** Must be called whenever the panel is removed, or access is revoked. */
    public void release() {
        hideKeyboard(true);
        released = true;
        closeFullscreen();
        if (web != null) {
            web.stopLoading();
            web.onPause();
            if (web.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) web.getParent()).removeView(web);
            }
            web.destroy();
            web = null;
        }
        removeAllViews();
    }
}
