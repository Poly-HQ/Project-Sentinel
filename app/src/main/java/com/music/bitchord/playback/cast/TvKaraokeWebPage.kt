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
*{box-sizing:border-box;margin:0;padding:0;-webkit-font-smoothing:antialiased}
html,body{
  width:100%;height:100%;overflow:hidden;
  background:#060609;color:#fff;
  font-family:-apple-system,BlinkMacSystemFont,"SF Pro Display","Segoe UI","Helvetica Neue",Arial,sans-serif;
  user-select:none;
}
body.is-fs{cursor:none}
#ambient-canvas{
  position:fixed;inset:0;width:100vw;height:100vh;z-index:0;
  display:block;pointer-events:none;
}
#ambient-scrim{
  position:fixed;inset:0;z-index:1;pointer-events:none;
  background:linear-gradient(90deg,rgba(0,0,0,.08) 0%,rgba(0,0,0,.22) 44%,rgba(0,0,0,.38) 100%);
}
#art-bleed{
  position:fixed;top:0;left:0;width:54vw;height:100vh;z-index:2;
  overflow:hidden;pointer-events:none;
  -webkit-mask-image:linear-gradient(90deg,#000 0%,#000 54%,rgba(0,0,0,.74) 70%,rgba(0,0,0,.28) 85%,transparent 100%);
  mask-image:linear-gradient(90deg,#000 0%,#000 54%,rgba(0,0,0,.74) 70%,rgba(0,0,0,.28) 85%,transparent 100%);
}
#art-bleed-inner{
  position:relative;width:100%;height:100%;
  transform:scale(1.02);transition:transform 1.1s cubic-bezier(.16,1,.3,1);
}
body.is-paused #art-bleed-inner{transform:scale(1)}
#art-img,#canvas-video{
  position:absolute;inset:0;width:100%;height:100%;object-fit:cover;display:block;
}
#art-img{opacity:0;transition:opacity .75s ease}
#art-img.loaded{opacity:1}
#canvas-video{opacity:0;transition:opacity .9s ease}
#canvas-video.ready{opacity:1}
#info-col{
  position:fixed;top:0;right:0;width:52vw;height:100vh;z-index:3;
  display:flex;flex-direction:column;justify-content:space-between;
  padding:6vh 5.2vw 5.5vh 2.5vw;
}
#meta{flex:0 0 auto;min-width:0}
#title-row{
  display:flex;align-items:center;gap:14px;min-width:0;
}
.marquee-box{
  position:relative;flex:1 1 auto;min-width:0;overflow:hidden;white-space:nowrap;
}
.marquee-box.scrolling{
  -webkit-mask-image:linear-gradient(90deg,transparent 0%,#000 4%,#000 94%,transparent 100%);
  mask-image:linear-gradient(90deg,transparent 0%,#000 4%,#000 94%,transparent 100%);
}
.marquee-track{
  display:inline-flex;align-items:center;white-space:nowrap;will-change:transform;
}
.marquee-box.scrolling .marquee-track{
  animation:marquee-slide var(--mdur,14s) linear infinite;
}
.marquee-copy{display:inline-block}
.marquee-gap{display:inline-block;width:64px}
@keyframes marquee-slide{
  0%,14%{transform:translate3d(0,0,0)}
  86%,100%{transform:translate3d(var(--mdist,0px),0,0)}
}
#title-track{
  font-size:clamp(30px,3.6vw,58px);font-weight:800;letter-spacing:-.025em;
  line-height:1.15;color:#fff;
  text-shadow:0 4px 22px rgba(0,0,0,.32);
}
#explicit-badge{
  flex:0 0 auto;display:none;align-items:center;justify-content:center;
  width:clamp(22px,2vw,30px);height:clamp(22px,2vw,30px);
  border-radius:6px;
  background:rgba(255,255,255,.78);color:rgba(10,10,14,.92);
  font-size:clamp(13px,1.2vw,18px);font-weight:900;line-height:1;
}
#explicit-badge.show{display:inline-flex}
#artist-box{margin-top:.7vh}
#artist-track{
  font-size:clamp(19px,2.05vw,32px);font-weight:600;letter-spacing:-.01em;
  line-height:1.22;color:rgba(255,255,255,.74);
  text-shadow:0 2px 14px rgba(0,0,0,.28);
}
#lyrics-viewport{
  position:relative;flex:1 1 auto;min-height:0;overflow:hidden;
  margin:2.6vh 0;
  -webkit-mask-image:linear-gradient(180deg,transparent 0%,#000 17%,#000 83%,transparent 100%);
  mask-image:linear-gradient(180deg,transparent 0%,#000 17%,#000 83%,transparent 100%);
}
#lyrics-stage{
  position:relative;width:100%;height:100%;
}
.line{
  position:absolute;left:0;right:0;top:0;
  padding:1.35vh 0;
  font-size:clamp(27px,3.1vw,50px);font-weight:760;line-height:1.24;letter-spacing:-.022em;
  color:rgba(255,255,255,.32);
  transform-origin:left center;
  will-change:transform,opacity;
  opacity:.34;
  transition:opacity .48s cubic-bezier(.16,1,.3,1),color .42s ease,text-shadow .52s ease;
}
.line.align-end{text-align:right;transform-origin:right center}
.line.near{opacity:.54;color:rgba(255,255,255,.46)}
.line.past{opacity:.20;color:rgba(255,255,255,.34)}
.line.active{
  opacity:1;
  color:#ffffff;
  text-shadow:0 0 22px rgba(255,255,255,.26),0 3px 16px rgba(0,0,0,.26);
}
.line.word-line{color:rgba(255,255,255,.32)}
.line.word-line.active{
  color:rgba(255,255,255,.32);
  text-shadow:none;
}
.w{
  display:inline-block;
  white-space:pre-wrap;
  color:rgba(255,255,255,.32);
  transform:translate3d(0,0,0);
  transition:transform .28s cubic-bezier(.16,1,.3,1);
}
.line.active .w.sweeping{
  color:transparent;
  -webkit-background-clip:text;
  background-clip:text;
  background-image:linear-gradient(90deg,#ffffff 0%,#ffffff 48.5%,rgba(255,255,255,.32) 51.5%,rgba(255,255,255,.32) 100%);
  background-size:200% 100%;
  background-repeat:no-repeat;
  background-position:100% 0;
  transform:translate3d(0,-2px,0);
  text-shadow:0 0 18px rgba(255,255,255,.22);
}
.line.active .w.done{
  color:#ffffff;
  background-image:none;
  transform:translate3d(0,-1px,0);
  text-shadow:0 0 18px rgba(255,255,255,.22);
}
.line.past .w{
  color:rgba(255,255,255,.36);
  background-image:none;
  transform:translate3d(0,0,0);
  text-shadow:none;
}
.bg-line{
  display:block;margin-top:.55vh;
  font-size:.56em;font-weight:600;
  color:rgba(255,255,255,.46);
}
.line.gap{
  display:flex;align-items:center;gap:12px;height:6vh;padding:1vh 0;
}
.dot{
  width:12px;height:12px;border-radius:50%;background:rgba(255,255,255,.55);
  opacity:.32;transform:scale(.85);
}
.line.gap.active .dot{
  opacity:1;background:#fff;
  animation:pulse 1.5s ease-in-out infinite;
}
.line.gap.active .dot:nth-child(2){animation-delay:.22s}
.line.gap.active .dot:nth-child(3){animation-delay:.44s}
@keyframes pulse{
  0%,100%{transform:scale(.85);opacity:.42}
  50%{transform:scale(1.22);opacity:1}
}
#no-lyrics{
  position:absolute;inset:0;display:flex;align-items:center;
  font-size:clamp(20px,2.1vw,32px);font-weight:600;color:rgba(255,255,255,.44);
  letter-spacing:.01em;
}
#progress-wrap{flex:0 0 auto}
#bar-track{
  width:100%;height:6px;border-radius:999px;overflow:hidden;
  background:rgba(255,255,255,.20);
}
#bar-fill{
  width:100%;height:100%;border-radius:999px;
  background:rgba(255,255,255,.94);
  transform-origin:left center;
  transform:scaleX(0);
  will-change:transform;
}
#time-row{
  margin-top:1.15vh;
  display:grid;grid-template-columns:1fr auto 1fr;align-items:center;
  font-size:clamp(14px,1.35vw,21px);font-weight:600;
  color:rgba(255,255,255,.64);
  font-variant-numeric:tabular-nums;
}
#elapsed{justify-self:start}
#remaining{justify-self:end}
#quality-badge{
  justify-self:center;display:none;align-items:center;gap:7px;
  padding:4px 12px;border-radius:999px;
  background:rgba(255,255,255,.10);
  color:rgba(255,255,255,.86);
  font-size:clamp(12px,1.15vw,17px);font-weight:700;letter-spacing:.01em;
}
#quality-badge.show{display:inline-flex}
#quality-badge svg{width:clamp(15px,1.45vw,21px);height:clamp(15px,1.45vw,21px);fill:currentColor;flex:0 0 auto}
#start-overlay{
  position:fixed;inset:0;z-index:20;
  display:flex;align-items:center;justify-content:center;
  background:rgba(6,6,10,.74);
  transition:opacity .45s ease;
}
#start-overlay.hidden{opacity:0;pointer-events:none}
#start-card{
  padding:42px 52px;border-radius:28px;text-align:center;
  background:rgba(20,20,28,.88);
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
<canvas id="ambient-canvas"></canvas>
<div id="ambient-scrim"></div>
<div id="conn-dot"></div>

