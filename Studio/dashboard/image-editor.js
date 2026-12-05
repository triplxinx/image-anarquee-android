'use strict';

window.ImageEditor = (() => {
  const {tools,render,size}=ImageRenderer;
  const develop=['exposure','contrast','warmth','curve','hue','saturation','lightness','crop','rotate','perspective','radial','brush','heal'];
  const effects=['grain','glow','glitch','ripple','blend'];
  const maxLayers=16, maxBatch=12, exportBudget=16000000, exportSide=6000;
  const recipeKey='imag3.editor.looks.v1';
  const clamp=(n,min,max)=>Math.min(max,Math.max(min,n));
  const copy=value=>JSON.parse(JSON.stringify(value));
  let dialog, session, loading, generation=0;
  const q=selector=>dialog.querySelector(selector);
  const report=text=>{q('[data-ed-status]').textContent=text;};
  const draftKey=hash=>'imag3.editor.draft.'+hash;
  const read=key=>{try{return JSON.parse(localStorage.getItem(key));}catch{return null;}};
  function write(key,value){try{localStorage.setItem(key,JSON.stringify(value));return true;}catch{return false;}}
  const canvasBlob=surface=>new Promise((resolve,reject)=>{
    surface.toBlob(blob=>blob?resolve(blob):reject(Error('The image could not be encoded.')),'image/png');
  });

  function mount(){
    if(dialog)return;
    dialog=document.createElement('dialog');
    dialog.className='orbital-editor';
    dialog.ariaLabel='Image editor';
    dialog.innerHTML=`
      <header class="ed-header"><div><h2>Image editor</h2><p data-ed-name></p></div>
        <button type="button" data-ed-close>Close</button></header>
      <div class="ed-layout">
        <section class="ed-view" aria-label="Image preview">
          <div class="ed-image" data-ed-viewport><canvas aria-label="Edited image preview"></canvas></div>
          <div class="ed-zoom">
            <button type="button" data-ed-zoom="out" aria-label="Zoom out">−</button>
            <button type="button" data-ed-zoom="fit">Fit</button>
            <button type="button" data-ed-zoom="in" aria-label="Zoom in">+</button>
            <output data-ed-scale>100%</output>
            <button type="button" data-ed-compare aria-pressed="false">Show original</button>
          </div>
        </section>
        <section class="ed-controls" aria-label="Editing controls">
          <button type="button" data-ed-pull aria-expanded="true" aria-controls="ed-tools">Tools <span>↕</span></button>
          <div id="ed-tools">
          <div class="ed-modes">
            <button type="button" data-ed-mode="develop" aria-pressed="true">Develop</button>
            <button type="button" data-ed-mode="effects" aria-pressed="false">Effects</button>
          </div>
          <div class="ed-add"><label>Adjustment <select data-ed-tools></select></label>
            <button type="button" data-ed-add>Add</button><button type="button" data-ed-random hidden>Vary effect</button></div>
          <div data-ed-stack class="ed-stack" aria-label="Effect stack"></div>
          <div data-ed-settings class="ed-settings" hidden>
            <label><span data-ed-value-name></span> <output data-ed-value-output></output><input data-ed-value type="range"></label>
            <label data-ed-overlay-control hidden>Blend with <select data-ed-overlay></select></label>
            <p data-ed-mask-hint hidden></p>
            <button type="button" data-ed-clear-mask hidden>Clear marks</button>
            <div class="ed-layer-actions">
              <button type="button" data-ed-reorder="-1">Move up</button>
              <button type="button" data-ed-reorder="1">Move down</button>
              <button type="button" data-ed-toggle>Bypass layer</button>
              <button type="button" data-ed-remove>Remove</button>
            </div>
          </div>
          <label class="ed-look">Saved look <select data-ed-looks aria-label="Saved look"></select></label>
          <div class="ed-layer-actions"><button type="button" data-ed-load-look>Load look</button>
            <button type="button" data-ed-save-look>Save look</button>
            <button type="button" data-ed-undo>Undo</button><button type="button" data-ed-redo>Redo</button></div>
          <form data-ed-look-form hidden><label>Look name <input data-ed-look-name required maxlength="60"></label>
            <button type="submit">Save named look</button><button type="button" data-ed-cancel-look>Cancel</button></form>
          </div>
        </section>
      </div>
      <footer class="ed-footer"><p role="status" data-ed-status></p><div class="ed-layer-actions">
        <button type="button" data-ed-save class="primary">Save version</button>
        <button type="button" data-ed-batch hidden>Apply to selected images</button>
        <button type="button" data-ed-attach hidden>Use version in work order</button>
      </div></footer>`;
    document.body.append(dialog);
    bind();
  }

  const current=()=>session?.layers[session.index];
  const looks=()=>read(recipeKey)||[];
  const modeTools=()=>session.mode==='develop'?develop:effects;
  function drawTools(){
    for(const button of dialog.querySelectorAll('[data-ed-mode]')){
      button.setAttribute('aria-pressed',String(button.dataset.edMode===session.mode));
    }
    q('[data-ed-tools]').replaceChildren(...modeTools().map(id=>new Option(tools[id][0],id)));
    q('[data-ed-random]').hidden=session.mode!=='effects';
  }
  function drawLooks(){
    q('[data-ed-looks]').replaceChildren(new Option('Choose a look',''),...looks().map(look=>new Option(look.name,look.name)));
    q('[data-ed-load-look]').disabled=!looks().length;
  }
  function paintStack(){
    const active=current(), stack=q('[data-ed-stack]');
    stack.replaceChildren(...session.layers.map((layer,index)=>{
      const button=document.createElement('button');
      button.type='button';button.dataset.edLayer=index;
      button.setAttribute('aria-pressed',String(index===session.index));
      button.textContent=tools[layer.type][0]+(layer.enabled?'':' · bypassed');
      return button;
    }));
    q('[data-ed-settings]').hidden=!active;
    q('[data-ed-save]').disabled=!session.layers.some(layer=>layer.enabled);
    q('[data-ed-batch]').disabled=q('[data-ed-save]').disabled;
    q('[data-ed-undo]').disabled=!session.undo.length;
    q('[data-ed-redo]').disabled=!session.redo.length;
    if(!active)return;
    const [name,min,max,step]=tools[active.type], range=q('[data-ed-value]');
    q('[data-ed-value-name]').textContent=name;
    q('[data-ed-value-output]').value=active.value;
    Object.assign(range,{min,max,step,value:active.value});
    q('[data-ed-overlay-control]').hidden=active.type!=='blend';
    if(active.type==='blend')q('[data-ed-overlay]').value=active.asset||'';
    const placement=['radial','brush','heal'].includes(active.type);
    q('[data-ed-mask-hint]').hidden=!placement;
    q('[data-ed-mask-hint]').textContent=active.type==='radial'?'Tap the image to place the radial mask.':
      active.type==='heal'?'Tap a small spot to repair it from nearby pixels.':'Paint the area to adjust.';
    q('[data-ed-clear-mask]').hidden=!['brush','heal'].includes(active.type);
    q('[data-ed-toggle]').textContent=active.enabled?'Bypass layer':'Enable layer';
    q('[data-ed-reorder="-1"]').disabled=session.index===0;
    q('[data-ed-reorder="1"]').disabled=session.index===session.layers.length-1;
  }
  function persist(){
    write(draftKey(session.entry),{layers:session.layers,index:session.index});
  }
  function record(previous=session.layers){
    session.undo.push(copy(previous));
    if(session.undo.length>30)session.undo.shift();
    session.redo=[];
  }
  function change(operation){
    record();operation();persist();paintStack();requestPreview();
  }
  function travel(direction){
    const from=session[direction], to=session[direction==='undo'?'redo':'undo'];
    if(!from.length)return;
    to.push(copy(session.layers));session.layers=from.pop();
    session.index=Math.min(session.index,session.layers.length-1);
    persist();paintStack();requestPreview();
  }

  async function bitmap(hash){
    const blob=await MediaCatalog.original(hash);
    if(!blob)throw Error('The full-size source is unavailable. Reconnect the linked archive or reimport the original.');
    try{return await createImageBitmap(blob,{imageOrientation:'from-image'});}
    catch{throw Error('This source could not be decoded by the editor. Try a JPEG, PNG or WebP original.');}
  }

  async function overlayBitmaps(record,layers){
    for(const hash of new Set(layers.filter(layer=>layer.enabled&&layer.type==='blend'&&layer.asset).map(layer=>layer.asset))){
      if(record.overlays.has(hash))continue;
      const image=await bitmap(hash);
      if(record!==session){image.close();throw Error('The editor was closed.');}
      if(record.overlays.has(hash))image.close();
      else record.overlays.set(hash,image);
    }
    return record.overlays;
  }
  function requestPreview(){
    const record=session;
    if(!record||record.frame)return;
    record.frame=requestAnimationFrame(async()=>{
      record.frame=0;
      const sequence=++record.sequence, layers=copy(record.layers), before=record.before;
      try{
        const overlays=before?new Map():await overlayBitmaps(record,layers);
        if(record!==session||sequence!==record.sequence)return;
        const image=await render(record.bitmap,layers,{before,overlays});
        if(record===session&&sequence===record.sequence){
          const target=q('canvas');target.width=image.width;target.height=image.height;
          target.getContext('2d').drawImage(image,0,0);
        }
        image.width=1;image.height=1;
      }catch(error){if(record===session)report(error.message);}
    });
  }

  function zoom(scale,x=session.x,y=session.y){
    session.scale=clamp(scale,1,5);
    session.x=session.scale===1?0:x;session.y=session.scale===1?0:y;
    const image=q('canvas'), view=q('[data-ed-viewport]');
    const maxX=Math.max(0,(image.offsetWidth*session.scale-view.clientWidth)/2);
    const maxY=Math.max(0,(image.offsetHeight*session.scale-view.clientHeight)/2);
    session.x=clamp(session.x,-maxX,maxX);
    session.y=clamp(session.y,-maxY,maxY);
    image.style.transform='translate('+session.x+'px,'+session.y+'px) scale('+session.scale+')';
    q('[data-ed-scale]').value=Math.round(session.scale*100)+'%';
  }
  function controls(open){
    q('#ed-tools').hidden=!open;
    q('[data-ed-pull]').setAttribute('aria-expanded',String(open));
  }
  function layer(type){
    return {type,value:tools[type][4],enabled:true,seed:Math.floor(Math.random()*65535)+1,
      center:[.5,.5],radius:.14,points:[]};
  }
  function add(type){
    if(session.layers.length>=maxLayers){report('This edit holds up to '+maxLayers+' layers.');return;}
    change(()=>{session.layers.push(layer(type));session.index=session.layers.length-1;});
  }
  function nameFor(source){
    return source.name.replace(/\.[^.]+$/,'').slice(0,200)+' · edit.png';
  }
  async function saveOne(record,hash,source,image,layers,album){
    if(layers.some(item=>item.enabled&&item.type==='blend'&&!item.asset))throw Error('Choose a second image for each active blend.');
    const sources=[...new Set(layers.filter(item=>item.enabled&&item.type==='blend').map(item=>item.asset))];
    if(sources.includes(hash))throw Error('Choose a different overlay for '+source.name+'.');
    const overlays=await overlayBitmaps(record,layers);
    const output=await render(image,layers,{overlays,budget:exportBudget,maxSide:exportSide});
    try{
      const blob=await canvasBlob(output);
      return await MediaCatalog.saveVersion(blob,{parentHash:hash,sourceHashes:sources,name:nameFor(source),
        edit:{kind:'imag3-layer-stack',version:1,layers},album,preview:ArchiveIntake.preview});
    }finally{output.width=1;output.height=1;}
  }
  async function save(batch){
    const record=session;
    const layers=copy(record.layers);
    const targets=batch?record.batch:[record.source.hash];
    const completed=[];
    record.busy=true;dialog.setAttribute('aria-busy','true');
    q('.ed-layout').inert=true;
    try{
      for(const hash of targets){
        report('Rendering '+(completed.length+1)+' of '+targets.length+'…');
        await new Promise(resolve=>setTimeout(resolve,0));
        const source=hash===record.source.hash?record.source:await MediaCatalog.get(hash);
        if(!source)throw Error('One of the selected images is no longer in the catalog.');
        const own=hash!==record.source.hash;
        const image=own?await bitmap(hash):record.bitmap;
        try{
          const version=await saveOne(record,hash,source,image,layers,record.album||source.album);
          completed.push(version.hash);
        }finally{if(own)image.close();}
      }
      report(batch?completed.length+' catalog versions ready.':'Version saved to the catalog.');
    }catch(error){
      report((completed.length?completed.length+' saved before the batch stopped. ':'')+error.message);
    }finally{
      if(completed.length){
        record.saved=completed;
        q('[data-ed-attach]').hidden=false;
      }
      record.busy=false;dialog.removeAttribute('aria-busy');q('.ed-layout').inert=false;
      q('[data-ed-save]').focus({preventScroll:true});
    }
  }

  function bind(){
    const range=q('[data-ed-value]'), viewport=q('[data-ed-viewport]');
    let sliderBefore, pullStart, suppressPullClick=false, gesture, points=new Map();
    range.oninput=()=>{
      if(!current())return;
      sliderBefore||=copy(session.layers);
      current().value=Number(range.value);q('[data-ed-value-output]').value=range.value;requestPreview();
    };
    range.onchange=()=>{if(sliderBefore){record(sliderBefore);sliderBefore=null;persist();paintStack();}};
    q('[data-ed-pull]').onpointerdown=event=>{pullStart=event.clientY;suppressPullClick=false;event.target.setPointerCapture(event.pointerId);};
    q('[data-ed-pull]').onpointerup=event=>{
      if(pullStart===undefined)return;
      const distance=event.clientY-pullStart;pullStart=undefined;
      if(Math.abs(distance)>25){controls(distance<0);suppressPullClick=true;}
    };
    q('[data-ed-pull]').onpointercancel=()=>{pullStart=undefined;};
    const pair=()=>[...points.values()];
    const point=event=>[event.clientX,event.clientY];
    const midpoint=(a,b)=>[(a[0]+b[0])/2,(a[1]+b[1])/2];
    const distance=(a,b)=>Math.hypot(a[0]-b[0],a[1]-b[1]);
    function mark(event,move){
      const active=current();
      if(session.before||!active?.enabled||!['brush','radial','heal'].includes(active.type))return;
      if(move&&active.type!=='brush')return;
      const rect=q('canvas').getBoundingClientRect();
      const p=[(event.clientX-rect.left)/rect.width,(event.clientY-rect.top)/rect.height];
      if(p.some(n=>n<0||n>1))return;
      const last=active.points.at(-1);
      if(move&&(active.points.length>=160||(last&&distance(last,p)<.012)))return;
      gesture.previous||=copy(session.layers);
      if(active.type==='radial')active.center=p;
      else if(active.points.length<160)active.points.push(p);
      requestPreview();
    }
    viewport.onpointerdown=event=>{
      if(!session||event.button!==0||points.size>=2)return;
      viewport.setPointerCapture(event.pointerId);points.set(event.pointerId,point(event));
      if(points.size===1)gesture={start:point(event),x:session.x,y:session.y};
      else{
        if(gesture.previous){session.layers=gesture.previous;gesture.previous=null;requestPreview();}
        gesture.pinch=true;
        gesture.distance=distance(...pair())||1;
        gesture.scale=session.scale;
        gesture.center=midpoint(...pair());
        gesture.x=session.x;gesture.y=session.y;
      }
    };
    viewport.onpointermove=event=>{
      if(!points.has(event.pointerId)||!gesture)return;
      points.set(event.pointerId,point(event));
      if(points.size===2){
        const [x,y]=midpoint(...pair());
        const ratio=distance(...pair())/gesture.distance;
        zoom(gesture.scale*ratio,gesture.x+x-gesture.center[0],gesture.y+y-gesture.center[1]);return;
      }
      if(gesture.pinch)return;
      const [x,y]=point(event),[sx,sy]=gesture.start;
      if(Math.hypot(x-sx,y-sy)>5)gesture.moved=true;
      if(!gesture.moved)return;
      if(current()?.type==='brush')mark(event,true);
      else zoom(session.scale,gesture.x+x-sx,gesture.y+y-sy);
    };
    function finishPoint(event,canceled){
      if(!points.has(event.pointerId)||!gesture)return;
      if(!canceled&&!gesture.moved&&!gesture.pinch)mark(event,false);
      points.delete(event.pointerId);
      if(points.size)return;
      if(gesture.previous){
        if(canceled){session.layers=gesture.previous;requestPreview();}
        else {record(gesture.previous);persist();}
        paintStack();
      }
      gesture=null;
    }
    viewport.onpointerup=event=>finishPoint(event,false);
    viewport.onpointercancel=event=>finishPoint(event,true);
    q('[data-ed-overlay]').onchange=event=>change(()=>{current().asset=event.target.value;});
    q('[data-ed-look-form]').onsubmit=event=>{
      event.preventDefault();
      const name=q('[data-ed-look-name]').value.trim();
      if(!name||!session.layers.length)return;
      const saved=looks().filter(look=>look.name!==name);
      saved.push({name,layers:copy(session.layers)});
      if(write(recipeKey,saved.slice(-30))){
        drawLooks();q('[data-ed-looks]').value=name;q('[data-ed-look-form]').hidden=true;report('Look saved.');
      }else report('There is no space to save this look.');
    };
    dialog.onclick=async event=>{
      const button=event.target.closest('button');
      if(!button||!session||session.busy)return;
      const key=Object.keys(button.dataset)[0];
      switch(key){
        case 'edClose':close();break;
        case 'edMode':session.mode=button.dataset.edMode;drawTools();break;
        case 'edPull':if(!suppressPullClick||event.detail===0)controls(q('#ed-tools').hidden);suppressPullClick=false;break;
        case 'edAdd':add(q('[data-ed-tools]').value);break;
        case 'edRandom':{
          const choices=effects.filter(type=>type!=='blend');
          const recipe=layer(choices[Math.floor(Math.random()*choices.length)]);
          if(current()&&choices.includes(current().type)){
            change(()=>{
              const row=current(), [,min,max,step]=tools[row.type];
              row.value=clamp(Math.round((min+Math.random()*(max-min))/step)*step,min,max);
              row.seed=recipe.seed;
            });
          }else add(recipe.type);
          break;
        }
        case 'edLayer':session.index=Number(button.dataset.edLayer);paintStack();q('[data-ed-value]').focus();break;
        case 'edReorder':change(()=>{
          const previous=session.index,next=previous+Number(button.dataset.edReorder);
          [session.layers[previous],session.layers[next]]=[session.layers[next],session.layers[previous]];
          session.index=next;
        });break;
        case 'edToggle':change(()=>{current().enabled=!current().enabled;});break;
        case 'edRemove':change(()=>{session.layers.splice(session.index,1);session.index=Math.min(session.index,session.layers.length-1);});break;
        case 'edClearMask':change(()=>{current().points=[];});break;
        case 'edUndo':travel('undo');break;
        case 'edRedo':travel('redo');break;
        case 'edCompare':
          session.before=!session.before;button.setAttribute('aria-pressed',String(session.before));
          button.textContent=session.before?'Show edit':'Show original';requestPreview();break;
        case 'edZoom':zoom(button.dataset.edZoom==='fit'?1:session.scale*(button.dataset.edZoom==='in'?1.35:1/1.35));break;
        case 'edSaveLook':q('[data-ed-look-form]').hidden=false;q('[data-ed-look-name]').focus();break;
        case 'edCancelLook':q('[data-ed-look-form]').hidden=true;break;
        case 'edLoadLook':{
          const look=looks().find(item=>item.name===q('[data-ed-looks]').value);
          if(look)change(()=>{session.layers=copy(look.layers);session.index=0;});break;
        }
        case 'edSave':await save(false);break;
        case 'edBatch':await save(true);break;
        case 'edAttach':{
          const record=session;
          record.busy=true;button.disabled=true;
          try{
            const order=await WorkOrder.attachSelection(WorkOrder.active(),record.saved,record.source.name);
            close();ArchiveWorkdesk.focus(order);
          }catch(error){report(error.message);}
          finally{record.busy=false;button.disabled=false;}
          break;
        }
      }
    };
    dialog.oncancel=event=>{if(session?.busy)event.preventDefault();};
    dialog.onclose=()=>{
      if(dialog.open||!session)return;
      generation++;points.clear();gesture=null;sliderBefore=null;
      if(session){
        cancelAnimationFrame(session.frame);
        session.bitmap.close();
        for(const image of session.overlays.values())image.close();
      }
      session=null;q('canvas').width=1;q('canvas').height=1;
    };
  }

  function close(){
    dialog.close();dialog.onclose();
  }

  async function open(hash,{batch=[],album}={}){
    if(loading||dialog?.open)return;
    loading=true;
    const ticket=++generation;
    let image;
    try{
      const opened=await MediaCatalog.get(hash);
      if(!opened||opened.kind!=='image')throw Error('Choose an image from the catalog first.');
      const source=opened.edit?.kind==='imag3-layer-stack'?await MediaCatalog.get(opened.parentHash):opened;
      if(!source)throw Error('The saved edit source is unavailable.');
      image=await bitmap(source.hash);
      const {records}=await MediaCatalog.query({kind:'image',sort:'newest',limit:150});
      if(ticket!==generation){image.close();return;}
      const stored=read(draftKey(hash));
      const initial=stored?.layers||opened.edit?.layers||[];
      mount();
      session={entry:hash,source,album,bitmap:image,layers:copy(initial),index:initial.length?Math.max(0,Math.min(initial.length-1,stored?.index??0)):-1,
        batch:[...new Set(batch)].slice(0,maxBatch),overlays:new Map(),undo:[],redo:[],mode:'develop',sequence:0};
      const ids=new Set(initial.map(item=>item.asset).filter(Boolean)), candidates=new Map(records
        .filter(item=>item.hash!==source.hash&&(item.original||item.linked)).map(item=>[item.hash,item.name]));
      for(const id of ids){
        if(!candidates.has(id)){const asset=await MediaCatalog.metadata(id);if(asset)candidates.set(id,asset.name);}
      }
      q('[data-ed-overlay]').replaceChildren(new Option('Choose a catalog image',''),...[...candidates].map(([id,name])=>new Option(name,id)));
      q('[data-ed-name]').textContent=opened.name;
      q('[data-ed-batch]').hidden=session.batch.length<2||batch.length>maxBatch;
      q('[data-ed-batch]').textContent='Apply to '+session.batch.length+' selected images';
      q('[data-ed-attach]').hidden=true;
      q('[data-ed-look-form]').hidden=true;
      q('[data-ed-compare]').textContent='Show original';q('[data-ed-compare]').setAttribute('aria-pressed','false');
      drawTools();drawLooks();paintStack();controls(true);
      dialog.showModal();zoom(1,0,0);requestPreview();
      const [width,height]=size(image,exportBudget,exportSide);
      report('Export size '+width+' × '+height+(width!==image.width||height!==image.height?' · resized to editor limit':'')+
        (batch.length>maxBatch?' · select up to '+maxBatch+' images for a batch':''));
    }catch(error){
      image?.close();session=null;
      window.toast(error.message);
    }finally{loading=false;}
  }

  document.addEventListener('click',event=>{
    const trigger=event.target.closest('[data-image-edit]');
    if(trigger)void open(trigger.dataset.imageEdit);
  });
  return {open};
})();
