package com.music.bitchord.playback.cast

object TvKaraokeWebPage {
    val HTML: String = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<title>Sentinel TV Karaoke</title>
<style>
:root{
  --c0:#5c3dff;
  --c1:#1e2a78;
  --c2:#3b185f;
  --c3:#0d1326;
  --accent:#ffffff;
}
*{box-sizing:border-box;margin:0;padding:0;-webkit-font-smoothing:antialiased}
html,body{
  width:100%;height:100%;overflow:hidden;
  background:#06060a;color:#fff;
  font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","Helvetica Neue",Arial,sans-serif;
  user-select:none;
}
body.is-fs{cursor:none}
#ambient{
  position:fixed;inset:0;overflow:hidden;z-index:0;background:#07070c;
}
.orb{
  position:absolute;width:95vw;height:95vw;border-radius:50%;
  will-change:transform,background;pointer-events:none;
  transition:background 1.2s ease;
}
#orb0{
  top:-32vw;left:-20vw;
  background:radial-gradient(closest-side,var(--c0),rgba(0,0,0,0));
  opacity:.72;animation:drift0 26s ease-in-out infinite alternate;
}
#orb1{
  bottom:-36vw;right:-16vw;
  background:radial-gradient(closest-side,var(--c1),rgba(0,0,0,0));
  opacity:.68;animation:drift1 31s ease-in-out infinite alternate;
}
#orb2{
  top:10vh;left:28vw;width:78vw;height:78vw;
  background:radial-gradient(closest-side,var(--c2),rgba(0,0,0,0));
  opacity:.52;animation:drift2 22s ease-in-out infinite alternate;
}
#orb3{
  bottom:8vh;left:-14vw;width:70vw;height:70vw;
  background:radial-gradient(closest-side,var(--c3),rgba(0,0,0,0));
  opacity:.56;animation:drift3 29s ease-in-out infinite alternate;
}
@keyframes drift0{
  0%{transform:translate3d(0,0,0) scale(1)}
  50%{transform:translate3d(10vw,6vh,0) scale(1.12)}
  100%{transform:translate3d(4vw,12vh,0) scale(.96)}
}
@keyframes drift1{
  0%{transform:translate3d(0,0,0) scale(1.04)}
  50%{transform:translate3d(-12vw,-8vh,0) scale(.94)}
  100%{transform:translate3d(-5vw,-14vh,0) scale(1.1)}
}
@keyframes drift2{
  0%{transform:translate3d(0,0,0) scale(1)}
  50%{transform:translate3d(-8vw,10vh,0) scale(1.14)}
  100%{transform:translate3d(8vw,-6vh,0) scale(.92)}
}
@keyframes drift3{
  0%{transform:translate3d(0,0,0) scale(1.06)}
  50%{transform:translate3d(12vw,-10vh,0) scale(.95)}
  100%{transform:translate3d(6vw,4vh,0) scale(1.08)}
}
#scrim{
  position:fixed;inset:0;z-index:1;pointer-events:none;
  background:
    radial-gradient(circle at 24% 50%,rgba(0,0,0,.18),rgba(0,0,0,.62) 72%),
    linear-gradient(180deg,rgba(4,4,8,.34),rgba(4,4,8,.16) 45%,rgba(4,4,8,.46));
}
#stage{
  position:relative;z-index:2;
  width:100vw;height:100vh;
  display:flex;align-items:center;
  padding:5.5vh 5.2vw;gap:5.2vw;
}
#art-col{
  flex:0 0 38vw;max-width:520px;
  display:flex;flex-direction:column;align-items:center;justify-content:center;
  position:relative;
}
#art-halo{
  position:absolute;inset:-18%;border-radius:50%;z-index:0;pointer-events:none;
  background:radial-gradient(closest-side,var(--c0),rgba(0,0,0,0));
  opacity:.42;transition:background 1.2s ease,opacity .8s ease;
}
#art-frame{
  position:relative;z-index:1;
  width:100%;aspect-ratio:1/1;border-radius:26px;overflow:hidden;
  background:rgba(255,255,255,.06);
  box-shadow:0 30px 90px rgba(0,0,0,.62),0 0 0 1px rgba(255,255,255,.12);
  transform:scale(1);transition:transform .8s cubic-bezier(.16,1,.3,1);
}
body.is-paused #art-frame{transform:scale(.95)}
#art-img,#canvas-video{
  position:absolute;inset:0;width:100%;height:100%;object-fit:cover;display:block;
}
#art-img{opacity:0;transition:opacity .7s ease}
#art-img.loaded{opacity:1}
#canvas-video{opacity:0;transition:opacity .9s ease}
#canvas-video.ready{opacity:1}
#info-col{
  flex:1 1 auto;min-width:0;height:88vh;
  display:flex;flex-direction:column;justify-content:space-between;
}
#meta{padding-top:1vh}
#title{
  font-size:clamp(28px,3.6vw,58px);font-weight:800;letter-spacing:-.025em;
  line-height:1.1;color:#fff;
  white-space:nowrap;overflow:hidden;text-overflow:ellipsis;
  text-shadow:0 4px 24px rgba(0,0,0,.38);
}
#artist{
  margin-top:.8vh;
  font-size:clamp(18px,2vw,31px);font-weight:600;letter-spacing:-.01em;
  color:rgba(255,255,255,.72);
  white-space:nowrap;overflow:hidden;text-overflow:ellipsis;
}
#lyrics-viewport{
  position:relative;flex:1 1 auto;min-height:0;overflow:hidden;
  margin:2.8vh 0;
  -webkit-mask-image:linear-gradient(180deg,transparent 0%,#000 18%,#000 82%,transparent 100%);
  mask-image:linear-gradient(180deg,transparent 0%,#000 18%,#000 82%,transparent 100%);
}
#lyrics-track{
  position:relative;width:100%;
  will-change:transform;
  transform:translate3d(0,0,0);
  transition:transform .62s cubic-bezier(.16,1,.3,1);
}
.line{
  padding:1.5vh 0;
  font-size:clamp(26px,3.05vw,50px);font-weight:750;line-height:1.24;letter-spacing:-.02em;
  color:rgba(255,255,255,.32);
  transform-origin:left center;
  transform:scale(.95);
  opacity:.46;
  transition:opacity .48s ease,transform .56s cubic-bezier(.16,1,.3,1),color .4s ease,text-shadow .5s ease;
}
.line.align-end{text-align:right;transform-origin:right center}
.line.near{opacity:.68;color:rgba(255,255,255,.52)}
.line.past{opacity:.24;color:rgba(255,255,255,.36)}
.line.active{
  opacity:1;transform:scale(1.015);
  color:#fff;
  text-shadow:0 0 28px rgba(255,255,255,.34),0 4px 20px rgba(0,0,0,.3);
}
.line.word-line{color:rgba(255,255,255,.34)}
.line.word-line.active{text-shadow:none}
.w{
  display:inline;
  color:transparent;
  -webkit-background-clip:text;
  background-clip:text;
  background-image:linear-gradient(90deg,#ffffff 0%,#ffffff var(--p,0%),rgba(255,255,255,.34) calc(var(--p,0%) + 6%),rgba(255,255,255,.34) 100%);
  will-change:background-image;
}
.line.active .w.lit{
  filter:drop-shadow(0 0 12px rgba(255,255,255,.32));
}
.line.past .w{
  background-image:none;color:rgba(255,255,255,.42);
}
.bg-line{
  display:block;margin-top:.6vh;
  font-size:.58em;font-weight:600;
  color:rgba(255,255,255,.48);
}
.line.gap{
  display:flex;align-items:center;gap:12px;height:6vh;padding:1vh 0;
}
.dot{
  width:12px;height:12px;border-radius:50%;background:rgba(255,255,255,.55);
  opacity:.35;transform:scale(.85);
}
.line.gap.active .dot{
  opacity:1;background:#fff;
  animation:pulse 1.5s ease-in-out infinite;
}
.line.gap.active .dot:nth-child(2){animation-delay:.22s}
.line.gap.active .dot:nth-child(3){animation-delay:.44s}
@keyframes pulse{
  0%,100%{transform:scale(.85);opacity:.45}
  50%{transform:scale(1.22);opacity:1}
}
#no-lyrics{
  position:absolute;inset:0;display:flex;align-items:center;
  font-size:clamp(20px,2.1vw,32px);font-weight:600;color:rgba(255,255,255,.42);
  letter-spacing:.01em;
}
#progress-wrap{
  padding-bottom:1.2vh;
}
#bar-track{
  width:100%;height:6px;border-radius:999px;overflow:hidden;
  background:rgba(255,255,255,.18);
}
#bar-fill{
  width:100%;height:100%;border-radius:999px;
  background:rgba(255,255,255,.94);
  transform-origin:left center;
  transform:scaleX(0);
  will-change:transform;
  box-shadow:0 0 18px rgba(255,255,255,.45);
}
#time-row{
  margin-top:1.1vh;
  display:flex;justify-content:space-between;align-items:center;
  font-size:clamp(14px,1.35vw,21px);font-weight:600;
  color:rgba(255,255,255,.58);
  font-variant-numeric:tabular-nums;
}
#start-overlay{
  position:fixed;inset:0;z-index:20;
  display:flex;align-items:center;justify-content:center;
  background:rgba(6,6,10,.72);
  transition:opacity .45s ease;
}
#start-overlay.hidden{opacity:0;pointer-events:none}
#start-card{
  padding:42px 52px;border-radius:28px;text-align:center;
  background:rgba(20,20,28,.86);
  border:1px solid rgba(255,255,255,.14);
  box-shadow:0 28px 80px rgba(0,0,0,.6);
}
#start-brand{
  font-size:clamp(26px,3vw,42px);font-weight:800;letter-spacing:-.03em;margin-bottom:10px;
}
#start-sub{
  font-size:clamp(14px,1.3vw,19px);color:rgba(255,255,255,.68);margin-bottom:28px;
}
#start-btn{
  display:inline-block;border:none;outline:none;cursor:pointer;
  padding:16px 38px;border-radius:16px;
  background:#fff;color:#0a0a0f;
  font-size:clamp(16px,1.5vw,22px);font-weight:750;letter-spacing:-.01em;
  transition:transform .18s ease,opacity .18s ease;
}
#start-btn:focus,#start-btn:hover{transform:scale(1.04)}
#conn-dot{
  position:fixed;top:2.2vh;right:2.4vw;z-index:10;
  width:10px;height:10px;border-radius:50%;
  background:#ff5c5c;opacity:0;transition:opacity .3s ease;
}
#conn-dot.offline{opacity:.9}
</style>
</head>
<body>
<div id="ambient">
  <div class="orb" id="orb0"></div>
  <div class="orb" id="orb1"></div>
  <div class="orb" id="orb2"></div>
  <div class="orb" id="orb3"></div>