<section id="art-bleed">
  <div id="art-bleed-inner">
    <img id="art-img" alt="">
    <video id="canvas-video" muted loop playsinline autoplay></video>
  </div>
</section>

<section id="info-col">
  <header id="meta">
    <div id="title-row">
      <div class="marquee-box" id="title-box">
        <div class="marquee-track" id="title-track">Ready to play</div>
      </div>
      <span id="explicit-badge">E</span>
    </div>
    <div class="marquee-box" id="artist-box">
      <div class="marquee-track" id="artist-track">Start a song on Sentinel</div>
    </div>
  </header>
  <div id="lyrics-viewport">
    <div id="lyrics-stage"></div>
    <div id="no-lyrics">Waiting for playback…</div>
  </div>
  <footer id="progress-wrap">
    <div id="bar-track"><div id="bar-fill"></div></div>
    <div id="time-row">
      <span id="elapsed">0:00</span>
      <span id="quality-badge"></span>
      <span id="remaining">-0:00</span>
    </div>
  </footer>
</section>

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
  const ambientCanvas = document.getElementById('ambient-canvas');
  const artImg = document.getElementById('art-img');
  const canvasVideo = document.getElementById('canvas-video');
  const titleBox = document.getElementById('title-box');
  const titleTrack = document.getElementById('title-track');
  const artistBox = document.getElementById('artist-box');
  const artistTrack = document.getElementById('artist-track');
  const explicitBadge = document.getElementById('explicit-badge');
  const qualityBadge = document.getElementById('quality-badge');
  const viewport = document.getElementById('lyrics-viewport');
  const stage = document.getElementById('lyrics-stage');
  const noLyrics = document.getElementById('no-lyrics');
  const barFill = document.getElementById('bar-fill');
  const elapsedEl = document.getElementById('elapsed');
  const remainingEl = document.getElementById('remaining');
  const overlay = document.getElementById('start-overlay');
  const startBtn = document.getElementById('start-btn');
  const connDot = document.getElementById('conn-dot');
  const audio = document.getElementById('tv-audio');

  const DOLBY_SVG = '<svg viewBox="0 0 24 14"><path d="M0 1h4.6C8.5 1 11 3.5 11 7s-2.5 6-6.4 6H0V1zm3.1 2.5v7h1.4c2.1 0 3.3-1.4 3.3-3.5S6.6 3.5 4.5 3.5H3.1zM24 1v12h-4.6C15.5 13 13 10.5 13 7s2.5-6 6.4-6H24zm-3.1 2.5h-1.4c-2.1 0-3.3 1.4-3.3 3.5s1.2 3.5 3.3 3.5h1.4v-7z"/></svg>';
  const LOSSLESS_SVG = '<svg viewBox="0 0 24 16"><path d="M2 8c1.3-3.4 2.7-5 4-5s2.7 1.6 4 5c1.3 3.4 2.7 5 4 5s2.7-1.6 4-5c.7-1.8 1.4-3 2-3.6" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round"/><path d="M2 11.4c1.3-2.4 2.7-3.6 4-3.6s2.7 1.2 4 3.6c1.3 2.4 2.7 3.6 4 3.6s2.7-1.2 4-3.6c.7-1.3 1.4-2.1 2-2.6" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" opacity=".68"/></svg>';
  const HQ_SVG = '<svg viewBox="0 0 24 24"><path d="M12 3a9 9 0 0 0-9 9v6a3 3 0 0 0 3 3h2v-8H5v-1a7 7 0 0 1 14 0v1h-3v8h2a3 3 0 0 0 3-3v-6a9 9 0 0 0-9-9z"/></svg>';

  const ambient = (function(){
    const W = 420, H = 236;
    ambientCanvas.width = W;
    ambientCanvas.height = H;
    const gl = ambientCanvas.getContext('webgl', { alpha: false, antialias: false, depth: false, stencil: false, preserveDrawingBuffer: false });
    if (!gl){
      const ctx2d = ambientCanvas.getContext('2d');
      let img2d = null;
      return {
        setImage: function(img){ img2d = img; },
        setPalette: function(p){
          if (!ctx2d || !Array.isArray(p) || p.length < 4 || img2d) return;
          const g = ctx2d.createLinearGradient(0, 0, W, H);
          g.addColorStop(0, p[0]); g.addColorStop(.5, p[1]); g.addColorStop(1, p[3]);
          ctx2d.fillStyle = g; ctx2d.fillRect(0, 0, W, H);
        },
        draw: function(t){
          if (!ctx2d || !img2d) return;
          ctx2d.save();
          ctx2d.clearRect(0, 0, W, H);
          ctx2d.translate(W / 2, H / 2);
          ctx2d.rotate(Math.sin(t * 0.12) * 0.25);
          ctx2d.scale(1.45, 1.45);
          ctx2d.drawImage(img2d, -W / 2, -H / 2, W, H);
          ctx2d.restore();
        }
      };
    }

    const vsSrc = 'attribute vec2 aPos;varying vec2 vUv;void main(){vUv=aPos*.5+.5;gl_Position=vec4(aPos,0.,1.);}';
    const fsSrc = [
      'precision mediump float;',
      'uniform sampler2D uArt0;',
      'uniform sampler2D uArt1;',
      'uniform float uBlend;',
      'uniform vec2 uRes;',
      'uniform float uTime;',
      'varying vec2 vUv;',
      'vec2 twist(vec2 p,vec2 offset,float radius,float angle){',
      '  vec2 d=p-offset;float dist=length(d);',
      '  if(dist<radius){float r=(radius-dist)/radius;float a=r*r*angle;float s=sin(a);float c=cos(a);d=vec2(d.x*c-d.y*s,d.x*s+d.y*c);}',
      '  return d+offset;',
      '}',
      'vec2 rot2d(vec2 p,float a){float s=sin(a);float c=cos(a);return vec2(p.x*c-p.y*s,p.x*s+p.y*c);}',
      'vec3 sampleArt(vec2 uv){',
      '  vec3 c0=texture2D(uArt0,uv).rgb;',
      '  if(uBlend<=0.001) return c0;',
      '  vec3 c1=texture2D(uArt1,uv).rgb;',
      '  return mix(c0,c1,uBlend);',
      '}',
      'vec3 sampleLayer(vec2 uv,vec2 center,float scale,float angle){',
      '  vec2 local=rot2d((uv-center)/scale,angle)+vec2(0.5,0.5);',
      '  return sampleArt(local);',
      '}',
      'void main(){',
      '  vec2 uv=vec2(vUv.x,1.0-vUv.y);',
      '  float aspect=uRes.x/uRes.y;',
      '  vec2 centered=vec2((uv.x-0.5)*aspect,uv.y-0.5);',
      '  float t=uTime;',
      '  vec2 v1=vec2(0.24*cos(t*0.23),0.28*sin(t*0.19));',
      '  vec2 v2=vec2(-0.26*sin(t*0.17+1.4),-0.24*cos(t*0.21+0.8));',
      '  vec2 p=twist(centered,v1,0.92,1.45*sin(t*0.13)+1.15);',
      '  p=twist(p,v2,0.85,-1.35*cos(t*0.11+0.6)-0.95);',
      '  vec2 warpedUv=vec2(p.x/aspect+0.5,p.y+0.5);',
      '  vec3 col=sampleLayer(warpedUv,vec2(0.5,0.5),1.28,t*0.11);',
      '  vec2 c2=vec2(0.5+0.08*cos(t*0.16),0.5+0.08*sin(t*0.14));',
      '  vec3 l2=sampleLayer(warpedUv,c2,0.85,-t*0.15+0.9);',
      '  float w2=0.52*(1.0-smoothstep(0.12,0.95,length((uv-c2)*vec2(aspect,1.0))));',
      '  col=mix(col,l2,w2);',
      '  vec2 c3=vec2(0.5+0.30*cos(t*0.22),0.5+0.30*sin(t*0.18+0.7));',
      '  vec3 l3=sampleLayer(warpedUv,c3,0.58,t*0.24+2.1);',
      '  float w3=0.46*(1.0-smoothstep(0.06,0.76,length((uv-c3)*vec2(aspect,1.0))));',
      '  col=mix(col,l3,w3);',
      '  vec2 c4=vec2(0.5+0.34*sin(t*0.19+2.4),0.5+0.32*cos(t*0.25+1.3));',
      '  vec3 l4=sampleLayer(warpedUv,c4,0.42,-t*0.29+3.7);',
      '  float w4=0.38*(1.0-smoothstep(0.05,0.62,length((uv-c4)*vec2(aspect,1.0))));',
      '  col=mix(col,l4,w4);',
      '  float lum=dot(col,vec3(0.2126,0.7152,0.0722));',
      '  float satBoost=mix(1.08,1.32,smoothstep(0.03,0.28,lum));',
      '  col=clamp(mix(vec3(lum),col,satBoost),0.0,1.0);',
      '  col*=0.82;',
      '  float noise=fract(sin(dot(gl_FragCoord.xy,vec2(12.9898,78.233)))*43758.5453);',
      '  col=clamp(col+(noise-0.5)/255.0,0.0,1.0);',
      '  gl_FragColor=vec4(col,1.0);',
      '}'
    ].join('\n');

    function compile(type, src){
      const sh = gl.createShader(type);
      gl.shaderSource(sh, src);
      gl.compileShader(sh);
      return sh;
    }
    const prog = gl.createProgram();
    gl.attachShader(prog, compile(gl.VERTEX_SHADER, vsSrc));
    gl.attachShader(prog, compile(gl.FRAGMENT_SHADER, fsSrc));
    gl.linkProgram(prog);
    gl.useProgram(prog);

    const buf = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, buf);
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1,-1, 1,-1, -1,1, 1,1]), gl.STATIC_DRAW);
    const aPos = gl.getAttribLocation(prog, 'aPos');
    gl.enableVertexAttribArray(aPos);
    gl.vertexAttribPointer(aPos, 2, gl.FLOAT, false, 0, 0);

    function makeTex(unit){
      const tex = gl.createTexture();
      gl.activeTexture(gl.TEXTURE0 + unit);
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.MIRRORED_REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.MIRRORED_REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([16,14,28,255]));
      return tex;
    }
    const tex0 = makeTex(0);
    const tex1 = makeTex(1);
    gl.uniform1i(gl.getUniformLocation(prog, 'uArt0'), 0);
    gl.uniform1i(gl.getUniformLocation(prog, 'uArt1'), 1);
    const uBlend = gl.getUniformLocation(prog, 'uBlend');
    const uRes = gl.getUniformLocation(prog, 'uRes');
    const uTime = gl.getUniformLocation(prog, 'uTime');
    gl.uniform2f(uRes, W, H);

    const blurA = document.createElement('canvas');
    const blurB = document.createElement('canvas');
    blurA.width = blurB.width = 128;
    blurA.height = blurB.height = 128;
    const ctxA = blurA.getContext('2d');
    const ctxB = blurB.getContext('2d');

    function preblur(img){
      ctxA.clearRect(0, 0, 128, 128);
      ctxA.filter = 'none';
      ctxA.drawImage(img, 0, 0, 128, 128);
      for (let pass = 0; pass < 3; pass++){
        ctxB.clearRect(0, 0, 128, 128);
        ctxB.filter = 'blur(8px)';
        ctxB.drawImage(blurA, -8, -8, 144, 144);
        ctxA.clearRect(0, 0, 128, 128);
        ctxA.filter = 'blur(8px)';
        ctxA.drawImage(blurB, -8, -8, 144, 144);
      }
      ctxA.filter = 'none';
      return blurA;
    }

    let frontIs0 = true;
    let blend = 0;
    let blendStart = 0;
    let hasFirst = false;

    function upload(tex, unit, source){
      gl.activeTexture(gl.TEXTURE0 + unit);
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
    }

    return {
      setImage: function(img){
        const blurred = preblur(img);
        if (!hasFirst){
          upload(tex0, 0, blurred);
          upload(tex1, 1, blurred);
          hasFirst = true;
          blend = 0;
          frontIs0 = true;
          return;
        }
        if (frontIs0){
          upload(tex1, 1, blurred);
          frontIs0 = false;
        } else {
          upload(tex0, 0, blurred);
          frontIs0 = true;
        }
        blendStart = performance.now();
        blend = 0.001;
      },
      setPalette: function(p){
        if (hasFirst || !Array.isArray(p) || p.length < 4) return;
        const g = ctxA.createLinearGradient(0, 0, 128, 128);
        g.addColorStop(0, p[0]); g.addColorStop(.4, p[1]); g.addColorStop(.75, p[2]); g.addColorStop(1, p[3]);
        ctxA.fillStyle = g;
        ctxA.fillRect(0, 0, 128, 128);
        upload(tex0, 0, blurA);
        upload(tex1, 1, blurA);
      },
      draw: function(t){
        let bVal = 0;
        if (blend > 0){
          const p = Math.min(1, (performance.now() - blendStart) / 950);
          bVal = frontIs0 ? (1 - p) : p;
          if (p >= 1) blend = 0;
        } else {
          bVal = frontIs0 ? 0 : 1;
        }
        gl.uniform1f(uBlend, bVal);
        gl.uniform1f(uTime, t);
        gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
      }
    };
  })();

  let state = {
    trackId: '',
    title: '',
    artist: '',
    isExplicit: false,
    qualityBadge: '',
    durationMs: 0,
    artworkUrl: '',
    canvasUrl: '',
    lyrics: [],
    lyricsOffsetMs: 0,
    audioMode: 'display',
    playing: false,
    posMs: 0,
    syncPerf: performance.now(),
    unlocked: false,
    activeIndex: -1,
    lastAudioId: '',
    pendingSeekMs: -1,
  };
  let lineNodes = [];
  let ws = null;
  let retryTimer = null;
  let lastFramePerf = performance.now();
  let ambientTime = 0;

  function fmtTime(ms){
    const s = Math.max(0, Math.floor(ms / 1000));
    const m = Math.floor(s / 60);
    const r = s % 60;
    return m + ':' + (r < 10 ? '0' : '') + r;
  }

  function livePosMs(){
    const raw = state.playing
      ? state.posMs + (performance.now() - state.syncPerf)
      : state.posMs;
    return Math.max(0, state.durationMs > 0 ? Math.min(state.durationMs, raw) : raw);
  }

  function setMarquee(box, trackEl, text){
    box.classList.remove('scrolling');
    trackEl.innerHTML = '';
    const span = document.createElement('span');
    span.className = 'marquee-copy';
    span.textContent = text;
    trackEl.appendChild(span);
    requestAnimationFrame(function(){
      const overflow = span.scrollWidth - box.clientWidth;
      if (overflow > 12){
        const gap = document.createElement('span');
        gap.className = 'marquee-gap';
        const copy = document.createElement('span');
        copy.className = 'marquee-copy';
        copy.textContent = text;
        trackEl.appendChild(gap);
        trackEl.appendChild(copy);
        const dist = span.scrollWidth + 64;
        const dur = Math.max(9, Math.min(26, dist / 52));
        box.style.setProperty('--mdist', (-dist) + 'px');
        box.style.setProperty('--mdur', dur.toFixed(1) + 's');
        box.classList.add('scrolling');
      }
    });
  }

  function applyQualityBadge(code){
    if (code === 'dolby'){
      qualityBadge.innerHTML = DOLBY_SVG + '<span>Dolby Atmos</span>';
      qualityBadge.classList.add('show');
    } else if (code === 'hires'){
      qualityBadge.innerHTML = LOSSLESS_SVG + '<span>Hi-Res Lossless</span>';
      qualityBadge.classList.add('show');
    } else if (code === 'lossless'){
      qualityBadge.innerHTML = LOSSLESS_SVG + '<span>Lossless</span>';
      qualityBadge.classList.add('show');
    } else if (code === 'hq'){
      qualityBadge.innerHTML = HQ_SVG + '<span>High Quality</span>';
      qualityBadge.classList.add('show');
    } else {
      qualityBadge.innerHTML = '';
      qualityBadge.classList.remove('show');
    }
  }

  function updateArt(url){
    if (!url){
      artImg.classList.remove('loaded');
      artImg.dataset.src = '';
      artImg.removeAttribute('src');
      return;
    }
    if (artImg.dataset.src === url) return;
    artImg.dataset.src = url;
    const loader = new Image();
    loader.crossOrigin = 'anonymous';
    loader.onload = function(){
      if (artImg.dataset.src !== url) return;
      artImg.src = url;
      artImg.classList.add('loaded');
      ambient.setImage(loader);
    };
    loader.onerror = function(){
      if (artImg.dataset.src === url) artImg.classList.remove('loaded');
    };
    loader.src = url;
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
      if (canvasVideo.dataset.src !== url) return;
      canvasVideo.classList.add('ready');
      canvasVideo.play().catch(function(){});
    };
    canvasVideo.onerror = function(){
      canvasVideo.classList.remove('ready');
    };
    canvasVideo.load();
  }

  function layoutLines(snapInstant){
    if (lineNodes.length === 0) return;
    const vh = viewport.clientHeight || 600;
    let yCursor = 0;
    for (let i = 0; i < lineNodes.length; i++){
      const node = lineNodes[i];
      node.baseY = yCursor;
      node.height = node.el.offsetHeight || 72;
      yCursor += node.height + Math.max(8, vh * 0.012);
    }
    const anchorIdx = Math.max(0, state.activeIndex);
    const activeNode = lineNodes[anchorIdx];
    const centerOffset = activeNode ? (activeNode.baseY + activeNode.height * 0.5 - vh * 0.42) : 0;
    const now = performance.now();
    for (let i = 0; i < lineNodes.length; i++){
      const node = lineNodes[i];
      node.targetY = node.baseY - centerOffset;
      node.targetScale = (i === state.activeIndex) ? 1.0 : 0.94;
      const dist = Math.abs(i - anchorIdx);
      node.delayUntil = snapInstant ? 0 : now + Math.min(260, dist * 34);
      if (snapInstant){
        node.y = node.targetY;
        node.vy = 0;
        node.scale = node.targetScale;
        node.el.style.transform = 'translate3d(0,' + node.y.toFixed(1) + 'px,0) scale(' + node.scale.toFixed(3) + ')';
      }
    }
  }

  function buildLyrics(lines){
    stage.innerHTML = '';
    lineNodes = [];
    state.activeIndex = -1;
    if (!Array.isArray(lines) || lines.length === 0){
      noLyrics.textContent = state.trackId ? 'Instrumental' : 'Waiting for playback…';
      noLyrics.style.display = 'flex';
      return;
    }
    noLyrics.style.display = 'none';
    const frag = document.createDocumentFragment();
    lines.forEach(function(line){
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
          div.appendChild(span);
          wordEls.push({ el: span, s: w.s, e: w.e, state: 0, lastPos: '' });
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
      lineNodes.push({
        el: div,
        data: line,
        words: wordEls,
        baseY: 0,
        height: 72,
        y: 0,
        vy: 0,
        targetY: 0,
        scale: 0.94,
        targetScale: 0.94,
        delayUntil: 0
      });
    });
    stage.appendChild(frag);
    layoutLines(true);
  }

  function resetWords(node){
    for (let j = 0; j < node.words.length; j++){
      const w = node.words[j];
      if (w.state !== 0){
        w.state = 0;
        w.lastPos = '';
        w.el.classList.remove('sweeping', 'done');
        w.el.style.backgroundPosition = '';
      }
    }
  }

  audio.addEventListener('loadedmetadata', function(){
    if (state.audioMode !== 'tv' || !state.unlocked) return;
    const pos = livePosMs();
    if (pos > 400 && isFinite(audio.duration) && pos / 1000 < audio.duration){
      audio.currentTime = pos / 1000;
    }
    if (state.playing) audio.play().catch(function(){});
  });

  audio.addEventListener('canplay', function(){
    if (state.audioMode === 'tv' && state.unlocked && state.playing && audio.paused){
      audio.play().catch(function(){});
    }
  });

  function syncAudio(posMs){
    if (!state.unlocked || state.audioMode !== 'tv' || !state.trackId){
      if (!audio.paused) audio.pause();
      audio.muted = true;
      return;
    }
    audio.muted = false;
    if (state.lastAudioId !== state.trackId){
      state.lastAudioId = state.trackId;
      audio.pause();
      audio.src = '/audio?id=' + encodeURIComponent(state.trackId);
      audio.load();
      return;
    }
    if (state.playing){
      if (audio.paused && audio.readyState >= 2){
        audio.play().catch(function(){});
      }
      if (audio.readyState >= 2 && isFinite(audio.duration) && audio.duration > 0){
        const drift = Math.abs(audio.currentTime * 1000 - posMs);
        if (drift > 650){
          audio.currentTime = Math.max(0, Math.min(audio.duration - 0.2, posMs / 1000));
        }
      }
    } else if (!audio.paused){
      audio.pause();
    }
  }

  function applyState(msg){
    const trackChanged = (msg.trackId || '') !== state.trackId;
    const titleChanged = (msg.title || '') !== state.title;
    const artistChanged = (msg.artist || '') !== state.artist;
    const lyricsChanged = JSON.stringify(msg.lyrics || []) !== JSON.stringify(state.lyrics || []);
    state.trackId = msg.trackId || '';
    state.title = msg.title || '';
    state.artist = msg.artist || '';
    state.isExplicit = !!msg.isExplicit;
    state.qualityBadge = msg.qualityBadge || '';
    state.durationMs = msg.durationMs || 0;
    state.lyricsOffsetMs = msg.lyricsOffsetMs || 0;
    state.audioMode = msg.audioMode || 'display';
    state.playing = !!msg.playing;
    state.posMs = msg.posMs || 0;
    state.syncPerf = performance.now();

    if (trackChanged || titleChanged){
      setMarquee(titleBox, titleTrack, state.title || 'Ready to play');
    }
    if (trackChanged || artistChanged){
      setMarquee(artistBox, artistTrack, state.artist || 'Start a song on Sentinel');
    }
    explicitBadge.classList.toggle('show', state.isExplicit);
    applyQualityBadge(state.qualityBadge);
    document.body.classList.toggle('is-paused', !state.playing);

    if (msg.palette) ambient.setPalette(msg.palette);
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
    if (typeof msg.qualityBadge === 'string' && msg.qualityBadge !== state.qualityBadge){
      state.qualityBadge = msg.qualityBadge;
      applyQualityBadge(state.qualityBadge);
    }
    if (msg.audioMode){
      state.audioMode = msg.audioMode;
    }
    syncAudio(state.posMs);
  }

  function tick(){
    const now = performance.now();
    const dt = Math.min(0.05, Math.max(0.001, (now - lastFramePerf) / 1000));
    lastFramePerf = now;

    ambientTime += dt * (state.playing ? 1.0 : 0.25);
    ambient.draw(ambientTime);

    const pos = livePosMs();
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
        const prevIdx = state.activeIndex;
        state.activeIndex = idx;
        if (prevIdx >= 0 && prevIdx < lineNodes.length) resetWords(lineNodes[prevIdx]);
        for (let i = 0; i < lineNodes.length; i++){
          const el = lineNodes[i].el;
          el.classList.remove('active', 'near', 'past');
          if (i < idx) el.classList.add('past');
          else if (i === idx) el.classList.add('active');
          else if (i <= idx + 2) el.classList.add('near');
        }
        layoutLines(false);
      }

      const stiffness = 115;
      const damping = 21.5;
      const vh = viewport.clientHeight || 600;
      for (let i = 0; i < lineNodes.length; i++){
        const node = lineNodes[i];
        if (now >= node.delayUntil){
          const diff = node.targetY - node.y;
          if (Math.abs(diff) > 0.35 || Math.abs(node.vy) > 0.35){
            const acc = diff * stiffness - node.vy * damping;
            node.vy += acc * dt;
            node.y += node.vy * dt;
          } else {
            node.y = node.targetY;
            node.vy = 0;
          }
          node.scale += (node.targetScale - node.scale) * Math.min(1, dt * 11);
          if (node.y > -node.height - 80 && node.y < vh + 140){
            node.el.style.transform = 'translate3d(0,' + node.y.toFixed(1) + 'px,0) scale(' + node.scale.toFixed(3) + ')';
          }
        }
      }

      if (idx >= 0){
        const active = lineNodes[idx];
        for (let j = 0; j < active.words.length; j++){
          const w = active.words[j];
          if (lyricPos < w.s){
            if (w.state !== 0){
              w.state = 0;
              w.lastPos = '';
              w.el.classList.remove('sweeping', 'done');
              w.el.style.backgroundPosition = '';
            }
          } else if (lyricPos >= w.e){
            if (w.state !== 2){
              w.state = 2;
              w.lastPos = '';
              w.el.classList.remove('sweeping');
              w.el.classList.add('done');
              w.el.style.backgroundPosition = '';
            }
          } else {
            const p = (lyricPos - w.s) / Math.max(1, w.e - w.s);
            if (w.state !== 1){
              w.state = 1;
              w.el.classList.remove('done');
              w.el.classList.add('sweeping');
            }
            const bgPos = ((1 - p) * 100).toFixed(1) + '% 0';
            if (w.lastPos !== bgPos){
              w.lastPos = bgPos;
              w.el.style.backgroundPosition = bgPos;
            }
          }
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
    syncAudio(livePosMs());
  }

  startBtn.addEventListener('click', enterFullscreen);
  document.addEventListener('fullscreenchange', function(){
    document.body.classList.toggle('is-fs', !!document.fullscreenElement);
    setTimeout(function(){ layoutLines(true); }, 120);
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

  window.addEventListener('resize', function(){ layoutLines(true); });
  connect();
  requestAnimationFrame(tick);
})();
</script>
</body>
</html>
""".trimIndent()
}
