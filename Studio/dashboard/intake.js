'use strict';
window.ArchiveIntake = (() => {
  const cap = 50;
  const pageSize = 24;
  let queue = [], running = false, offset = 0, imageURLs = [];
  let unsubscribeView;
  let keepOriginals = true, drawnQueue, searchTimer;
  let albums=[], albumId='', paused=false, queueStatus='', drawing=0, reviewQueue=false;
  try{
    keepOriginals=localStorage.getItem('imag3.intake.keep-originals')!=='0';
    reviewQueue=localStorage.getItem('imag3.intake.review-queue')==='1';
  }catch{}
  const filter={search:'',kind:'',source:'',rights:'',sort:'newest',duplicate:false,album:''};
  const selection=new Set();
  const full = {left:0,top:0,width:100,height:100,scale:1};
  const clean = v => String(v ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const panel = () => document.querySelector('#photo-intake');
  const catalog = () => window.MediaCatalog;
  const destination = id => albums.find(album=>String(album.id)===id);
  const albumOptions = label=>'<option value="">'+label+'</option>'+albums.map(a=>'<option value="'+clean(a.id)+'">'+clean(a.name)+'</option>').join('');

  async function openForStudio(hash) {
    const record=await catalog().get(hash);
    const blob=record?.edited||await catalog().original(hash);
    if (!blob) throw Error('The original or edited file is unavailable.');
    return window.ArchiveStudio.useMedia(blob,record.name);
  }
  async function composePhoto(hash) {
    try {await openForStudio(hash);}
    catch (error) {displayProgress(error.message||'The saved image could not be opened.');}
  }
  async function wideAssets() {
    const {records}=await catalog().query({kind:'image',limit:Number.MAX_SAFE_INTEGER,wide:true});
    return records.filter(record=>record.review?.decision!=='excluded').map(({hash,name,album,original,linked,edited,wide})=>({hash,name,album,hasMedia:original||linked||edited,...wide}));
  }
  async function wideEdit(hash) {
    const dialog=panel()?.querySelector('[data-photo-wide-dialog]');
    if(!dialog || dialog.open)return;
    try {
      const record=await catalog().get(hash);
      if(!record || !dialog.isConnected)return;
      const form=dialog.querySelector('form');
      form.reset();
      dialog.querySelector('h3').textContent='Wide Net tags for '+record.name;
      form.elements.enabled.checked=record.wideEnabled===1;
      for(const key of ['subjects','styles','lane','rights','rightsUntil','rightsNotes'])
        form.elements[key].value=record.wide?.[key]||'';
      form.onsubmit=async event=>{
        event.preventDefault();
        const button=form.querySelector('[type=submit]');
        button.disabled=true;
        try {
          const data=new FormData(form);
          const wide=Object.fromEntries(['subjects','styles','lane','rights','rightsUntil','rightsNotes'].map(k=>[k,String(data.get(k)||'').trim()]));
          await catalog().update(hash,row=>({...row,wide,wideEnabled:data.has('enabled')?1:0}));
          dialog.close();
          await render();
          displayProgress('Wide Net tags saved.');
        } catch {form.querySelector('[data-photo-wide-status]').textContent='Unable to save asset tags.';}
        finally {button.disabled=false;}
      };
      form.querySelector('[data-photo-wide-status]').textContent='';
      dialog.showModal();
    } catch {displayProgress('Unable to open asset tags.');}
  }
  function clearURLs(){for(const url of imageURLs)URL.revokeObjectURL(url);imageURLs=[];}
  let folderJob, folderPicker;
  function chooseFolder(){
    if(running||folderPicker)return;
    folderPicker={album:destination(albumId),albumId,keep:keepOriginals,
      recursive:panel().querySelector('[data-photo-folder-subfolders]').checked};
    displayProgress('Choose a folder in Android Files.');
    window.ArchiveNative.choosePhotoFolder();
  }

  function folderSelected(error){
    const selection=folderPicker;
    folderPicker=null;
    if(error){displayProgress(error);return;}
    if(selection)startFolderScan(selection);
    else displayProgress('Folder linked. Tap Rescan linked folder to import it.');
  }

  function startFolderScan(selection){
    if(running)return;
    folderJob={...selection,request:crypto.randomUUID(),processing:false};
    running=true;paused=false;
    displayProgress('Looking for images in the selected folder…');
    window.ArchiveNative.scanPhotoFolder(selection.recursive,folderJob.request);
  }

  async function folderScanned(result){
    const job=folderJob;
    if(!job||job.request!==result.request||job.processing)return;
    job.processing=true;
    let added=0,duplicates=0,failed=0,previewMissing=0;
    try {
      if(result.error)throw Error(result.error);
      const scan=async()=>{
        for(let start=0;start<result.count&&!paused;start+=100){
          const page=JSON.parse(window.ArchiveNative.photoFolderPage(result.id,start));
          if(!Array.isArray(page))throw Error('Folder access expired. Choose the folder again.');
          for(const entry of page){
            if(paused)break;
            displayProgress('Scanning photo '+(entry.index+1)+' of '+result.count+' · '+entry.name);
            try{
              const format=catalog().identify(entry.name,entry.type);
              if(format?.[0]!=='image'){failed++;continue;}
              const url=new URL('/photo-folder-file',location.href);
              url.searchParams.set('scan',result.id);url.searchParams.set('index',entry.index);
              const response=await fetch(url,{cache:'no-store'});
              if(!response.ok)throw Error('Photo unavailable.');
              const bytes=await response.blob();
              if(entry.size>0&&bytes.size!==entry.size)throw Error('The file changed during the scan.');
              const file=new Blob([bytes],{type:format[1]});
              const saved=await catalog().ingest(file,{name:entry.name,album:job.album,keep:job.keep,preview});
              if(saved.duplicate)duplicates++;else added++;
              if(!saved.preview)previewMissing++;
            }catch(error){
              failed++;
              if(error.name==='QuotaExceededError')throw Error('Storage is full. Free some space and rescan.');
            }
          }
        }
      };
      if(navigator.locks?.request)await navigator.locks.request('imag3-catalog-imports',scan);
      else await scan();
      const parts=[added+' added',duplicates+' exact matches',failed+' unreadable'];
      if(result.skipped)parts.push(result.skipped+' empty or over 100 MiB');
      if(result.unreadable)parts.push(result.unreadable+' folders unreadable');
      if(previewMissing)parts.push(previewMissing+' without a preview');
      displayProgress((paused?'Paused. Rescan to continue. ':result.count?'Folder scan finished. ':'No supported images found. ')+
        parts.join(' · ')+(result.limited?' · Scan limit reached. Choose a smaller subfolder.':''));
    }catch(error){displayProgress(error.message);}
    finally{
      folderJob=null;running=false;
      if(job.albumId)browseAlbum(job.albumId);
      displayProgress();void render();
    }
  }

  function displayProgress(message=queueStatus||queued()) {
    queueStatus=message;
    const node=panel();
    if(!node)return;
    node.querySelector('[data-photo-progress]').textContent=message;
    const folder=node.querySelector('[data-photo-folder]');
    if(folder){
      folder.disabled=running||Boolean(folderPicker);
      node.querySelector('[data-photo-folder-rescan]').disabled=running||Boolean(folderPicker)||!window.ArchiveNative.photoFolderLinked();
    }
    node.querySelector('[data-photo-run]').disabled=running||!queue.length;
    node.querySelector('[data-photo-pause]').disabled=!running||paused;
    node.querySelector('#photo-pick').disabled=running;
    node.querySelector('[data-photo-run]').textContent=queue.length?'Import '+queue.length+' '+(queue.length===1?'file':'files'):'Import files';
  }

  function sizeLabel(bytes) {
    if(bytes<1024)return bytes+' B';
    if(bytes<1048576)return (bytes/1024).toFixed(1)+' KiB';
    return (bytes/1048576).toFixed(1)+' MiB';
  }

  async function render() {
    const node=panel(), ticket=++drawing;
    if(!node){clearURLs();return;}
    const gallery=node.querySelector('[data-photo-gallery]');
    try {
      const options={...filter,album:destination(filter.album),start:offset,limit:pageSize};
      let {records,total}=await catalog().query(options);
      const end=Math.max(0,Math.floor((total-1)/pageSize)*pageSize);
      if(ticket!==drawing||panel()!==node)return;
      if(offset>end){
        offset=end;
        ({records,total}=await catalog().query({...options,start:end}));
      }
      const previews=await Promise.all(records.map(row=>row.preview?catalog().get(row.hash):null));
      if(ticket!==drawing||panel()!==node)return;
      clearURLs();
      node.querySelector('[data-photo-count]').textContent=records.length?
        (offset+1)+'–'+(offset+records.length)+' of '+total+' assets':'No assets match this view';
      gallery.innerHTML=records.map((row,index)=>{
        const thumbnail=previews[index]?.thumbnail;
        const url=thumbnail?URL.createObjectURL(thumbnail):'';
        if(url)imageURLs.push(url);
        const source=row.original?'Original saved':row.linked?'Original in linked ZIP':row.edited?'Edit saved':'Preview only';
        const notes=[row.albums.join(' · '),sizeLabel(row.size),row.width?row.width+' × '+row.height:'',source,
          row.imports>1?'Seen '+row.imports+' times':'',row.parentHash?'Edited version':'',row.kind==='image'?RightsLedger.badges(row).join(' · '):''].filter(Boolean).join(' · ');
        const action=(attr,label)=>'<button class="quiet" type="button" '+attr+'="'+clean(row.hash)+'">'+label+'</button>';
        const checkbox='<label class="photo-option"><input type="checkbox" data-photo-select="'+clean(row.hash)+'" '+(selection.has(row.hash)?'checked':'')+'> Select</label>';
        return '<figure class="photo-record">'+(url?'<img src="'+url+'" alt="" loading="lazy">':'<div class="photo-placeholder">'+clean(row.kind==='image'?'Image':row.kind)+'</div>')+
          '<figcaption><strong>'+clean(row.name)+'</strong><small>'+clean(notes)+'</small>'+checkbox+action('data-photo-inspect','Inspect')+
          ((row.original||row.linked)?action('data-photo-original','Save original'):'')+
          (row.edited?action('data-photo-edit-save','Save edit'):'')+
          (row.kind==='image'&&(row.original||row.edited||row.linked)?action('data-photo-studio','Compose in Studio'):'')+
          (row.kind==='image'&&(row.original||row.linked)?action('data-image-edit','Edit image'):'')+
          (row.kind==='image'&&row.preview?action('data-order-photo','Use in work order'):'')+
          (window.ArchiveNative?.stageCatalogMedia&&row.original&&row.size<=32*1024*1024&&/\.(pdf|txt|mp4|webm|mp3|wav)$/i.test(row.name)?
            action('data-photo-stage','Stage for website'):'')+
          action('data-photo-wide',row.wideEnabled===1?'Edit tags and rights':'Tag and set rights')+'</figcaption></figure>';
      }).join('');
      node.querySelector('[data-photo-previous]').disabled=offset===0;
      node.querySelector('[data-photo-next]').disabled=offset+pageSize>=total;
      node.querySelector('[data-photo-review-rights]').disabled=!destination(filter.album);
      node.querySelector('[data-photo-curate]').disabled=!destination(filter.album);
      showSelection();
    }catch(error){if(panel()===node)gallery.textContent=error.message||'The media catalog could not be opened.';}
  }
  function showSelection() {
    const node=panel()?.querySelector('[data-catalog-selection]');
    if(!node)return;
    node.hidden=!selection.size;
    node.querySelector('span').textContent=selection.size+' selected';
    node.querySelector('[data-catalog-add]').disabled=!destination(node.querySelector('select').value);
  }

  async function stageForWebsite(hash,button) {
    const asset=await catalog().metadata(hash);
    if(!asset||!window.ArchiveNative?.stageCatalogMedia)return;
    await catalog().assertRights(asset);
    const blob=await catalog().original(hash);
    if(!blob||blob.size>32*1024*1024)throw Error('The website queue requires a saved original up to 32 MiB.');
    button.disabled=true;
    try{
      const bytes=await new Promise((resolve,reject)=>{
        const reader=new FileReader();
        reader.onload=()=>resolve(String(reader.result).split(',',2)[1]);
        reader.onerror=()=>reject(reader.error);
        reader.readAsDataURL(blob);
      });
      const result=JSON.parse(window.ArchiveNative.stageCatalogMedia(hash,asset.name,bytes));
      if(!result.staged)throw Error(result.message||'Website staging failed.');
      displayProgress(result.message);
      const review=panel()?.querySelector('[data-photo-review-website]');
      if(review)review.hidden=false;
    }finally{button.disabled=false;}
  }

  async function inspect(hash) {
    const dialog=panel()?.querySelector('[data-catalog-asset]');
    const asset=await catalog().get(hash);
    if(!dialog?.isConnected||!asset)return;
    const kind=asset.kind||catalog().identify(asset.name,asset.type)?.[0];
    dialog.querySelector('h2').textContent=asset.name;
    dialog.querySelector('[data-catalog-asset-info]').textContent=[kind,sizeLabel(asset.size||0),
      asset.width?asset.width+' × '+asset.height:'',(asset.albums||[asset.album]).join(', ')].filter(Boolean).join(' · ');
    const display=dialog.querySelector('[data-catalog-asset-preview]');
    display.replaceChildren();
    let url='';
    if(kind==='image'&&asset.thumbnail){
      const image=document.createElement('img');
      url=URL.createObjectURL(asset.thumbnail);image.src=url;image.alt=asset.name;display.append(image);
    }else if(kind==='video'||kind==='audio'){
      const file=await catalog().original(hash);
      if(file){
        const media=document.createElement(kind);
        url=URL.createObjectURL(file);media.src=url;media.controls=true;media.preload='metadata';display.append(media);
      }
    }else if(kind==='text'){
      const file=await catalog().original(hash);
      if(file){
        const text=document.createElement('pre');text.textContent=await file.slice(0,32768).text();
        if(file.size>32768)text.textContent+='\n…';
        display.append(text);
      }
    }
    if(!display.childNodes.length)display.textContent=kind==='document'?'Save the PDF from the catalog to open it.':'Preview unavailable.';
    if(!dialog.isConnected){if(url)URL.revokeObjectURL(url);return;}
    dialog.addEventListener('close',()=>{display.replaceChildren();if(url)URL.revokeObjectURL(url);},{once:true});
    dialog.showModal();
  }

  async function preview(file) {
    let image, sourceURL;
    try {
      if(typeof createImageBitmap==='function'){
        try {image = await createImageBitmap(file);} catch {}
      }
      if(!image){
        sourceURL = URL.createObjectURL(file);
        image = new Image();image.src=sourceURL;await image.decode();
      }
      const width=image.width,height=image.height,scale=Math.min(1,320/Math.max(width,height));
      const canvas=document.createElement('canvas');
      canvas.width=Math.max(1,Math.round(width*scale));canvas.height=Math.max(1,Math.round(height*scale));
      const context=canvas.getContext('2d',{alpha:false});
      context.fillStyle='#f4f4ee';context.fillRect(0,0,canvas.width,canvas.height);
      context.drawImage(image,0,0,canvas.width,canvas.height);
      const samples=context.getImageData(0,0,canvas.width,canvas.height).data;
      let red=0,blue=0,light=0,squared=0,n=0;
      for(let i=0;i<samples.length;i+=64){
        const lum=(samples[i]*.2126+samples[i+1]*.7152+samples[i+2]*.0722)/255;
        light+=lum;squared+=lum*lum;red+=samples[i];blue+=samples[i+2];n++;
      }
      const contrast=Math.sqrt(Math.max(0,squared/n-(light/n)**2));
      const palette=red-blue>n*14?'warm':blue-red>n*14?'cool':'neutral';
      const thumbnail=await new Promise(resolve=>canvas.toBlob(resolve,'image/jpeg',.79));
      return {width,height,thumbnail,contrast,palette};
    } finally {
      image?.close?.();if(sourceURL)URL.revokeObjectURL(sourceURL);
    }
  }
  async function fingerprint(file) {
    const digest=await crypto.subtle.digest('SHA-256',await file.arrayBuffer());
    return Array.from(new Uint8Array(digest),v=>v.toString(16).padStart(2,'0')).join('');
  }
  function queued() {
    return queue.length?queue.length+' files in the import queue.':'Choose files from your device or a connected provider.';
  }
  function renderQueue() {
    const node = panel();
    if(!node)return;
    const list = node.querySelector('[data-photo-queue]');
    const first=queue.slice(0,cap);
    list.innerHTML=first.map((job,index)=>'<li><span>'+clean(job.file.name)+(job.error?' · '+clean(job.error):'')+'</span>'+
      (catalog().identify(job.file.name,job.file.type)?.[0]==='image'&&!running?'<button class="quiet" type="button" data-photo-edit="'+index+'">'+(job.edit?'Adjust edits':'Crop / upscale')+'</button>':'')+
      (!running?'<button class="quiet" type="button" data-photo-remove="'+index+'">Remove</button>':'')+'</li>').join('');
    if(queue.length>cap)list.insertAdjacentHTML('beforeend','<li>Showing the first '+cap+' files of '+queue.length+'.</li>');
    node.querySelector('[data-photo-queue-box]').hidden=!queue.length;
    drawnQueue=first;
  }
  function editImage(index) {
    const job=drawnQueue?.[index], file=job?.file;
    const dialog = panel()?.querySelector('[data-photo-dialog]');
    if (!file || !dialog || typeof dialog.showModal !== 'function') return;
    const form = dialog.querySelector('form');
    const image = dialog.querySelector('img');
    const outline = dialog.querySelector('[data-crop-outline]');
    const url = URL.createObjectURL(file);
    image.src = url;
    function fill(values) {
      for (const key of ['left','top','width','height']) form.elements[key].value = values[key];
      form.elements.upscale.checked = values.scale === 4;
      sync();
    }
    function sync() {
      const read = (key,min,max) => Math.max(min,Math.min(max,Number(form.elements[key].value) || min));
      const left = read('left',0,99), top = read('top',0,99);
      const width = read('width',1,100-left), height = read('height',1,100-top);
      Object.assign(outline.style,{left:left+'%',top:top+'%',width:width+'%',height:height+'%'});
      return {left,top,width,height,scale:form.elements.upscale.checked?4:1};
    }
    form.oninput = sync;
    form.onsubmit = async event => {
      event.preventDefault();
      event.stopPropagation();
      const values=sync();
      const edit=Object.keys(full).every(key=>full[key]===values[key])?null:values;
      try{
        await catalog().saveJob({...job,edit,error:''});
        await loadQueue();
        dialog.close();
      }catch(error){displayProgress(error.message);}
    };
    dialog.querySelector('[data-crop-reset]').onclick = () => fill(full);
    dialog.querySelector('[data-crop-close]').onclick = () => dialog.close();
    dialog.addEventListener('close',() => { image.removeAttribute('src');URL.revokeObjectURL(url); },{once:true});
    fill(job.edit || full);
    dialog.showModal();
  }
  async function applyEdit(file, edit) {
    const image = await createImageBitmap(file);
    try {
      const x=Math.floor(image.width*edit.left/100),y=Math.floor(image.height*edit.top/100);
      const w=Math.max(1,Math.min(image.width-x,Math.round(image.width*edit.width/100)));
      const h=Math.max(1,Math.min(image.height-y,Math.round(image.height*edit.height/100)));
      const width=w*edit.scale,height=h*edit.scale;
      if(width>16384||height>16384||width*height>40000000)throw Error('Crop tighter or switch off 4× for this image.');
      const canvas=document.createElement('canvas');
      canvas.width=width;canvas.height=height;
      const context=canvas.getContext('2d');
      if(!context)throw Error('This device could not allocate the image.');
      context.imageSmoothingQuality='high';
      context.drawImage(image,x,y,w,h,0,0,width,height);
      return await new Promise((resolve,reject)=>canvas.toBlob(blob=>blob?resolve(blob):reject(Error('Image export failed.')),'image/webp',.92));
    } finally {image.close();}
  }
  async function loadQueue() {
    queue=await catalog().queue();
    renderQueue();
  }

  async function run() {
    if(running||!queue.length)return;
    running=true;paused=false;
    let added=0,duplicates=0,failed=0,withoutPreview=0;
    const process=async()=>{
      const jobs=await catalog().queue();
      for(const [i,job] of jobs.entries()){
        if(paused)break;
        displayProgress('Importing '+(i+1)+' of '+jobs.length+' · '+job.file.name);
        try{
          const edited=job.edit?await applyEdit(job.file,job.edit):null;
          const item=await catalog().ingest(job.file,{album:job.album,keep:job.keep,preview,edited,
            edit:job.edit,job:job.id});
          if(item.duplicate)duplicates++;else added++;
          if(item.kind==='image'&&!item.preview)withoutPreview++;
        }catch(error){
          failed++;
          if(error.name==='QuotaExceededError'){
            paused=true;
            displayProgress('Storage is full. Free space and resume the saved queue.');
            break;
          }
          await catalog().saveJob({...job,error:error.message||'Could not read this file.'});
        }
      }
    };
    try{
      renderQueue();
      if(navigator.locks?.request)await navigator.locks.request('imag3-catalog-imports',process);
      else await process();
      queueStatus=(paused?'Paused · ':'')+added+' added · '+duplicates+' exact matches · '+failed+' failed'+
        (withoutPreview?' · '+withoutPreview+' without image previews':'')+'.';
      if(failed)queueStatus+=' Open the queue to review failures, then retry.';
    }catch(error){queueStatus=error.message||'Import interrupted. Your queue is saved.';}
    finally{
      running=false;offset=0;
      try{await loadQueue();}catch(error){queueStatus=error.message;}
      displayProgress();void render();
    }
  }

  function mount(items) {
    albums=items;
    const node=panel();
    if(!node){clearURLs();return;}
    node.querySelector('[data-photo-album]').innerHTML=albumOptions('Unassigned');
    node.querySelector('[data-photo-album]').value=albumId;
    node.querySelector('[data-photo-originals]').checked=keepOriginals;
    node.querySelector('[data-photo-review-queue]').checked=reviewQueue;
    node.querySelector('[data-catalog-filter=album]').innerHTML=albumOptions('All albums');
    node.querySelector('[data-catalog-target]').innerHTML=albumOptions('Choose album');
    for(const input of node.querySelectorAll('[data-catalog-filter]')){
      if(input.type==='checkbox')input.checked=filter[input.dataset.catalogFilter];
      else input.value=filter[input.dataset.catalogFilter];
    }
    displayProgress(running?'Import is running…':queueStatus||queued());
    loadQueue().then(()=>displayProgress()).catch(error=>displayProgress(error.message));
    void render();
  }

  function targetAlbum(id) {
    albumId=String(id);
    const picker=panel()?.querySelector('[data-photo-album]');
    if(picker)picker.value=albumId;
  }

  function browseAlbum(id) {
    window.Cockpit?.selectAlbum(String(id));
    filter.album=String(id);filter.kind='';filter.search='';filter.source='';filter.rights='';filter.duplicate=false;offset=0;
    const node=panel();
    if(node){
      for(const input of node.querySelectorAll('[data-catalog-filter]')){
        if(input.type==='checkbox')input.checked=false;
        else input.value=filter[input.dataset.catalogFilter];
      }
      void render();
      node.querySelector('[data-photo-count]').scrollIntoView({block:'start'});
    }
  }

  async function saveOriginal(hash,edited=false){
    try {
      const record=await catalog().get(hash);
      const blob=edited?record?.edited:await catalog().original(hash);
      if(!blob)throw Error('Relink the source or import a full original.');
      window.archiveDownload(edited?record.name.replace(/\.[^.]+$/,'')+(blob.type==='image/webp'?'.webp':'.png'):record.name,
        blob,blob.type||record.type||'application/octet-stream');
    }catch(error){displayProgress(error.message);}
  }

  function bind(root) {
    if(unsubscribeView)return;
    catalog().subscribe(()=>{if(panel()&&!running)void render();});
    root.addEventListener('input',event=>{
      if(event.target.dataset.catalogFilter!=='search')return;
      clearTimeout(searchTimer);
      filter.search=event.target.value;offset=0;
      searchTimer=setTimeout(render,120);
    });
    root.addEventListener('change',async event=>{
      const input=event.target;
      if(input.matches('[data-photo-album]')){albumId=input.value;window.Cockpit?.selectAlbum(albumId);return;}
      if(input.matches('[data-photo-originals]')){
        keepOriginals=input.checked;
        try{localStorage.setItem('imag3.intake.keep-originals',keepOriginals?'1':'0');}catch{}
        return;
      }
      if(input.matches('[data-photo-review-queue]')){
        reviewQueue=input.checked;
        try{localStorage.setItem('imag3.intake.review-queue',reviewQueue?'1':'0');}catch{}
        return;
      }
      if(input.hasAttribute('data-photo-select')){
        if(input.checked&&selection.size>=500){input.checked=false;displayProgress('Select up to 500 assets for a single album update.');}
        if(input.checked)selection.add(input.dataset.photoSelect);else selection.delete(input.dataset.photoSelect);
        showSelection();window.Cockpit?.receiveSelection('catalog',selection);return;
      }
      if(input.hasAttribute('data-catalog-target')){showSelection();return;}
      const key=input.dataset.catalogFilter;
      if(key){
        filter[key]=input.type==='checkbox'?input.checked:input.value;
        if(key==='album')window.Cockpit?.selectAlbum(filter.album);
        offset=0;void render();
        return;
      }
      if(input.id!=='photo-pick'||!input.files.length)return;
      const files=[...input.files];input.value='';
      try {
        if(!await catalog().enqueue(files,destination(albumId),keepOriginals))throw Error('The saved queue holds up to 500 files and 512 MiB. Import or remove items first.');
        if(albumId){
          filter.album=albumId;offset=0;
          const picker=panel()?.querySelector('[data-catalog-filter=album]');
          if(picker)picker.value=albumId;
        }
        await loadQueue();
        const queueBox=panel()?.querySelector('[data-photo-queue-box]');
        if(queueBox)queueBox.open=reviewQueue;
        displayProgress(queued());
        if(!reviewQueue)await run();
      }catch(error){displayProgress(error.message);}
    });
    root.addEventListener('click',async event=>{
      const button=event.target.closest('button');
      if(!button)return;
      try{
        if(button.hasAttribute('data-photo-wide-cancel'))button.closest('dialog').close();
        else if(button.hasAttribute('data-photo-review-website'))window.ArchiveNative.reviewCatalogPublication();
        else if(button.hasAttribute('data-photo-stage'))await stageForWebsite(button.dataset.photoStage,button);
        else if(button.hasAttribute('data-photo-inspect'))await inspect(button.dataset.photoInspect);
        else if(button.hasAttribute('data-catalog-close'))button.closest('dialog').close();
        else if(button.hasAttribute('data-catalog-add')){
          const album=destination(panel().querySelector('[data-catalog-target]').value);
          if(!album||!selection.size)return;
          const count=selection.size;
          await catalog().addToAlbum([...selection],album);
          selection.clear();showSelection();window.Cockpit?.receiveSelection('catalog',selection);
          displayProgress(count+' assets added to '+album.name+'.');void render();
        }else if(button.hasAttribute('data-catalog-clear')){selection.clear();showSelection();window.Cockpit?.receiveSelection('catalog',selection);void render();}
        else if(button.hasAttribute('data-catalog-show-archives')||button.hasAttribute('data-catalog-show-albums')){
          const detail=root.querySelector(button.hasAttribute('data-catalog-show-archives')?'[data-catalog-archives]':'[data-catalog-albums]');
          detail.open=true;detail.scrollIntoView({block:'start'});
        }
        else if(button.hasAttribute('data-photo-wide'))await wideEdit(button.dataset.photoWide);
        else if(button.hasAttribute('data-order-photo'))await window.WorkOrder.chooseAsset(button.dataset.orderPhoto);
        else if(button.hasAttribute('data-photo-studio'))await composePhoto(button.dataset.photoStudio);
        else if(button.hasAttribute('data-photo-original'))await saveOriginal(button.dataset.photoOriginal);
        else if(button.hasAttribute('data-photo-edit-save'))await saveOriginal(button.dataset.photoEditSave,true);
        else if(button.hasAttribute('data-photo-edit'))editImage(Number(button.dataset.photoEdit));
        else if(button.hasAttribute('data-photo-run'))await run();
        else if(button.hasAttribute('data-photo-pause')){paused=true;displayProgress('Pausing after the current file…');}
        else if(button.hasAttribute('data-photo-remove')&&!running){
          const job=drawnQueue?.[Number(button.dataset.photoRemove)];
          if(job)await catalog().removeJob(job.id);
          await loadQueue();displayProgress(queued());
        }else if(button.hasAttribute('data-photo-capture')){
          localStorage.setItem('imag3.catalog-camera-album',albumId);
          window.WorkOrder.capture('catalog');
        }else if(button.hasAttribute('data-photo-folder'))chooseFolder();
        else if(button.hasAttribute('data-photo-folder-rescan'))startFolderScan({album:destination(albumId),albumId,
          keep:keepOriginals,recursive:panel().querySelector('[data-photo-folder-subfolders]').checked});
        else if(button.hasAttribute('data-photo-review-rights'))window.RightsFoundry.reviewAlbum(filter.album);
        else if(button.hasAttribute('data-photo-curate')){
          const shell=root.querySelector('[data-curation="'+CSS.escape(filter.album)+'"]');
          if(shell){
            shell.closest('[data-catalog-albums]').open=true;
            shell.open=true;shell.scrollIntoView({block:'start'});
          }
        }else if(button.hasAttribute('data-photo-previous')){offset=Math.max(0,offset-pageSize);void render();}
        else if(button.hasAttribute('data-photo-next')){offset+=pageSize;void render();}
      }catch(error){displayProgress(error.message);}
    });
    unsubscribeView=true;
  }

  async function saveCurated(file,name,album,info){
    return (await catalog().ingest(file,{name,album,info,preview,keep:true})).hash;
  }

  async function importCapture(file,name){
    const id=localStorage.getItem('imag3.catalog-camera-album')||'';
    await saveCurated(file,name,destination(id)||'Camera');
    localStorage.removeItem('imag3.catalog-camera-album');
    browseAlbum(id);
    displayProgress('Capture added to the media catalog.');
  }

  return {getAsset:hash=>catalog().get(hash),savedOriginal:hash=>catalog().original(hash),saveCurated,preview,mount,bind,
    wideAssets,openForStudio,importCapture,browseAlbum,targetAlbum,folderSelected,folderScanned,markup: `
    <section class="card photo-intake" id="photo-intake">
      <h2>Add media</h2>
      <div class="photo-controls">
        <label class="field">Files or photos<input id="photo-pick" type="file" accept="image/*,video/*,audio/*,application/pdf,text/plain,.heic,.flac,.md,.csv" multiple></label>
        <label class="field">Import into album<select data-photo-album></select></label>
      </div>
      <div class="row">
        ${window.ArchiveNative?.openWorkOrderCamera?'<button class="quiet" type="button" data-photo-capture>Capture into catalog</button>':''}
        <button class="quiet" type="button" data-catalog-show-archives>ZIPs and Google Photos</button>
        <button class="quiet" type="button" data-catalog-show-albums>Manage albums</button>
      </div>
      ${window.ArchiveNative?.choosePhotoFolder?`<div class="row">
        <button class="quiet" type="button" data-photo-folder>Link photo folder</button>
        <button class="quiet" type="button" data-photo-folder-rescan disabled>Rescan linked folder</button>
        <label class="photo-option"><input type="checkbox" data-photo-folder-subfolders checked> Include subfolders</label>
      </div>`:''}
      <details><summary>Import settings</summary>
        <label class="photo-option"><input type="checkbox" data-photo-originals checked> Keep full photo originals</label>
        <label class="photo-option"><input type="checkbox" data-photo-review-queue> Review the queue before importing</label>
        <p class="small">Preview-only imports are useful for quick curation. Reimport an original later to use it in production.</p>
      </details>
      <div class="row"><button class="primary" type="button" data-photo-run>Import files</button><button class="quiet" type="button" data-photo-pause disabled>Pause</button></div>
      <p class="small photo-status" role="status" data-photo-progress></p>
      ${window.ArchiveNative?.reviewCatalogPublication?'<button type="button" class="quiet" data-photo-review-website hidden>Review website queue</button>':''}
      <details data-photo-queue-box hidden><summary>Import queue and edits</summary><ul class="intake-queue" data-photo-queue></ul></details>
      <dialog class="intake-editor" data-photo-dialog aria-label="Crop and upscale">
        <h2>Crop and upscale</h2><div class="intake-stage"><img alt="Crop preview"><div data-crop-outline></div></div>
        <form class="formgrid"><div class="intake-crop-fields">
          <label class="field">Left %<input name="left" type="number" min="0" max="99" required></label>
          <label class="field">Top %<input name="top" type="number" min="0" max="99" required></label>
          <label class="field">Width %<input name="width" type="number" min="1" max="100" required></label>
          <label class="field">Height %<input name="height" type="number" min="1" max="100" required></label>
        </div><label class="photo-option"><input name="upscale" type="checkbox"> Resize to 4× width and height</label>
        <div class="row"><button class="primary" type="submit">Use edits</button><button class="quiet" type="button" data-crop-reset>Reset</button><button class="quiet" type="button" data-crop-close>Cancel</button></div></form>
      </dialog>
      <h2>Media catalog</h2>
      <div class="photo-controls catalog-filters">
        <label class="field">Search names and tags<input type="search" data-catalog-filter="search"></label>
        <label class="field">Album<select data-catalog-filter="album"></select></label>
        <label class="field">Media type<select data-catalog-filter="kind"><option value="">All types</option><option value="image">Images</option><option value="video">Video</option><option value="audio">Audio</option><option value="document">PDFs</option><option value="text">Text</option></select></label>
        <label class="field">Originals<select data-catalog-filter="source"><option value="">All assets</option><option value="ready">Saved or linked original</option><option value="preview">Preview or edit only</option></select></label>
        <label class="field">Usage rights<select data-catalog-filter="rights"><option value="">Any status</option><option value="cleared">Cleared for pitches</option><option value="review">Review needed</option><option value="restricted">Restricted</option></select></label>
        <label class="field">Sort<select data-catalog-filter="sort"><option value="newest">Newest</option><option value="oldest">Oldest</option><option value="name">Name</option><option value="largest">Largest</option></select></label>
        <label class="photo-option"><input type="checkbox" data-catalog-filter="duplicate"> Exact matches only</label>
      </div>
      <div class="spread"><h3 data-photo-count>Loading catalog…</h3><div class="row"><button class="quiet" type="button" data-photo-review-rights disabled>Review album ownership</button><button class="quiet" type="button" data-photo-curate disabled>Curate selected album</button><button class="quiet" type="button" data-photo-previous>Previous</button><button class="quiet" type="button" data-photo-next>Next</button></div></div>
      <div class="row" data-catalog-selection hidden>
        <span role="status"></span><label class="field">Album<select data-catalog-target></select></label>
        <button type="button" class="primary" data-catalog-add>Add selected to album</button>
        <button type="button" class="quiet" data-catalog-clear>Clear selection</button>
      </div>
      <div class="photo-grid" data-photo-gallery></div>
      <dialog data-catalog-asset aria-label="Inspect media">
        <div class="spread"><h2></h2><button type="button" data-catalog-close>Close</button></div>
        <p class="small" data-catalog-asset-info></p><div data-catalog-asset-preview></div>
      </dialog>
      <dialog data-photo-wide-dialog aria-label="Wide Net asset metadata"><h3>Wide Net asset metadata</h3>
        <form class="formgrid">
          <label class="wide"><input type="checkbox" name="enabled"> Include this image in Wide Net matching</label>
          <label class="field">Subjects and causes, comma separated<input name="subjects" maxlength="500"></label>
          <label class="field">Visual styles, comma separated<input name="styles" maxlength="500"></label>
          <label class="field">Medium<select name="lane"><option value="">Any / unspecified</option><option value="licensing">Photography</option><option value="design">Illustration and design</option><option value="video">Film and motion</option><option value="copy">Editorial</option><option value="landing">Web and exhibitions</option></select></label>
          <label class="field">Rights for pitches<select name="rights"><option value="">Review needed</option><option value="cleared">I can use this work in pitches</option><option value="restricted">Restricted</option></select></label>
          <label class="field">Clearance expires, if applicable<input name="rightsUntil" type="date"></label>
          <label class="field">Scope or rights notes<input name="rightsNotes" maxlength="500"></label>
          <div class="row wide"><button class="primary" type="submit">Save tags</button><button class="quiet" type="button" data-photo-wide-cancel>Cancel</button></div>
          <p class="small wide" role="status" data-photo-wide-status></p>
        </form>
      </dialog>
    </section>`};
})();
