package dev.jellyfinauto.app

// Injected scripts for Jellyfin Web (10.8 / 10.9 / 10.10+).
// Uses the `jfa` JS bridge on the car WebView and `remote` on the phone WebView.

private const val MEDIA_FINDER =
    "function __jfaEl(){" +
        "const list=Array.from(document.querySelectorAll('.htmlvideoplayer video,video,.htmlaudioplayer audio,audio'));" +
        "return list.find(e=>!e.paused&&(e.currentSrc||e.src))" +
        "||list.find(e=>e.tagName==='VIDEO'&&(e.currentSrc||e.src)&&e.offsetParent!==null)" +
        "||list.find(e=>e.currentSrc||e.src)||null}"

internal const val JS_PLAY =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e){e.play().catch(()=>{})}else{" +
        "const b=document.querySelector('.btnPlayPause,.btnPlay');b&&b.click()}})()"

internal const val JS_PAUSE =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e){e.pause()}else{" +
        "const b=document.querySelector('.btnPlayPause');b&&b.click()}})()"

internal const val JS_TOGGLE =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e){e.paused?e.play().catch(()=>{}):e.pause()}else{" +
        "const b=document.querySelector('.btnPlayPause');b&&b.click()}})()"

internal const val JS_NEXT =
    "(()=>{const b=document.querySelector('.btnNextTrack:not(.hide):not([disabled])');" +
        "if(b)b.click();else{const n=document.querySelector('.btnNextChapter:not(.hide)');n&&n.click()}})()"

internal const val JS_PREVIOUS =
    "(()=>{const b=document.querySelector('.btnPreviousTrack:not(.hide):not([disabled])');" +
        "if(b)b.click();else{${MEDIA_FINDER};const e=__jfaEl();if(e)e.currentTime=0}})()"

internal const val JS_RESTART =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e)e.currentTime=0})()"

internal fun jsSeekTo(seconds: Double): String =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e&&isFinite(e.duration))e.currentTime=Math.max(0,Math.min(e.duration,$seconds))})()"

internal fun jsSeekBy(deltaSeconds: Int): String =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(e&&isFinite(e.duration))e.currentTime=Math.max(0,Math.min(e.duration,e.currentTime+($deltaSeconds)))})()"

// Applies saved aspect ratio (`object-fit`) and playback speed to active Jellyfin media elements.
internal const val JS_APPLY_PLAYBACK =
    "(()=>{try{const a=jfa.aspect();document.documentElement.dataset.jfaAspect=a;" +
        "let st=document.getElementById('__jfaStyle');if(!st){st=document.createElement('style');st.id='__jfaStyle';document.head.appendChild(st)}" +
        "st.textContent='html[data-jfa-aspect=\"contain\"] video{object-fit:contain!important}'+" +
        "'html[data-jfa-aspect=\"cover\"] video{object-fit:cover!important}'+" +
        "'html[data-jfa-aspect=\"fill\"] video{object-fit:fill!important}'+" +
        "'html.jfa-strips .videoOsdBottom{padding-bottom:8px!important}'}" +
        "catch(_){}" +
        "${MEDIA_FINDER};const e=__jfaEl();if(e){const s=+jfa.speed();if(s>0&&Math.abs(e.playbackRate-s)>0.01)e.playbackRate=s}})()"

// Player bounding rect, progress bar rect, duration and currentTime (in CSS px) for car gestures.
internal const val JS_GEOMETRY =
    "(()=>{${MEDIA_FINDER};const e=__jfaEl();if(!e||e.tagName!=='VIDEO')return JSON.stringify({});" +
        "const pr=e.getBoundingClientRect();" +
        "const bar=document.querySelector('.osdPositionSlider,.mdl-slider-container .mdl-slider,input[type=range].osdPositionSlider');" +
        "const br=bar&&bar.offsetParent!==null?bar.getBoundingClientRect():null;" +
        "const vis=br&&br.width>20&&br.height>0;" +
        "return JSON.stringify({" +
        "p:[pr.left,pr.top,pr.right,pr.bottom]," +
        "b:vis?[br.left,br.top-16,br.right,br.bottom+16]:null," +
        "d:isFinite(e.duration)?e.duration:0," +
        "t:isFinite(e.currentTime)?e.currentTime:0" +
        "})})()"

