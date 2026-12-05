'use strict';
window.TakeoutIntake=(()=>{
  const native=window.ArchiveNative;
  const device=typeof native?.chooseTakeoutZips==='function';
  const auto=typeof native?.chooseTakeoutFolder==='function';
  const takeoutUrl='https://takeout.google.com/settings/takeout/custom/photos';
  const handoff='777.takeout.return';
  let returning=false, scanPending=false, reviewPending=false, inspected=false, folderMessage='';
  const localFiles=new Map(), selection=new Map(), wanted=new Map(), imported=new Map();
  let mounted, files=[], found=[], report='', notes=[], busy=false, controller;
  const markup=()=>`<section class="card" id="takeout-intake">
    <h2>Whole albums</h2>
    <p>Choose the albums you want in Google Takeout and download all ZIP parts. Keep them together without extracting them.</p>
    <div class="row">
      <a class="quiet" href="${takeoutUrl}" target="_blank" rel="noopener" data-takeout-open>Open Google Photos Takeout</a>
      ${auto?'<button class="primary" type="button" data-takeout-search>Search for Google Takeout ZIPs</button><button class="quiet" type="button" data-takeout-folder hidden>Change folder</button>':''}
      ${device?'<button class="primary" type="button" data-takeout-link>Add Takeout or album ZIPs</button>':
        '<label class="field">Add Takeout or album ZIPs<input type="file" accept=".zip,application/zip" multiple data-takeout-files></label>'}
    </div>
    <p class="small">${device?'Keep linked ZIPs on your phone so iMAG3 can reopen originals later.':'Selected ZIP entries are copied into the private catalog.'}
      Albums and exact matches are added to the shared catalog.</p>
    ${auto?'<p class="small" data-takeout-folder-status role="status"></p>':''}
    <div data-takeout-archives></div>
    <p data-takeout-status role="status"></p>
    <ul class="small" data-takeout-notes></ul>
    <div data-takeout-albums></div>
    <div class="row" data-imported-albums></div>
  </section>`;

  function folderName(){
    try{return native?.takeoutFolderName?.()||'';}catch{return '';}
  }
  function openTakeout(){
    if(!native?.openPhotosTakeout){
      window.open(takeoutUrl,'_blank','noopener');
      return;
    }
    returning=true;
    try{localStorage.setItem(handoff,'1');}catch{}
    native.openPhotosTakeout();
  }
  function onForeground(){
    let fromTakeout=returning;
    try{
      fromTakeout||=localStorage.getItem(handoff)==='1';
      if(fromTakeout)localStorage.removeItem(handoff);
    }catch{}
    returning=false;
    if(fromTakeout){
      openWorkspaceSetting('albums','#takeout-intake');
      if(!folderName())tell('Tap Search for Google Takeout ZIPs to choose a folder, or add the downloaded ZIPs manually.');
    }
    if(folderName())searchFolder();
  }
  function searchFolder(){
    if(!auto)return;
    if(!folderName()){native.chooseTakeoutFolder();return;}
    if(scanPending)return;
    scanPending=native.scanTakeoutFolder();
    if(scanPending)folderMessage='Looking for completed Takeout ZIPs…';
    showFolder();
  }
  function showFolder(){
    if(!auto||!mounted)return;
    const name=folderName();
    mounted.querySelector('[data-takeout-folder]').hidden=!name;
    mounted.querySelector('[data-takeout-search]').disabled=scanPending;
    mounted.querySelector('[data-takeout-folder-status]').textContent=name
      ?'Linked folder: '+name+'. '+(folderMessage||'iMAG3 checks it when you return.')
      :'Choose a folder such as Documents/Google Takeout. Save or move the finished ZIPs into that folder.';
  }
  function watchFolderChanged(){
    showFolder();
    searchFolder();
  }
  function folderScanned({added=0,pending=0,unavailable=0,error}={}){
    scanPending=false;
    folderMessage=error||(added?added+' new Takeout ZIPs linked.':'No new completed Takeout ZIPs.')
      +(pending?' '+pending+' still downloading or incomplete.':'')
      +(unavailable?' '+unavailable+' could not be read.':'');
    files=getFiles();
    showFolder();
    if(added||(!inspected&&files.length&&!error)){
      reviewPending=true;
      inspectNewArchives();
      if(added&&!mounted)toast('Takeout ZIPs found. Open Album intake to review them.');
    }else show();
  }
  function inspectNewArchives(){
    if(reviewPending&&!busy){
      reviewPending=false;
      void inspect();
    }
  }

  function getFiles(){
    try{return device?AlbumSources.linkedFiles():[...localFiles.values()];}
    catch(error){notes=[error.message];return [];}
  }
  const id=file=>file.id||JSON.stringify([file.name,file.size,file.lastModified]);
  const selected=()=>files.filter(file=>selection.get(id(file))!==false);
  const tell=text=>{
    report=text;
    const status=mounted?.querySelector('[data-takeout-status]');
    if(status)status.textContent=text;
  };
  function makeButton(label,action,style='quiet'){
    const button=document.createElement('button');
    button.type='button';button.className=style;button.textContent=label;button.onclick=action;
    return button;
  }
  function checkbox(text,checked,change){
    const label=document.createElement('label');
    label.className='takeout-choice';
    const input=document.createElement('input');
    input.type='checkbox';input.checked=checked;input.disabled=busy;input.onchange=()=>change(input.checked);
    label.append(input,document.createTextNode(text));
    return label;
  }
  function show(){
    if(!mounted)return;
    const button=mounted.querySelector('[data-takeout-link],[data-takeout-files]');
    button.disabled=busy;
    const archives=mounted.querySelector('[data-takeout-archives]');
    archives.replaceChildren();
    for(const file of files){
      const row=document.createElement('div');row.className='takeout-archive';
      const key=id(file);
      row.append(checkbox(file.name,selection.get(key)!==false,checked=>{
        selection.set(key,checked);found=[];notes=[];tell('ZIP selection changed. Find albums to continue.');show();
      }));
      if(device){
        const remove=makeButton('Unlink',()=>{
          native.unlinkTakeoutZip(file.id);
          files=getFiles();found=[];notes=[];
          tell('ZIP unlinked. Indexed previews remain available.');show();
        });
        remove.disabled=busy;remove.setAttribute('aria-label','Unlink '+file.name);
        row.append(remove);
      }
      archives.append(row);
    }
    if(files.length){
      const find=makeButton('Find albums in selected ZIPs',inspect);
      find.disabled=busy||!selected().length;archives.append(find);
    }
    showFolder();
    tell(report);
    const messages=mounted.querySelector('[data-takeout-notes]');
    messages.replaceChildren(...notes.map(note=>{
      const item=document.createElement('li');item.textContent=note;return item;
    }));
    const results=mounted.querySelector('[data-takeout-albums]');
    results.replaceChildren();
    for(const album of found){
      const text=album.name+' · '+album.entries.length+' photos'+(album.skipped?' · '+album.skipped+' unsupported or oversized':'');
      if(album.entries.length)results.append(checkbox(text,wanted.get(album.key)===true,checked=>{
        wanted.set(album.key,checked);
        const submit=results.querySelector('[data-import-found]');
        if(submit)submit.disabled=!found.some(album=>wanted.get(album.key));
      }));
      else {
        const row=document.createElement('p');row.textContent=text;results.append(row);
      }
    }
    if(found.some(album=>album.entries.length)){
      const importButton=makeButton('Import selected albums',importAlbums,'primary');
      importButton.dataset.importFound='';
      importButton.disabled=busy||!found.some(album=>wanted.get(album.key));
      const all=makeButton('Select all albums',()=>{
        for(const album of found)if(album.entries.length)wanted.set(album.key,true);
        show();
      });
      all.disabled=busy;results.append(all,importButton);
    }
    const shortcuts=mounted.querySelector('[data-imported-albums]');
    shortcuts.replaceChildren(...[...imported.values()].map(album=>makeButton('Curate '+album.name,()=>{
      document.querySelector('[data-catalog-albums]')?.setAttribute('open','');
      openWorkspaceSetting('albums','[data-curation="'+CSS.escape(album.id)+'"] summary');
    })));
    if(controller){
      const stop=makeButton('Pause import',()=>{
        controller.abort();
        stop.disabled=true;
        tell('Finishing the current photo before pausing…');
      });
      stop.disabled=controller.signal.aborted;results.append(stop);
    }
  }
  async function inspect(){
    if(busy||!selected().length)return;
    busy=true;inspected=true;found=[];show();
    try{
      const result=await AlbumSources.discover(selected(),name=>tell('Reading the ZIP directory for '+name+'…'));
      found=result.albums;
      notes.push(...result.errors);
      const usable=found.filter(album=>album.entries.length);
      const keys=new Set(usable.map(album=>album.key));
      for(const key of wanted.keys())if(!keys.has(key))wanted.delete(key);
      if(usable.length===1)wanted.set(usable[0].key,true);
      tell(usable.length
        ?usable.length+' albums found. Folder names that match across selected Google Photos ZIPs are combined.'
        :'No supported media found in the selected ZIPs.');
    }catch(error){notes.push(error.message);tell('Could not read the selected ZIPs.');}
    finally{busy=false;show();inspectNewArchives();}
  }
  async function importAlbums(){
    const albums=found.filter(album=>wanted.get(album.key)===true);
    if(busy||!albums.length)return;
    busy=true;controller=new AbortController();show();
    const total={added:0,dupes:0,failed:0};
    try{
      for(const album of albums){
        if(controller.signal.aborted)break;
        try{
          const destination=takeoutAlbum(album);
          const result=await AlbumCurator.importTakeout(destination,album.entries,
            status=>tell(album.name+' · '+status),controller.signal);
          for(const key of Object.keys(total))total[key]+=result[key];
          notes.push(...result.errors);
          if(result.added||result.dupes)imported.set(destination.id,destination);
        }catch(error){notes.push(album.name+': '+error.message);}
      }
      tell((controller.signal.aborted?'Paused. Choose Import selected albums to continue. ':'Import finished. Browse the album or open its shortlist. ')+
        total.added+' new · '+total.dupes+' repeated · '+total.failed+' unreadable.');
    }finally{
      controller=null;busy=false;
      if(current()==='albums')render();else show();
      inspectNewArchives();
    }
  }
  function filesLinked(count,errors){
    files=getFiles();
    notes=errors;
    found=[];
    tell(count?count+' ZIPs linked. Reading album folders…':'No ZIPs linked.');
    if(count)void inspect();else show();
  }
  function mount(root){
    mounted=root.querySelector('#takeout-intake');
    if(!mounted)return;
    if(found.length||busy||report)mounted.closest('[data-catalog-archives]')?.setAttribute('open','');
    files=getFiles();
    if(auto){
      mounted.querySelector('[data-takeout-search]').onclick=searchFolder;
      mounted.querySelector('[data-takeout-folder]').onclick=()=>native.chooseTakeoutFolder();
    }
    if(native?.openPhotosTakeout)mounted.querySelector('[data-takeout-open]').onclick=event=>{
      event.preventDefault();openTakeout();
    };
    if(device)mounted.querySelector('[data-takeout-link]').onclick=()=>native.chooseTakeoutZips();
    else mounted.querySelector('[data-takeout-files]').onchange=event=>{
      for(const file of event.target.files)localFiles.set(id(file),file);
      event.target.value='';
      files=getFiles();notes=[];
      void inspect();
    };
    show();
  }
  if(auto)window.addEventListener('load',onForeground,{once:true});
  return {markup,mount,filesLinked,folderName,openTakeout,searchFolder,onForeground,watchFolderChanged,folderScanned};
})();