</div>
<div id="scrim"></div>
<div id="conn-dot"></div>

<main id="stage">
  <section id="art-col">
    <div id="art-halo"></div>
    <div id="art-frame">
      <img id="art-img" alt="">
      <video id="canvas-video" muted loop playsinline autoplay></video>
    </div>
  </section>
  <section id="info-col">
    <header id="meta">
      <div id="title">Ready to play</div>
      <div id="artist">Start a song on Sentinel</div>
    </header>
    <div id="lyrics-viewport">
      <div id="lyrics-track"></div>
      <div id="no-lyrics">Waiting for playback…</div>
    </div>
    <footer id="progress-wrap">
      <div id="bar-track"><div id="bar-fill"></div></div>
      <div id="time-row">
        <span id="elapsed">0:00</span>
        <span id="remaining">-0:00</span>
      </div>
    </footer>
  </section>
</main>

<div id="start-overlay">
  <div id="start-card">
    <div id="start-brand">Sentinel TV</div>
    <div id="start-sub">Fullscreen Karaoke Display</div>
    <button id="start-btn" autofocus>Enter Fullscreen</button>
  </div>
</div>

<audio id="tv-audio" preload="auto" playsinline></audio>

<script>
(function(){
  const root = document.documentElement;
  const artImg = document.getElementById('art-img');
  const canvasVideo = document.getElementById('canvas-video');
  const titleEl = document.getElementById('title');
  const artistEl = document.getElementById('artist');
  const viewport = document.getElementById('lyrics-viewport');
  const track = document.getElementById('lyrics-track');
  const noLyrics = document.getElementById('no-lyrics');
  const barFill = document.getElementById('bar-fill');
  const elapsedEl = document.getElementById('elapsed');
  const remainingEl = document.getElementById('remaining');
  const overlay = document.getElementById('start-overlay');
  const startBtn = document.getElementById('start-btn');
  const connDot = document.getElementById('conn-dot');
  const audio = document.getElementById('tv-audio');

  let state = {
    trackId: '',
    title: '',
    artist: '',
    durationMs: 0,
    artworkUrl: '',
    canvasUrl: '',
    palette: null,
    lyrics: [],
    lyricsOffsetMs: 0,
    audioMode: 'display',
    playing: false,
    posMs: 0,
    syncPerf: performance.now(),
    unlocked: false,
    activeIndex: -1,
    lastAudioId: '',
  };
  let lineNodes = [];
  let ws = null;
  let retryTimer = null;

  function fmtTime(ms){
    const s = Math.max(0, Math.floor(ms / 1000));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return m + ':' + (r < 10 ? '0' : '') + r;
  }

  function applyPalette(p){
    if (!Array.isArray(p) || p.length < 4) return;
    root.style.setProperty('--c0', p[0]);
    root.style.setProperty('--c1', p[1]);
    root.style.setProperty('--c2', p[2]);
    root.style.setProperty('--c3', p[3]);
  }

  function updateArt(url){
    if (!url){
      artImg.classList.remove('loaded');
      artImg.removeAttribute('src');
      return;
    }
    if (artImg.dataset.src === url) return;
    artImg.dataset.src = url;
    artImg.classList.remove('loaded');
    artImg.onload = function(){ artImg.classList.add('loaded'); };
    artImg.onerror = function(){ artImg.classList.remove('loaded'); };
    artImg.src = url;
  }

  function updateCanvas(url){
    if (!url){
      canvasVideo.classList.remove('ready');
      canvasVideo.pause();
      canvasVideo.dataset.src = '';
      canvasVideo.removeAttribute('src');
      canvasVideo.load();
      return;
    }
    if (canvasVideo.dataset.src === url) return;
    canvasVideo.dataset.src = url;
    canvasVideo.classList.remove('ready');
    canvasVideo.src = url;
    canvasVideo.oncanplay = function(){
      canvasVideo.classList.add('ready');
      canvasVideo.play().catch(function(){});
    };
    canvasVideo.onerror = function(){
      canvasVideo.classList.remove('ready');
    };
    canvasVideo.load();
  }

  function buildLyrics(lines){
    track.innerHTML = '';
    track.style.transform = 'translate3d(0,0,0)';
    lineNodes = [];
    state.activeIndex = -1;
    if (!Array.isArray(lines) || lines.length === 0){
      noLyrics.textContent = state.trackId ? 'Instrumental' : 'Waiting for playback…';
      noLyrics.style.display = 'flex';
      return;
    }
    noLyrics.style.display = 'none';
    const frag = document.createDocumentFragment();
    lines.forEach(function(line, idx){
      const div = document.createElement('div');
      div.className = 'line';
      if (line.align === 'end') div.classList.add('align-end');
      const wordEls = [];
      if (!line.text){
        div.classList.add('gap');
        for (let i = 0; i < 3; i++){
          const dot = document.createElement('span');
          dot.className = 'dot';
          div.appendChild(dot);
        }
      } else if (Array.isArray(line.words) && line.words.length > 0){
        div.classList.add('word-line');
        let cursor = 0;
        line.words.forEach(function(w){
          const txt = w.t || '';
          const found = line.text.indexOf(txt, cursor);
          if (found > cursor){
            div.appendChild(document.createTextNode(line.text.slice(cursor, found)));
          }
          const span = document.createElement('span');
          span.className = 'w';
          span.textContent = txt;
          span.style.setProperty('--p', '0%');
          div.appendChild(span);
          wordEls.push({ el: span, s: w.s, e: w.e });
          cursor = (found >= 0 ? found : cursor) + txt.length;
        });
        if (cursor < line.text.length){
          div.appendChild(document.createTextNode(line.text.slice(cursor)));
        }
      } else {
        div.textContent = line.text;
      }
      if (line.bg){
        const bg = document.createElement('span');
        bg.className = 'bg-line';
        bg.textContent = line.bg;
        div.appendChild(bg);
      }
      frag.appendChild(div);
      lineNodes.push({ el: div, data: line, words: wordEls });
    });
    track.appendChild(frag);
  }

  function centerLine(idx){
    if (idx < 0 || idx >= lineNodes.length) return;
    const node = lineNodes[idx].el;
    const vh = viewport.clientHeight;
    const target = Math.max(0, node.offsetTop + node.offsetHeight / 2 - vh * 0.42);
    track.style.transform = 'translate3d(0,' + (-target).toFixed(1) + 'px,0)';
  }

  function syncAudio(posMs){
    if (!state.unlocked || state.audioMode !== 'tv' || !state.trackId){
      if (!audio.paused) audio.pause();
      audio.muted = true;
      return;
    }
    audio.muted = false;
    if (state.lastAudioId !== state.trackId){
      state.lastAudioId = state.trackId;
      audio.src = '/audio?id=' + encodeURIComponent(state.trackId);
      audio.currentTime = Math.max(0, posMs / 1000);
      audio.load();
    }
    if (state.playing){
      if (audio.paused){
        audio.play().catch(function(){});
      }
      const drift = Math.abs(audio.currentTime * 1000 - posMs);
      if (drift > 550 && isFinite(audio.duration || 0)){
        audio.currentTime = Math.max(0, posMs / 1000);
      }
    } else if (!audio.paused){
      audio.pause();
    }
  }

  function applyState(msg){
    const trackChanged = (msg.trackId || '') !== state.trackId;
    const lyricsChanged = JSON.stringify(msg.lyrics || []) !== JSON.stringify(state.lyrics || []);
    state.trackId = msg.trackId || '';
    state.title = msg.title || '';
    state.artist = msg.artist || '';
    state.durationMs = msg.durationMs || 0;
    state.lyricsOffsetMs = msg.lyricsOffsetMs || 0;
    state.audioMode = msg.audioMode || 'display';
    state.playing = !!msg.playing;
    state.posMs = msg.posMs || 0;
    state.syncPerf = performance.now();

    titleEl.textContent = state.title || 'Ready to play';
    artistEl.textContent = state.artist || 'Start a song on Sentinel';
    document.body.classList.toggle('is-paused', !state.playing);

    if (msg.palette) applyPalette(msg.palette);
    updateArt(msg.artworkUrl || '');
    updateCanvas(msg.canvasUrl || '');

    if (trackChanged || lyricsChanged){
      state.lyrics = Array.isArray(msg.lyrics) ? msg.lyrics : [];
      buildLyrics(state.lyrics);
    }
    syncAudio(state.posMs);
  }

  function applySync(msg){
    if (typeof msg.posMs === 'number'){
      state.posMs = msg.posMs;
      state.syncPerf = performance.now();
    }
    if (typeof msg.playing === 'boolean'){
      state.playing = msg.playing;
      document.body.classList.toggle('is-paused', !state.playing);
    }
    if (typeof msg.durationMs === 'number' && msg.durationMs > 0){
      state.durationMs = msg.durationMs;
    }
    if (typeof msg.lyricsOffsetMs === 'number'){
      state.lyricsOffsetMs = msg.lyricsOffsetMs;
    }
    if (msg.audioMode){
      state.audioMode = msg.audioMode;
    }
    syncAudio(state.posMs);
  }

  function tick(){
    const now = performance.now();
    const rawPos = state.playing
      ? state.posMs + (now - state.syncPerf)
      : state.posMs;
    const pos = Math.max(0, state.durationMs > 0 ? Math.min(state.durationMs, rawPos) : rawPos);
    const ratio = state.durationMs > 0 ? pos / state.durationMs : 0;
    barFill.style.transform = 'scaleX(' + ratio.toFixed(4) + ')';
    elapsedEl.textContent = fmtTime(pos);
    remainingEl.textContent = '-' + fmtTime(Math.max(0, state.durationMs - pos));

    if (lineNodes.length > 0){
      const lyricPos = pos + state.lyricsOffsetMs;
      let idx = -1;
      for (let i = 0; i < lineNodes.length; i++){
        if (lyricPos >= lineNodes[i].data.timeMs) idx = i;
        else break;
      }
      if (idx !== state.activeIndex){
        state.activeIndex = idx;
        for (let i = 0; i < lineNodes.length; i++){
          const el = lineNodes[i].el;
          el.classList.remove('active', 'near', 'past');
          if (i < idx) el.classList.add('past');
          else if (i === idx) el.classList.add('active');
          else if (i <= idx + 2) el.classList.add('near');
        }
        centerLine(idx);
      }
      if (idx >= 0){
        const active = lineNodes[idx];
        for (let j = 0; j < active.words.length; j++){
          const w = active.words[j];
          const dur = Math.max(1, w.e - w.s);
          const p = Math.max(0, Math.min(1, (lyricPos - w.s) / dur));
          w.el.style.setProperty('--p', (p * 100).toFixed(1) + '%');
          w.el.classList.toggle('lit', p > 0.02 && p < 0.99);
        }
      }
    }
    requestAnimationFrame(tick);
  }

  function enterFullscreen(){
    state.unlocked = true;
    overlay.classList.add('hidden');
    const el = document.documentElement;
    if (el.requestFullscreen) el.requestFullscreen().catch(function(){});
    else if (el.webkitRequestFullscreen) el.webkitRequestFullscreen();
    if (canvasVideo.src) canvasVideo.play().catch(function(){});
    syncAudio(state.posMs);
  }

  startBtn.addEventListener('click', enterFullscreen);
  document.addEventListener('fullscreenchange', function(){
    document.body.classList.toggle('is-fs', !!document.fullscreenElement);
  });
  document.addEventListener('keydown', function(e){
    if (!state.unlocked && (e.key === 'Enter' || e.keyCode === 13 || e.key === ' ')){
      enterFullscreen();
    }
  });

  function connect(){
    clearTimeout(retryTimer);
    const proto = location.protocol === 'https:' ? 'wss://' : 'ws://';
    ws = new WebSocket(proto + location.host + '/ws');
    ws.onopen = function(){ connDot.classList.remove('offline'); };
    ws.onmessage = function(ev){
      try{
        const msg = JSON.parse(ev.data);
        if (msg.type === 'state') applyState(msg);
        else if (msg.type === 'sync') applySync(msg);
      }catch(_){}
    };
    ws.onclose = function(){
      connDot.classList.add('offline');
      retryTimer = setTimeout(connect, 1500);
    };
    ws.onerror = function(){
      try{ ws.close(); }catch(_){}
    };
  }

  window.addEventListener('resize', function(){
    if (state.activeIndex >= 0) centerLine(state.activeIndex);
  });
  connect();
  requestAnimationFrame(tick);
})();
</script>
</body>
</html>
""".trimIndent()
}