// Car WebView script:
// - Syncs Jellyfin Web localStorage credentials to native SharedPreferences
// - Overrides document.hidden / visibilityState for background playback
// - Reports play/pause, active media, time/duration/rate, metadata, prev/next, ended state
// - Applies saved aspect ratio & playback speed when new media starts
// - Auto-clicks Play when opened with `&jfa_play=1` (from phone remote, voice search, or car media list)
internal const val PAGE_JS =
    "(()=>{if(window.__jfa)return;window.__jfa=1;" +
        "const P=Document.prototype,H=Object.getOwnPropertyDescriptor(P,'hidden').get," +
        "V=Object.getOwnPropertyDescriptor(P,'visibilityState').get;" +
        "Object.defineProperty(document,'hidden',{get(){return jfa.flag('background')?false:H.call(this)}});" +
        "Object.defineProperty(document,'visibilityState',{get(){return jfa.flag('background')?'visible':V.call(this)}});" +
        "window.addEventListener('visibilitychange',e=>{if(jfa.flag('background'))e.stopImmediatePropagation()},true);" +
        MEDIA_FINDER +
        "let lastCreds='';" +
        "const syncCreds=()=>{try{const c=localStorage.getItem('jellyfin_credentials')||'';" +
        "if(c&&c!==lastCreds){lastCreds=c;jfa.saveCredentials(c)}}catch(_){}};" +
        "const currentId=()=>{const h=location.hash||'';" +
        "const m=h.match(/[?&]id=([0-9a-fA-F-]{32,36})/);return m?m[1]:''};" +
        "const reportMeta=(el)=>{const ms=navigator.mediaSession&&navigator.mediaSession.metadata;" +
        "const docT=(document.title||'').replace(/\\s*[-|]\\s*Jellyfin$/i,'').trim();" +
        "const osdT=(document.querySelector('.videoOsd-title,.nowPlayingBarText .nowPlayingBarText-title,.pageTitle')?.textContent||'').trim();" +
        "const title=(ms&&ms.title)||osdT||(docT&&docT.toLowerCase()!=='jellyfin'?docT:'');" +
        "if(!title)return;" +
        "const artist=(ms&&ms.artist)||(document.querySelector('.videoOsd-subtitle,.nowPlayingBarText .nowPlayingBarText-subtitle')?.textContent||'').trim();" +
        "const art=(ms&&ms.artwork&&ms.artwork.length)?ms.artwork[ms.artwork.length-1].src:'';" +
        "jfa.meta(title,artist,art)};" +
        "const applyOnce=new WeakSet();" +
        "let lastSpeedFor='';" +
        "const poll=()=>{" +
        "syncCreds();" +
        "const el=__jfaEl();" +
        "const active=!!el;" +
        "const isVideo=!!el&&el.tagName==='VIDEO';" +
        "const playing=active&&!el.paused&&!el.ended;" +
        "const id=currentId()||(el&&(el.currentSrc||'').match(/\\/Videos\\/([0-9a-fA-F-]{32,36})/i)?.[1])||'';" +
        "jfa.mediaActive(active,isVideo,id);" +
        "jfa.playing(playing);" +
        "const prev=!!document.querySelector('.btnPreviousTrack:not(.hide):not([disabled])');" +
        "const next=!!document.querySelector('.btnNextTrack:not(.hide):not([disabled])');" +
        "jfa.neighbors(prev,next);" +
        "if(active){" +
        "const src=el.currentSrc||el.src||'';" +
        "if(src&&src!==lastSpeedFor){lastSpeedFor=src;const s=+jfa.speed();if(s>0)el.playbackRate=s}" +
        "if(!applyOnce.has(el)){applyOnce.add(el);el.addEventListener('play',()=>{jfa.playing(true);reportMeta(el)});" +
        "el.addEventListener('pause',()=>jfa.playing(false));" +
        "el.addEventListener('ended',()=>jfa.ended(true,id));}" +
        "jfa.time(id,Math.floor(el.currentTime||0),Math.floor(isFinite(el.duration)?el.duration:0),el.playbackRate||1);" +
        "jfa.ended(!!el.ended,id);" +
        "reportMeta(el);" +
        "}else{jfa.ended(false,'')}}" +
        // Auto-play support when navigated with `jfa_play=1`
        "let autoPlayDone='';" +
        "const checkAutoPlay=()=>{const h=location.hash||'';" +
        "if(!h.includes('${AUTOPLAY_PARAM}'))return;" +
        "const id=currentId();if(!id||autoPlayDone===id)return;" +
        "const btn=document.querySelector('.detailButtons .btnPlay,.btnPlay:not(.hide),.btnResume:not(.hide)');" +
        "if(btn&&btn.offsetParent!==null){autoPlayDone=id;btn.click();}};" +
        "syncCreds();" +
        JS_APPLY_PLAYBACK + ";" +
        "setInterval(()=>{poll();checkAutoPlay()},500);" +
        "setInterval(()=>{" + JS_APPLY_PLAYBACK + "},2000);" +
        "poll();checkAutoPlay();" +
        "})()"

// Phone WebView script:
// - Syncs Jellyfin Web localStorage credentials to native SharedPreferences
// - Intercepts Play / Resume button taps and sends the item to the car remote instead of playing on the phone
// - Pauses any <video>/<audio> that starts playing directly on the phone
internal const val PHONE_JS =
    "(()=>{if(window.__jfaPhone)return;window.__jfaPhone=1;" +
        "let lastCreds='';" +
        "const syncCreds=()=>{try{const c=localStorage.getItem('jellyfin_credentials')||'';" +
        "if(c&&c!==lastCreds){lastCreds=c;remote.saveCredentials(c)}}catch(_){}};" +
        "const findItemId=(el)=>{" +
        "const card=el.closest&&el.closest('[data-id]');" +
        "if(card&&card.dataset.id)return card.dataset.id;" +
        "const m=(location.hash||'').match(/[?&]id=([0-9a-fA-F-]{32,36})/);return m?m[1]:''};" +
        "document.addEventListener('click',e=>{" +
        "const btn=e.target.closest&&e.target.closest('.btnPlay,.btnResume,[data-action=\"play\"],[data-action=\"resume\"]');" +
        "if(!btn)return;" +
        "const id=findItemId(btn);" +
        "if(id&&remote.cast(id)){e.preventDefault();e.stopPropagation();e.stopImmediatePropagation()}},true);" +
        "document.addEventListener('play',e=>{" +
        "const t=e.target;if(t&&(t.tagName==='VIDEO'||t.tagName==='AUDIO')){t.pause();" +
        "const id=findItemId(t);if(id)remote.cast(id)}},true);" +
        "syncCreds();setInterval(syncCreds,2000);" +
        "})()"
