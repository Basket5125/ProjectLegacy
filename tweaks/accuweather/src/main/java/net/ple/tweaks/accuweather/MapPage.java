package net.ple.tweaks.accuweather;

/**
 * The app's radar map page (vortex.accuweather.com/widget/googlemaps/androidv3/maps_v3.asp), rebuilt without Google
 * Maps: a plain-JavaScript tile map (Android 4.x WebView) with a CARTO base map and RainViewer's radar frames, both
 * loaded through this tweak's /ple/ routes (the old WebView cannot open their modern HTTPS hosts).
 *
 * <p>The app's side of the page (OverlayWebChromeClient) listens to alert() messages: "MapLoaderUpdate" when the map
 * is drawn, "radLength" + frame count, "radFrame" + index and "radTime" + "HH:mm" for the frame shown. It calls
 * mpAnimate(true|false) and mpDisplayExclusiveLayer('rad'|'satellite'|...).
 */
final class MapPage {

    private MapPage() {
    }

    static final String HTML = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no\">"
            + "<style>html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#dfe6ea}"
            + "#v{position:absolute;left:0;top:0;width:100%;height:100%;overflow:hidden}"
            + "#p{position:absolute;left:0;top:0}"
            + ".t{position:absolute;width:256px;height:256px}"
            + ".l{position:absolute;left:0;top:0;-webkit-transform:translateZ(0);transform:translateZ(0)}"
            // Pure red: the app accepts a thumbnail only when it finds red (R>=190, G=0, B<=27) pixels right of and
            // below the centre (BitmapCache.doesMarkerExist samples a ~10 dp square at 151,48 dp of a 302x96 view).
            + "#d{position:absolute;width:26px;height:26px;margin:-13px 0 0 -13px;border-radius:13px;background:#f00;"
            + "box-shadow:0 0 0 2px #fff;left:50%;top:50%}"
            + "#z{position:absolute;right:8px;top:8px}"
            + "#z div{width:40px;height:40px;line-height:38px;text-align:center;font:bold 26px sans-serif;"
            + "background:rgba(255,255,255,.9);color:#333;margin-bottom:6px;border-radius:4px}"
            + "#c{position:absolute;right:4px;bottom:2px;font:10px sans-serif;color:#555}</style></head><body>"
            + "<div id=\"v\"><div id=\"p\"></div></div><div id=\"d\"></div>"
            + "<div id=\"z\"><div id=\"zi\">+</div><div id=\"zo\">&minus;</div></div>"
            + "<div id=\"c\">&copy; OpenStreetMap, CARTO, RainViewer</div>"
            + "<script>(function(){"
            + "var q={},a=location.search.substring(1).split('&');"
            + "for(var i=0;i<a.length;i++){var kv=a[i].split('=');q[decodeURIComponent(kv[0])]="
            + "decodeURIComponent((kv[1]||'').replace(/\\+/g,' '));}"
            + "var lat=parseFloat(q.lat),lon=parseFloat(q.lon);if(isNaN(lat))lat=52;if(isNaN(lon))lon=21;"
            + "var Z=6,MINZ=3,MAXZ=7,op=parseInt(q.overlayOpacity,10);op=isNaN(op)?0.7:(op>1?op/100:op);"
            + "var gmt=parseFloat(q.gmtOffset);if(isNaN(gmt))gmt=0;"
            + "if(q.zoomControl==='false')document.getElementById('z').style.display='none';"
            + "var showRadar=true,frames=[],cur=0,timer=null,loaded=false,cx,cy;"
            + "var pane=document.getElementById('p'),view=document.getElementById('v');"
            + "function say(m){try{alert(m);}catch(e){}}"
            + "function proj(la,lo,z){var s=256*Math.pow(2,z),r=la*Math.PI/180;"
            + "return[(lo+180)/360*s,(1-Math.log(Math.tan(r)+1/Math.cos(r))/Math.PI)/2*s];}"
            + "function hhmm(t){var d=new Date((t+gmt*3600)*1000),h=d.getUTCHours(),m=d.getUTCMinutes();"
            + "return(h<10?'0':'')+h+':'+(m<10?'0':'')+m;}"
            + "function tile(src,x,y,o){var im=document.createElement('img');im.className='t';"
            + "im.style.left=x+'px';im.style.top=y+'px';if(o!==undefined)im.style.opacity=o;im.src=src;return im;}"
            + "var layers=[],vis=null;"
            + "function paint(){if(!vis)return;var g=vis.getContext('2d');g.clearRect(0,0,vis.width,vis.height);"
            + "if(showRadar&&layers[cur])g.drawImage(layers[cur],0,0);}"
            + "function draw(){pane.innerHTML='';layers=[];pane.style.left='0px';pane.style.top='0px';"
            + "var W=view.offsetWidth||320,H=view.offsetHeight||480,n=Math.pow(2,Z);"
            + "var x0=Math.floor((cx-W/2)/256),x1=Math.floor((cx+W/2)/256),y0=Math.floor((cy-H/2)/256),"
            + "y1=Math.floor((cy+H/2)/256),base=document.createElement('div');pane.appendChild(base);var pending=0;"
            + "function done(){pending--;if(pending<=0&&!loaded){loaded=true;say('MapLoaderUpdate');}}"
            + "for(var ty=y0;ty<=y1;ty++){if(ty<0||ty>=n)continue;for(var tx=x0;tx<=x1;tx++){"
            + "var wx=((tx%n)+n)%n,px=Math.round(tx*256-cx+W/2),py=Math.round(ty*256-cy+H/2);"
            + "var im=tile('/ple/base/'+Z+'/'+wx+'/'+ty,px,py);pending++;im.onload=done;im.onerror=done;"
            + "base.appendChild(im);}}"
            // Each radar frame is drawn once into its own offscreen canvas; one visible canvas shows the current
            // frame with a single drawImage, so stepping frames never repaints tiles (no flicker in old WebViews).
            + "var vc=document.createElement('canvas');vc.width=W;vc.height=H;vc.className='l';"
            + "vc.style.opacity=op;pane.appendChild(vc);vis=vc;"
            + "for(var f=0;f<frames.length;f++){var fc=document.createElement('canvas');fc.width=W;fc.height=H;"
            + "layers.push(fc);"
            + "for(var ty2=y0;ty2<=y1;ty2++){if(ty2<0||ty2>=n)continue;for(var tx2=x0;tx2<=x1;tx2++){"
            + "var wx2=((tx2%n)+n)%n;(function(c,fi,px,py){var im=new Image();im.onload=function(){"
            + "c.getContext('2d').drawImage(im,px,py);if(fi===cur)paint();};"
            + "im.src='/ple/radar/'+frames[fi].p+'/'+Z+'/'+wx2+'/'+ty2;})(fc,f,Math.round(tx2*256-cx+W/2),"
            + "Math.round(ty2*256-cy+H/2));}}}"
            + "if(pending===0&&!loaded){loaded=true;say('MapLoaderUpdate');}"
            + "setTimeout(function(){if(!loaded){loaded=true;say('MapLoaderUpdate');}},4000);}"
            + "function show(i){if(!frames.length)return;cur=(i+frames.length)%frames.length;"
            + "paint();"
            + "say('radFrame'+cur);say('radTime'+hhmm(frames[cur].t));}"
            + "function center(){var c=proj(lat,lon,Z);cx=c[0];cy=c[1];}"
            + "window.mpAnimate=function(on){if(timer){clearInterval(timer);timer=null;}"
            // 2 s a frame, and the newest frame held for 4 s before the loop starts again.
            + "if(on&&frames.length){var hold=0;timer=setInterval(function(){if(cur===frames.length-1&&hold<1)"
            + "{hold++;return;}hold=0;show(cur+1);},2000);}else{show(frames.length-1);}};"
            + "window.mpDisplayExclusiveLayer=function(t){showRadar=!!t;show(cur);};"
            + "window.mpZoom=function(d){var nz=Math.max(MINZ,Math.min(MAXZ,Z+d));if(nz===Z)return;"
            + "var f=Math.pow(2,nz-Z);cx*=f;cy*=f;Z=nz;draw();};"
            + "document.getElementById('zi').onclick=function(){mpZoom(1);};"
            + "document.getElementById('zo').onclick=function(){mpZoom(-1);};"
            + "var sx,sy,dx=0,dy=0,drag=false;"
            + "function pt(e){var t=e.touches&&e.touches.length?e.touches[0]:e;return[t.clientX,t.clientY];}"
            + "function down(e){var p=pt(e);sx=p[0];sy=p[1];dx=dy=0;drag=true;}"
            + "function move(e){if(!drag)return;var p=pt(e);dx=p[0]-sx;dy=p[1]-sy;pane.style.left=dx+'px';"
            + "pane.style.top=dy+'px';if(e.preventDefault)e.preventDefault();}"
            + "function up(){if(!drag)return;drag=false;if(Math.abs(dx)+Math.abs(dy)>3){cx-=dx;cy-=dy;"
            + "var c=document.getElementById('d');c.style.left=(view.offsetWidth/2+(proj(lat,lon,Z)[0]-cx))+'px';"
            + "c.style.top=(view.offsetHeight/2+(proj(lat,lon,Z)[1]-cy))+'px';draw();}}"
            + "view.addEventListener('touchstart',down,false);view.addEventListener('touchmove',move,false);"
            + "view.addEventListener('touchend',up,false);view.addEventListener('mousedown',down,false);"
            + "view.addEventListener('mousemove',move,false);view.addEventListener('mouseup',up,false);"
            + "var _draw=draw;draw=function(){_draw();var c=document.getElementById('d'),m=proj(lat,lon,Z);"
            + "c.style.left=(view.offsetWidth/2+(m[0]-cx))+'px';c.style.top=(view.offsetHeight/2+(m[1]-cy))+'px';};"
            + "center();"
            + "var x=new XMLHttpRequest();x.open('GET','/ple/frames.json',true);"
            + "x.onreadystatechange=function(){if(x.readyState!==4)return;"
            + "try{frames=JSON.parse(x.responseText).frames||[];}catch(e){frames=[];}"
            + "cur=frames.length?frames.length-1:0;draw();"
            + "if(frames.length){say('radLength'+frames.length);show(cur);}};x.send();"
            + "})();</script></body></html>";
}
