'use strict';

window.Cockpit = (() => {
  const stations={
    intake:{label:'Intake',icon:'⊞',route:'albums',tools:[['albums','Media Intake'],['folder','Scan folder'],['takeout','Takeout'],['camera','ACID Camera'],['cards','Card scanner']]},
    curate:{label:'Curate',icon:'◫',route:'rights',tools:[['rights','Ownership review'],['shortlist','Album shortlist'],['albums','Catalog']]},
    make:{label:'Make',icon:'◇',route:'workdesk',tools:[['editor','Image editor'],['workdesk','Work order'],['package','Build & review'],['pitch','Pitch workbench'],['studio','Authoring Studio'],['book','Bookloom']]},
    release:{label:'Release',icon:'↗︎',route:'website',tools:[['release','Release package'],['website','Website Studio'],['gallery','Gallery revisions'],['host','Hosting']]}
  };
  const byRoute={albums:'intake',cards:'intake',rights:'curate',workdesk:'make',studio:'make',website:'release'};
  const commands=['cockpit','wide','leads','launch','albums','folder','takeout','camera','cards','rights','shortlist','editor','workdesk',
    'package','pitch','studio','book','release','website','gallery','host','systems','affiliates','merch','termux','archive','setup'];
  const escape=value=>String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const q=selector=>document.querySelector(selector);
  let route='cockpit', albums=[], albumId='', shortlist=[], catalogSelection=[], activeSource='catalog';
  let commandLabels={}, currentJob, jobVersion=0, trayVersion=0, removeLens, trayChoice=null, drag;
  let viewportUrls=[], focusHash='', chartOpen=false;
  const visualMotion=window.matchMedia('(prefers-reduced-motion: reduce)');
  let calm=false;
  try{calm=localStorage.getItem('imag3.cockpit.calm')==='1';}catch{}

  const toggleMotion=()=>{
    calm=!calm;
    try{localStorage.setItem('imag3.cockpit.calm',calm?'1':'0');}catch{}
    document.body.classList.toggle('cockpit-calm',calm);
    q('[data-cp-motion]').setAttribute('aria-pressed',String(calm));
    removeLens?.();removeLens=null;
    if(route==='cockpit')removeLens=lens(q('[data-cp-lens]'));
    announce(calm?'Cockpit motion reduced.':'Cockpit motion follows your device preference.');
  };
  const performMotion=()=>!calm&&!visualMotion.matches;
  const station=()=>document.body.dataset.cockpitStation||byRoute[route]||'intake';
  const path=id=>'#'+id;
  const notify=message=>window.toast(message);
  function announce(message){q('#cockpit-announcer').textContent=message;}
  function feedback(){if(performMotion())window.ArchiveNative?.cockpitTick?.();}
  function moveTo(id){if(route!==id)location.hash=id;}
  function openSettings(id,selector,after){
    function locate(){
      const target=q(selector);
      if(!target)return;
      for(let parent=target.parentElement;parent&&parent.id!=='view';parent=parent.parentElement){
        if(parent.tagName==='DETAILS')parent.open=true;
      }
      target.scrollIntoView({block:'start'});
      if(target.matches('button,input,select,a,summary'))target.focus({preventScroll:true});
      after?.(target);
    }
    if(route===id)locate();
    else{window.addEventListener('hashchange',locate,{once:true});moveTo(id);}
  }

  function go(action){
    const native=window.ArchiveNative;
    if(action==='camera'){if(native?.openAcidCamera)native.openAcidCamera();else go('albums');return;}
    if(action==='capture'){if(native?.openWorkOrderCamera)window.WorkOrder.capture(currentJob?.id||'');else go('albums');return;}
    if(action==='folder'){openSettings('albums',native?.choosePhotoFolder?'[data-photo-folder]':'#photo-pick',()=>{if(albumId)window.ArchiveIntake.targetAlbum(albumId);});return;}
    if(action==='takeout'){openSettings('albums','#takeout-intake');return;}
    if(action==='shortlist'){
      updateStation('curate');
      if(albumId)openSettings('albums','[data-curation="'+CSS.escape(albumId)+'"] summary',target=>{target.parentElement.open=true;});
      else openSettings('albums','[data-catalog-albums] > summary',target=>{target.parentElement.open=true;});
      return;
    }
    if(action==='rights'){window.RightsFoundry.reviewAlbum(albumId);return;}
    if(action==='editor'){
      const picks=traySelection();
      const hash=picks[0]||currentJob?.hashes[0]||focusHash;
      if(!hash){go('albums');notify('Open Edit image on a catalog photo.');return;}
      void window.ImageEditor.open(hash,{batch:picks,album:albums.find(album=>album.id===albumId)});
      return;
    }
    if(action==='workdesk'){if(currentJob)window.ArchiveWorkdesk.focus(currentJob.id);else moveTo(action);return;}
    if(action==='package'||action==='pitch'||action==='release'){
      if(!currentJob){moveTo(action==='release'?'website':'workdesk');return;}
      const selector={pitch:'[name=draft]',package:'[data-work-order]',release:'[data-order-release]'}[action];
      const locate=()=>{
        const target=q(selector);
        if(target&&target.getClientRects().length)target.scrollIntoView({block:'start'});
      };
      const same=route==='workdesk';
      if(!same)window.addEventListener('hashchange',locate,{once:true});
      window.ArchiveWorkdesk.focus(currentJob.id);
      if(same)locate();
      return;
    }
    if(action==='gallery'){openSettings('website','[data-wf-layer=release]',target=>target.click());return;}
    if(action==='host'){if(native?.open777Studio)native.open777Studio();else moveTo('website');return;}
    if(action==='termux'){if(native?.openSuperpowers)native.openSuperpowers();else moveTo('systems');return;}
    if(action==='archive'){if(native?.openArchiveBridge)native.openArchiveBridge();else moveTo('albums');return;}
    if(action==='book'){native?.openBookloom?.();return;}
    if(action==='setup'){window.openFoundrySetup?.();return;}
    moveTo(action);
  }

  function stationLink(id,items){
    return items.map(([action,label])=>'<button type="button" data-cp-go="'+action+'">'+escape(label)+'</button>').join('');
  }
  function updateStation(id){
    document.body.dataset.cockpitStation=id;
    for(const control of document.querySelectorAll('[data-cp-station]')){
      if(control.dataset.cpStation===id)control.setAttribute('aria-current','step');else control.removeAttribute('aria-current');
    }
    q('[data-cp-tools]').innerHTML=stationLink(id,stations[id].tools);
    for(const control of document.querySelectorAll('[data-cp-chart-station]')){
      if(control.dataset.cpChartStation===id)control.setAttribute('aria-current','step');
      else control.removeAttribute('aria-current');
    }
    const name=q('[data-cp-bearing]');
    if(name)name.textContent=stations[id].label;
    const grip=q('[data-cp-grip-label]');
    if(grip)grip.textContent=stations[id].label;
  }
  function changeStation(id){
    updateStation(id);
    feedback();
    const dock=q('[data-cp-station="'+id+'"]');
    if(performMotion()&&dock.animate)dock.animate([{transform:'translateZ(0) scale(.96)'},{transform:'translateZ(12px) scale(1.03)'},{transform:'translateZ(0)'}],
      {duration:380,easing:'cubic-bezier(.2,.7,.2,1)'});
    if(performMotion()){
      q('#view')?.animate([{opacity:.72,transform:'perspective(850px) translateZ(-32px)'},{opacity:1,transform:'none'}],
        {duration:320,easing:'cubic-bezier(.2,.7,.2,1)'});
    }
    go(id==='make'?'workdesk':stations[id].route);
  }

  function host(){
    const target=q('#cockpit-host'), bridge=window.ArchiveNative;
    if(!bridge?.foundrySetupStatus){target.textContent='Systems';target.dataset.host='web';return;}
    try{
      const status=JSON.parse(bridge.foundrySetupStatus());
      target.dataset.host=status.localServerRunning?'up':'down';
      target.textContent=status.localServerRunning?'Host running':status.siteReady?'Host stopped':'Host setup';
      q('[data-cp-host-detail]').textContent=status.termuxInstalled
        ?(status.termuxPermission?'Termux connected':'Termux permission required')
        :'Termux setup available';
    }catch{target.textContent='Systems';}
  }

  function traySelection(){
    const raw=activeSource==='shortlist'?shortlist:catalogSelection;
    return [...new Set(raw)].filter(hash=>/^[a-f0-9]{64}$/.test(hash));
  }
  function selectAlbum(id){
    albumId=id||'';
    q('[data-cp-album]').value=albumId;
  }
  function receiveSelection(source,ids,album){
    const data=Array.from(ids||[]);
    if(source==='shortlist')shortlist=data;else catalogSelection=data;
    activeSource=source;
    if(album)selectAlbum(album);
    void updateContext();
  }
  async function updateContext(){
    const version=++trayVersion;
    const source=traySelection();
    const work=currentJob?.hashes||[];
    const list=source.length?source:work;
    const summary=q('[data-cp-tray-status]');
    q('[data-cp-drag]').disabled=!source.length;
    q('[data-cp-drag]').textContent=source.length?'Transfer '+source.length+(source.length===1?' image':' images'):'Transfer selection';
    summary.textContent=source.length?source.length+(activeSource==='shortlist'?' shortlisted':' selected')+' · ready to attach':
      work.length?work.length+' attached to work order':'Select images in Intake or Curate.';
    const [records,focus]=await Promise.all([
      Promise.all(list.slice(0,8).map(hash=>window.MediaCatalog.get(hash))),
      route==='cockpit'&&!list.length?window.MediaCatalog.query({kind:'image',limit:1,sort:'newest'}):null
    ]).catch(()=>[[],null]);
    if(version!==trayVersion)return;
    const rack=q('[data-cp-thumbnails]');
    const lensImage=q('[data-cp-focus-image]');
    const lead=records[0]||(focus?.records?.[0]?await window.MediaCatalog.get(focus.records[0].hash).catch(()=>null):null);
    if(version!==trayVersion)return;
    if(route==='cockpit')focusHash=lead?.hash||'';
    for(const url of viewportUrls)URL.revokeObjectURL(url);
    viewportUrls=[];
    const imageURL=blob=>{const url=URL.createObjectURL(blob);viewportUrls.push(url);return url;};
    rack.innerHTML=records.filter(row=>row?.thumbnail).map(row=>'<img src="'+imageURL(row.thumbnail)+'" alt="'+escape(row.name)+'" loading="lazy">').join('');
    if(lensImage){
      lensImage.hidden=!lead?.thumbnail;
      if(lead?.thumbnail){lensImage.src=imageURL(lead.thumbnail);lensImage.alt=lead.name;}
    }
  }

  let transferring=false;
  async function handoff(){
    const items=traySelection(), job=currentJob;
    if(!items.length||transferring)return;
    transferring=true;
    try{
      if(!job){
        const source=albums.find(record=>record.id===albumId);
        const id=await window.WorkOrder.attachSelection('',items,source?source.name+' work order':'Image selection');
        announce(items.length+' images attached to a new work order.');
        updateStation('make');window.ArchiveWorkdesk.focus(id);
      }else{
        const id=job.id;
        await window.WorkOrder.attachSelection(id,items);
        announce('Selection attached to '+job.title+'.');
        updateStation('make');window.ArchiveWorkdesk.focus(id);
      }
      feedback();notify('Image selection attached.');
    }catch(error){notify(error.message);announce(error.message);}
    finally{transferring=false;}
  }
  function dragOn(button){
    const make=q('[data-cp-station=make]'), marker=q('#cockpit-transfer');
    const finish=(event,canceled)=>{
      if(!drag||drag.id!==event.pointerId)return;
      const transfer=drag.moved&&drag.over&&!canceled&&!q('#help-switch')?.matches('[aria-pressed=true]');
      if(drag.moved||canceled)button.dataset.suppressClick='yes';
      drag=null;marker.hidden=true;make.classList.remove('cp-target');
      if(transfer)void handoff();
    };
    button.addEventListener('pointerdown',event=>{
      if(event.button!==0||button.disabled||q('#help-switch')?.matches('[aria-pressed=true]'))return;
      delete button.dataset.suppressClick;
      drag={id:event.pointerId,x:event.clientX,y:event.clientY,moved:false};
      button.setPointerCapture(event.pointerId);
    });
    button.addEventListener('pointermove',event=>{
      if(!drag||drag.id!==event.pointerId)return;
      if(!drag.moved&&Math.hypot(event.clientX-drag.x,event.clientY-drag.y)<11)return;
      drag.moved=true;
      const dock=make.getBoundingClientRect();
      const over=event.clientX>=dock.left&&event.clientX<=dock.right&&event.clientY>=dock.top&&event.clientY<=dock.bottom;
      if(over&&!drag.over)feedback();
      drag.over=over;
      marker.hidden=false;
      marker.style.setProperty('--cp-x',Math.min(event.clientX,window.innerWidth-110)+'px');
      marker.style.setProperty('--cp-y',Math.max(event.clientY-15,24)+'px');
      marker.textContent=over?'Attach to work order':traySelection().length+' images';
      make.classList.toggle('cp-target',over);
    });
    button.addEventListener('pointerup',event=>finish(event,false));
    button.addEventListener('pointercancel',event=>finish(event,true));
    button.addEventListener('lostpointercapture',event=>finish(event,true));
    button.addEventListener('click',()=>{
      if(button.dataset.suppressClick){delete button.dataset.suppressClick;return;}
      void handoff();
    });
  }

  function lens(canvas){
    if(!canvas)return null;
    let gl;
    try{gl=canvas.getContext('webgl',{antialias:false,alpha:true});}catch{return null;}
    if(!gl)return null;
    function shader(type,code){
      const result=gl.createShader(type);gl.shaderSource(result,code);gl.compileShader(result);
      if(!gl.getShaderParameter(result,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(result));
      return result;
    }
    const program=gl.createProgram();
    try{
      const vertex=shader(gl.VERTEX_SHADER,'attribute vec2 point; void main(){gl_Position=vec4(point,0.0,1.0);}');
      const fragment=shader(gl.FRAGMENT_SHADER,`
        precision mediump float;
        uniform vec2 resolution, tilt;
        uniform float clock;
        void main(){
          vec2 p=(gl_FragCoord.xy*2.0-resolution)/resolution.y;
          p+=tilt*.22;
          p.x*=.85;
          float a=atan(p.y,p.x+.0001),r=length(p);
          float warp=.018*sin(a*4.0+clock)+.014*sin(a*7.0-clock*.65);
          float band=exp(-55.0*abs(r-.70-warp));
          float echo=exp(-105.0*abs(r-.86+warp*.52))*.45;
          float highlight=pow(.50+.50*cos(a*2.0+clock*.7),3.5);
          vec3 jade=vec3(.43,1.0,.26), aqua=vec3(.05,.69,.62), rose=vec3(.58,.10,.19);
          vec3 color=mix(aqua,jade,highlight)*(band+echo)*.74;
          color+=rose*exp(-29.0*abs(r-.79))*(.3+.7*pow(.5+.5*sin(a-clock),5.0));
          color+=vec3(.025,.085,.06)*exp(-1.8*r);
          gl_FragColor=vec4(color,1.0);
        }`);
      gl.attachShader(program,vertex);gl.attachShader(program,fragment);gl.linkProgram(program);
      gl.deleteShader(vertex);gl.deleteShader(fragment);
      if(!gl.getProgramParameter(program,gl.LINK_STATUS))throw Error('Cockpit lens shader unavailable.');
    }catch{gl.deleteProgram(program);return null;}
    const buffer=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,buffer);
    gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,1,-1,-1,1,1,1]),gl.STATIC_DRAW);
    gl.useProgram(program);
    const point=gl.getAttribLocation(program,'point');gl.enableVertexAttribArray(point);gl.vertexAttribPointer(point,2,gl.FLOAT,false,0,0);
    const dimensions=gl.getUniformLocation(program,'resolution'),tilt=gl.getUniformLocation(program,'tilt'),clock=gl.getUniformLocation(program,'clock');
    const surface=canvas.closest('.cp-aperture');
    let frame=0,x=0,y=0,wantX=0,wantY=0,phase=0,wantPhase=0;
    function paint(){
      if(gl.isContextLost())return;
      const rect=surface.getBoundingClientRect();
      const scale=Math.min(1,800/Math.max(rect.width,1));
      const w=Math.max(1,Math.round(rect.width*scale)),h=Math.max(1,Math.round(rect.height*scale));
      if(canvas.width!==w||canvas.height!==h){canvas.width=w;canvas.height=h;gl.viewport(0,0,w,h);}
      x+=(wantX-x)*.16;y+=(wantY-y)*.16;phase+=(wantPhase-phase)*.095;
      gl.uniform2f(dimensions,w,h);gl.uniform2f(tilt,x,y);gl.uniform1f(clock,phase);
      gl.drawArrays(gl.TRIANGLE_STRIP,0,4);
      if(Math.abs(wantX-x)+Math.abs(wantY-y)+Math.abs(wantPhase-phase)>.005)frame=requestAnimationFrame(paint);
      else frame=0;
    }
    const redraw=()=>{if(!frame)frame=requestAnimationFrame(paint);};
    const withPointer=event=>{
      const rect=surface.getBoundingClientRect();
      wantX=(event.clientX-rect.left)/rect.width-.5;wantY=.5-(event.clientY-rect.top)/rect.height;
      wantPhase=wantX*2+wantY*2;
      surface.style.setProperty('--cp-tilt-x',(-wantY*3)+'deg');
      surface.style.setProperty('--cp-tilt-y',(wantX*5)+'deg');
      redraw();
    };
    const leave=()=>{wantX=wantY=wantPhase=0;surface.style.setProperty('--cp-tilt-x','0deg');surface.style.setProperty('--cp-tilt-y','0deg');redraw();};
    const lost=()=>{canvas.hidden=true;};
    const resize=new ResizeObserver(redraw);resize.observe(surface);
    if(performMotion()){surface.addEventListener('pointermove',withPointer);surface.addEventListener('pointerleave',leave);}
    canvas.addEventListener('webglcontextlost',lost);
    canvas.hidden=false;redraw();
    return ()=>{
      cancelAnimationFrame(frame);resize.disconnect();
      surface.removeEventListener('pointermove',withPointer);surface.removeEventListener('pointerleave',leave);
      canvas.removeEventListener('webglcontextlost',lost);
      gl.deleteBuffer(buffer);gl.deleteProgram(program);
      surface.style.setProperty('--cp-tilt-x','0deg');surface.style.setProperty('--cp-tilt-y','0deg');
    };
  }

  const wideTray=window.matchMedia('(min-width:1050px)');
  const trayOpen=()=>trayChoice??wideTray.matches;
  function syncTray(){
    const open=trayOpen();
    document.body.classList.toggle('cockpit-inspector-open',open);
    document.body.classList.toggle('cockpit-inspector-closed',!open);
    q('[data-cp-inspector]').setAttribute('aria-expanded',String(open));
  }
  function setTray(open){
    trayChoice=open;syncTray();
    if(open)q('[data-cp-drag]:enabled,[data-cp-next]').focus({preventScroll:true});
  }
  function setChart(open){
    chartOpen=open;
    const aperture=q('.cp-aperture');
    if(!aperture)return;
    aperture.classList.toggle('cp-chart-open',open);
    q('[data-cp-chart]').hidden=!open;
    q('[data-cp-chart-toggle]').setAttribute('aria-expanded',String(open));
    announce(open?'Station chart open.':'Station chart closed.');
  }
  function flightGesture(surface){
    if(!surface)return;
    const pointers=new Map();
    let start, tapped=false;
    const span=()=>{
      const [a,b]=[...pointers.values()];
      return Math.hypot(a.x-b.x,a.y-b.y);
    };
    surface.addEventListener('pointerdown',event=>{
      if(event.button!==0||event.target.closest('button,a,input')||pointers.size>=2||
         q('#help-switch')?.matches('[aria-pressed=true]'))return;
      tapped=false;
      surface.setPointerCapture(event.pointerId);
      pointers.set(event.pointerId,{x:event.clientX,y:event.clientY});
      if(pointers.size===1)start={x:event.clientX,y:event.clientY,dx:0,dy:0};
      else{start.distance=span()||1;start.ratio=1;}
    });
    surface.addEventListener('pointermove',event=>{
      if(!pointers.has(event.pointerId)||!start)return;
      pointers.set(event.pointerId,{x:event.clientX,y:event.clientY});
      if(pointers.size===2)start.ratio=span()/start.distance;
      else if(!start.distance){
        start.dx=event.clientX-start.x;start.dy=event.clientY-start.y;
      }
      if(performMotion()){
        surface.style.setProperty('--orb-yaw',Math.max(-13,Math.min(13,(start.dx||0)/9))+'deg');
        surface.style.setProperty('--orb-pitch',Math.max(-8,Math.min(8,-(start.dy||0)/12))+'deg');
        surface.style.setProperty('--orb-scale',Math.max(.88,Math.min(1.12,start.ratio||1)));
      }
    });
    function finish(event, canceled){
      if(!pointers.delete(event.pointerId)||!start)return;
      if(canceled)start.canceled=true;
      if(pointers.size)return;
      for(const key of ['--orb-yaw','--orb-pitch','--orb-scale'])surface.style.removeProperty(key);
      const {distance,ratio,dx,dy}=start;
      if(!start.canceled){
        if(distance&&Math.abs(1-ratio)>.16){
          if(route!=='cockpit'&&ratio<1){chartOpen=true;moveTo('cockpit');}
          else setChart(ratio<1);
          feedback();
        }else if(!distance&&Math.abs(dx)>45&&Math.abs(dx)>Math.abs(dy)*1.15){
          const ids=Object.keys(stations);
          const index=(ids.indexOf(station())+(dx<0?1:ids.length-1))%ids.length;
          changeStation(ids[index]);tapped=true;
        }else if(!distance&&Math.abs(dy)>36&&Math.abs(dy)>Math.abs(dx)*1.15){
          setTray(dy<0);feedback();tapped=true;
        }
      }
      start=null;
    }
    surface.addEventListener('pointerup',event=>finish(event,false));
    surface.addEventListener('pointercancel',event=>finish(event,true));
    surface.addEventListener('lostpointercapture',event=>finish(event,true));
    surface.addEventListener('click',event=>{
      if(tapped){event.stopPropagation();tapped=false;}
    },true);
  }
  function renderHome(){
    return '<section class="cp-deck" aria-labelledby="cp-title">'+
      '<div class="cp-deck-copy"><h1 id="cp-title">Cockpit</h1><p data-cp-job-heading>Open a work order or start with an image.</p></div>'+
      '<div class="cp-aperture"><div class="cp-optics" aria-hidden="true"><canvas data-cp-lens hidden></canvas>'+
      '<div class="cp-orbit cp-orbit-outer"></div><div class="cp-orbit cp-orbit-inner"></div><div class="cp-reticle"></div></div>'+
      '<div class="cp-optics-readout"><span>STATION</span><strong data-cp-bearing></strong></div>'+
      '<img data-cp-focus-image hidden alt=""><button type="button" class="cp-chart-toggle" data-cp-chart-toggle aria-controls="cp-orbit-chart" aria-expanded="false">Station chart</button>'+
      '<nav id="cp-orbit-chart" data-cp-chart aria-label="Station chart" hidden>'+
      Object.entries(stations).map(([id,station])=>'<button type="button" data-cp-chart-station="'+id+'">'+station.label+'</button>').join('')+
      '</nav><div class="cp-aperture-action"><button type="button" class="cp-shutter" data-cp-go="'+
      (window.ArchiveNative?.openWorkOrderCamera?'capture':'albums')+'">'+(window.ArchiveNative?.openWorkOrderCamera?'Capture':'Add media')+'</button></div></div>'+
      '<p class="cp-gesture-hint">Slide to change stations · Pinch for the chart · Pull up for the tray</p>'+
      '<div class="cp-run-actions"><button type="button" data-cp-go="wide">Open opportunity inbox</button>'+
      '<button type="button" data-cp-go="workdesk">Open work orders</button><button type="button" data-cp-go="folder">Scan a photo folder</button></div>'+
      '</section>';
  }

  function mount(tab,items){
    route=tab;albums=items;
    if(!q('#cockpit-dock').children.length)initialize();
    document.body.classList.add('cockpit-enabled');
    if(tab!=='albums'||station()!=='curate')updateStation(byRoute[tab]||station());
    q('[data-cp-album]').replaceChildren(new Option('All albums',''),...items.map(item=>new Option(item.name,item.id)));
    q('[data-cp-album]').value=albumId;
    removeLens?.();removeLens=null;
    if(tab==='cockpit'){
      removeLens=lens(q('[data-cp-lens]'));
      flightGesture(q('.cp-aperture'));
      setChart(chartOpen);
    }
    host();void updateContext();
  }
  function showSearch(dialog,term=''){
    const search=term.trim().toLocaleLowerCase();
    const list=commands.filter(id=>(commandLabels[id]||id).toLocaleLowerCase().includes(search))
      .filter(id=>id!=='book'||window.ArchiveNative?.openBookloom);
    dialog.querySelector('[data-cp-command-list]').innerHTML=list.map(id=>'<button type="button" data-cp-go="'+id+'">'+escape(commandLabels[id]||id)+'</button>').join('');
  }
  function initialize(){
    document.body.classList.toggle('cockpit-calm',calm);
    q('[data-cp-motion]').setAttribute('aria-pressed',String(calm));
    syncTray();wideTray.addEventListener('change',syncTray);
    const dock=q('#cockpit-dock');
    const grip=document.createElement('div');
    grip.className='cp-flight-grip';
    grip.innerHTML='<span data-cp-grip-label></span><span>Slide stations · Pull tray</span>';
    q('[data-cp-tools]').before(grip);
    flightGesture(grip);
    dock.innerHTML=Object.entries(stations).map(([id,item])=>'<button type="button" data-cp-station="'+id+'"><span aria-hidden=true>'+item.icon+
      '</span><strong>'+item.label+'</strong></button>').join('');
    let dockTouch, lastDockTouch;
    dock.addEventListener('pointerdown',event=>{
      const control=event.target.closest('[data-cp-station]');
      if(event.pointerType!=='touch'||!event.isPrimary||!control)return;
      dockTouch={control,id:event.pointerId,x:event.clientX,y:event.clientY};
    });
    dock.addEventListener('pointercancel',event=>{if(dockTouch?.id===event.pointerId)dockTouch=null;});
    dock.addEventListener('pointerup',event=>{
      if(dockTouch?.id!==event.pointerId)return;
      const {control,x,y}=dockTouch;
      dockTouch=null;
      if(Math.hypot(event.clientX-x,event.clientY-y)>12||
        !control.contains(document.elementFromPoint(event.clientX,event.clientY)))return;
      lastDockTouch={control,time:performance.now()};
      changeStation(control.dataset.cpStation);
    });
    dock.addEventListener('click',event=>{
      if(event.detail>0&&lastDockTouch?.control===event.target.closest('[data-cp-station]')&&
        performance.now()-lastDockTouch.time<450)event.stopPropagation();
    });
    const dialog=q('#cockpit-command-menu'), search=dialog.querySelector('input');
    commandLabels={cockpit:'Cockpit home',wide:'Wide Net opportunities',leads:'Lead Desk',launch:'Launch plan',albums:'Media Intake',
      folder:'Scan photo folder',takeout:'Google Takeout',camera:'ACID Camera',cards:'Trading card scanner',rights:'Ownership review',
      shortlist:'Curated shortlist',editor:'Image editor',workdesk:'Workdesk',package:'Build and review package',pitch:'Pitch Workbench',studio:'Authoring Studio',
      book:'Bookloom',release:'Release work order',website:'Website Studio',gallery:'Gallery revisions',host:'Website hosting',
      systems:'Systems and backups',affiliates:'Affiliate desk',merch:'XXXINK merch',termux:'Termux Superpowers',archive:'Archive Bridge',setup:'Setup and onboarding'};
    search.oninput=()=>showSearch(dialog,search.value);
    const openSearch=()=>{search.value='';showSearch(dialog);if(!dialog.open)dialog.showModal();search.focus();};
    document.addEventListener('keydown',event=>{
      if((event.ctrlKey||event.metaKey)&&event.key.toLowerCase()==='k'&&!q('dialog[open]')){
        event.preventDefault();openSearch();
      }
    });
    document.addEventListener('click',event=>{
      const button=event.target.closest('button');
      if(!button)return;
      if(button.hasAttribute('data-cp-chart-toggle')){setChart(!chartOpen);return;}
      if(button.dataset.cpChartStation){setChart(false);changeStation(button.dataset.cpChartStation);return;}
      if(button.dataset.cpStation){changeStation(button.dataset.cpStation);return;}
      if(button.dataset.cpGo){
        if(dialog.open)dialog.close();
        if(q('#cockpit-host-panel').open)q('#cockpit-host-panel').close();
        go(button.dataset.cpGo);return;
      }
      if(button.hasAttribute('data-cp-search'))openSearch();
      if(button.hasAttribute('data-cp-close'))button.closest('dialog').close();
      if(button.hasAttribute('data-cp-motion'))toggleMotion();
      if(button.hasAttribute('data-cp-console'))q('#cockpit-host-panel').showModal();
      if(button.hasAttribute('data-cp-inspector')){
        setTray(!trayOpen());
      }
      if(button.hasAttribute('data-cp-open-album')&&albumId){
        if(route==='albums')window.ArchiveIntake.browseAlbum(albumId);
        else openSettings('albums','[data-catalog-filter=album]',()=>window.ArchiveIntake.browseAlbum(albumId));
      }
    });
    q('[data-cp-album]').onchange=event=>selectAlbum(event.target.value);
    dragOn(q('[data-cp-drag]'));
    document.addEventListener('visibilitychange',()=>{if(!document.hidden)host();});
    window.addEventListener('focus',host);
  }

  async function updateJob(job){
    const version=++jobVersion;
    currentJob=job;
    let heading=q('[data-cp-job-heading]');
    if(heading)heading.textContent=job?job.title:'Open a work order or start with an image.';
    q('[data-cp-context-job]').textContent=job?job.title:'No active work order';
    q('[data-cp-context-status]').textContent=job?job.status:'Open an opportunity or attach selected images.';
    q('[data-cp-next]').textContent=job?.ready==='approved'?'View release':job?.ready==='candidate'?'Review package':
      job?.hashes.length?'Build package':'Browse catalog';
    q('[data-cp-next]').dataset.cpGo=job?.ready==='approved'?'release':job?.hashes.length?'package':'albums';
    if(version===jobVersion)await updateContext();
  }

  return {mount,renderHome,updateJob,receiveSelection,selectAlbum,host};
})();
