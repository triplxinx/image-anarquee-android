'use strict';

window.RightsFoundry = (() => {
  const ledger=()=>window.RightsLedger;
  const escape=value=>String(value??'').replace(/[&<>"']/g,char=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
  const templates={grid:'Portfolio grid',contact:'Contact sheet',feature:'Single-column exhibition'};
  let albums=[], albumId='', activeId='', activeSource, deskRequest;
  const picker=(attr,options)=>'<select '+attr+'>'+Object.entries(options).map(([value,label])=>
    '<option value="'+escape(value)+'">'+escape(label)+'</option>').join('')+'</select>';
  const bulk=(prefix)=>'<button type="button" data-'+prefix+'-all>Select all matches</button><button type="button" data-'+prefix+'-none>Deselect all</button>';
  const statusOptions=()=>({'':'Any status',...ledger().labels,queued:'Queued for timestamp'});
  const button=(action,label)=>'<button type="button" data-rf-action="'+action+'">'+label+'</button>';
  function route(tab){if(location.hash==='#'+tab)window.render();else location.hash=tab;}
  function reviewAlbum(id=''){albumId=id;route('rights');}
  function openGallery({id,title,hashes,source}) {
    activeId=id;
    activeSource=source;
    deskRequest={id,title,hashes,source};
    route('website');
  }

  const reviewMarkup=()=>`<section class="card" data-rights-review>
    <h1>Ownership review</h1><p>Review catalog images before curation. Excluded images stay in your private catalog and are removed from curation and managed public galleries.</p>
    <div class="row">
      <label>Album ${picker('data-rf-album',Object.fromEntries([['','All albums'],...albums.map(album=>[album.id,album.name])]))}</label>
      <label>Status ${picker('data-rf-status',statusOptions())}</label>
      <label>Licensing ${picker('data-rf-license',{any:'Any',yes:'Under consideration',no:'Outside consideration'})}</label>
      <a href="#albums">Back to Media Intake</a>${button('curate','Curate this album')}
    </div>
    <div class="row">${bulk('rf')}<span data-rf-count></span></div>
    <div class="row">
      ${button('review','Mark ownership reviewed')}${button('exclude','Exclude from use')}${button('restore','Restore to unverified')}
      ${button('consider','Consider for licensing')}${button('unconsider','Clear licensing flag')}
      ${button('queue','Queue timestamp')}${button('unqueue','Clear timestamp flag')}
    </div>
    <p role="status" data-rf-message></p>
    <div class="photo-grid" data-rf-grid></div>
    <div class="row">${button('previous','Previous')}${button('next','Next')}</div>
    <details class="card"><summary>Timestamp and registration evidence</summary>
      <p>Timestamping is optional. The calendar receives a commitment to the manifest. A Bitcoin timestamp records earlier existence. A Copyright Office registration is recorded separately.</p>
      <div class="row">${button('stamp','Submit selected for timestamping')}${button('stamp-queue','Submit queued images in this view')}</div>
      <form data-rf-registration class="formgrid">
        <label>Collection or work title <input name="title" maxlength="180" required></label>
        <label>Filing step ${picker('name="kind"',{prepared:'Prepare filing checklist',submitted:'Record filing receipt',registered:'Record issued registration'})}</label>
        <label>Filing route ${picker('name="filingRoute"',{unpublished:'Unpublished photographs',published:'Published photographs',other:'Other work or composite'})}</label>
        <label>Shared publication month, if published <input name="publicationMonth" type="month"></label>
        <label>Filing reference or registration number <input name="reference" maxlength="120"></label>
        <label>Issued date <input name="date" type="date"></label>
        <label>Issued certificate <input name="certificate" type="file" accept="application/pdf,image/png,image/jpeg"></label>
        <button type="submit">Save filing record for selected images</button>
        <a href="https://www.copyright.gov/registration/" target="_blank" rel="noopener">Open U.S. Copyright Office filing</a>
      </form>
      <div data-rf-evidence></div>
    </details>
  </section>`;

  async function mountReview(root,items) {
    albums=items;
    const view=root.querySelector('[data-rights-review]');
    if(!view)return;
    const q=s=>view.querySelector(s), chosen=ledger().selection();
    q('[data-rf-album]').innerHTML='<option value="">All albums</option>'+items.map(a=>'<option value="'+escape(a.id)+'">'+escape(a.name)+'</option>').join('');
    q('[data-rf-album]').value=albumId;
    let page=0, matches=[], busy=false, revision=0, urls=[];
    const report=msg=>{q('[data-rf-message]').textContent=msg;};
    const count=()=>{q('[data-rf-count]').textContent=chosen.size()+' selected · '+matches.length+' matching';};
    function release(){for(const url of urls)URL.revokeObjectURL(url);urls=[];}
    const matchFilter=asset=>ledger().matches(asset,q('[data-rf-status]').value)&&
      (q('[data-rf-license]').value==='any'||ledger().state(asset).considering===(q('[data-rf-license]').value==='yes'));
    async function render(){
      const ticket=++revision;
      const {records}=await MediaCatalog.query({kind:'image',album:items.find(a=>a.id===albumId),limit:Number.MAX_SAFE_INTEGER});
      if(ticket!==revision||!view.isConnected)return;
      matches=records.filter(matchFilter);
      page=Math.max(0,Math.min(page,Math.ceil(matches.length/24)-1));
      const rows=matches.slice(page*24,page*24+24);
      const thumbs=await Promise.all(rows.map(row=>row.preview?MediaCatalog.get(row.hash):null));
      if(ticket!==revision||!view.isConnected)return;
      release();
      q('[data-rf-grid]').innerHTML=rows.map((row,index)=>{
        const photo=thumbs[index]?.thumbnail;
        const url=photo?URL.createObjectURL(photo):'';
        if(url)urls.push(url);
        return '<figure class="photo-record"><label class="photo-option"><input type="checkbox" data-rf-pick="'+escape(row.hash)+'" '+(chosen.has(row.hash)?'checked':'')+'> Select</label>'+
          (url?'<img loading="lazy" src="'+url+'" alt="">':'')+'<figcaption><strong>'+escape(row.name)+'</strong><small>'+
          escape(ledger().badges(row).join(' · '))+'</small><details><summary>Review history</summary><ul>'+
          (row.review?.history||[]).map(item=>'<li>'+escape(item.label+' · '+new Date(item.date).toLocaleString())+'</li>').join('')+
          '</ul></details></figcaption></figure>';
      }).join('')||'<p>No matching images.</p>';
      q('[data-rf-action=previous]').disabled=page===0;
      q('[data-rf-action=next]').disabled=(page+1)*24>=matches.length;
      q('[data-rf-action=curate]').disabled=!items.some(a=>a.id===albumId);
      count();
    }
    window.addEventListener('hashchange',release,{once:true});
    async function evidence(){
      const records=(await ledger().list()).sort((a,b)=>b.created.localeCompare(a.created));
      q('[data-rf-evidence]').innerHTML=records.map(row=>{
        const buttons=row.kind==='timestamp'
          ?button('manifest','Download manifest')+(row.receipt?button('receipt','Download .ots'):'')+
          (row.state!=='verified'?button('check',row.receipt?'Upgrade and verify':'Retry submission')+
          '<label>Import matching .ots <input type=file accept=".ots,application/octet-stream" data-rf-ots></label>':'')
          :button('filing','Download filing checklist')+(row.state==='prepared'&&row.filingRoute!=='other'?button('deposit','Export photo deposit')+
            button('worksheet','Export title-list worksheet'):'')+(row.certificate?button('certificate','Download certificate'):'');
        const state=row.state==='retry'?'Awaiting receipt':row.state==='pending'?'Pending Bitcoin attestation':
          row.state==='verified'?'Verified against explorer · Bitcoin block '+row.bitcoin.height:row.state;
        return '<article data-evidence-id="'+escape(row.id)+'"><h3>'+escape(row.title||(row.kind==='timestamp'?'Timestamp batch':'Registration'))+
          '</h3><p>'+escape(state+' · '+row.hashes.length+' images · '+new Date(row.created).toLocaleString())+'</p><div class="row">'+buttons+'</div></article>';
      }).join('');
    }
    async function operate(fn){
      if(busy)return;busy=true;view.setAttribute('aria-busy','true');
      try{await fn();await render();await evidence();}
      catch(error){report(error.message);await evidence().catch(()=>{});}
      finally{busy=false;view.removeAttribute('aria-busy');}
    }
    view.onchange=event=>{
      const input=event.target;
      if(input.matches('[data-rf-pick]')){chosen.set(input.dataset.rfPick,input.checked);count();}
      else if(input.matches('[data-rf-album],[data-rf-status],[data-rf-license]')){
        albumId=q('[data-rf-album]').value;page=0;chosen.clear();void render().catch(e=>report(e.message));
      }else if(input.matches('[data-rf-ots]')&&input.files.length){
        const id=input.closest('[data-evidence-id]').dataset.evidenceId,file=input.files[0];
        void operate(async()=>{const result=await ledger().importReceipt(await ledger().get(id),file);report('Timestamp '+result.state+'.');});
      }
    };
    const actions={
      review:[{decision:'reviewed'},'Ownership marked reviewed'],
      exclude:[{decision:'excluded',considering:false,timestampQueued:false},'Excluded from curation and managed public galleries'],
      restore:[{decision:'unverified'},'Restored to ownership review'],
      consider:[{considering:true},'Flagged for licensing consideration'],
      unconsider:[{considering:false},'Licensing consideration cleared'],
      queue:[{timestampQueued:true},'Queued for timestamping'],
      unqueue:[{timestampQueued:false},'Removed from timestamp queue']
    };
    view.onclick=event=>{
      const target=event.target.closest('button');
      if(!target||busy)return;
      if(target.hasAttribute('data-rf-all')){chosen.all(matches.map(row=>row.hash));void render();return;}
      if(target.hasAttribute('data-rf-none')){chosen.clear();void render();return;}
      const action=target.dataset.rfAction;
      if(action==='previous'||action==='next'){page+=action==='previous'?-1:1;void render();return;}
      if(action==='curate'&&albumId){window.openWorkspaceSetting('albums','[data-curation="'+CSS.escape(albumId)+'"] summary');return;}
      if(!action)return;
      void operate(async()=>{
        const id=target.closest('[data-evidence-id]')?.dataset.evidenceId;
        if(id){
          const record=await ledger().get(id);
          if(action==='check'){report('Checking calendar and Bitcoin evidence…');const result=await ledger().runTimestamp(record);report('Timestamp '+result.state+'.');}
          if(action==='manifest')window.archiveDownload(record.id+'.json',record.manifest,'application/json');
          if(action==='receipt')window.archiveDownload(record.id+'.json.ots',record.receipt,'application/octet-stream');
          if(action==='certificate')window.archiveDownload(record.certificate.name,record.certificate,record.certificate.type);
          if(action==='deposit'||action==='worksheet'){
            const packet=await ledger().photoDeposit(record);
            if(action==='deposit')await CurationManufacture.save({name:record.id+'-photo-deposit.zip',blob:packet.zip});
            else window.archiveDownload(record.id+'-title-list-worksheet.csv',packet.worksheet,'text/csv;charset=utf-8');
            report('Use the worksheet with the official title-list template before filing.');
          }
          if(action==='filing'){
            const checklist={title:record.title,filingState:record.state,reference:record.reference,assets:record.assets,
              next:['Confirm authorship, claimant, publication status and filing eligibility.',
                'Prepare the matching deposit and the Copyright Office title list.',
                'Review the fee in the official portal before submitting.']};
            window.archiveDownload(record.id+'-filing-checklist.json',JSON.stringify(checklist,null,2),'application/json');
          }
          return;
        }
        const hashes=action==='stamp-queue'?matches.filter(row=>ledger().state(row).queued).map(row=>row.hash):chosen.values();
        if(!hashes.length)throw Error('Select images first.');
        if(actions[action]){
          if(action==='restore'||action==='review'){
            const allowed=(await Promise.all(hashes.map(hash=>MediaCatalog.metadata(hash)))).filter(Boolean);
            if(action==='review'&&allowed.some(row=>ledger().state(row).excluded))
              throw Error('Restore excluded images to unverified before confirming ownership.');
          }
          if(action==='exclude'&&!confirm('Exclude '+hashes.length+' images from curation and hide them in managed public galleries?'))return;
          await ledger().review(hashes,...actions[action]);report(actions[action][1]+' · '+hashes.length+' images.');
        }else if(action==='stamp'||action==='stamp-queue'){
          report('Preparing and submitting the private manifest commitment…');
          const result=await ledger().stamp(hashes);
          report('Timestamp receipt saved for '+result.hashes.length+' images. Use Upgrade and verify when an attestation is available.');
        }
      });
    };
    q('[data-rf-registration]').onsubmit=event=>{
      event.preventDefault();event.stopPropagation();
      const data=new FormData(event.currentTarget);
      void operate(async()=>{
        await ledger().registration(chosen.values(),Object.fromEntries(data));
        report('Registration record saved. Keep the covered image list with your evidence.');
      });
    };
    try{await render();await evidence();}catch(error){report(error.message);}
  }

  const websiteMarkup=()=>`<section class="card" data-rights-website>
    <h1>Website Studio</h1>
    <nav class="row" aria-label="Website configuration">
      <button type="button" data-wf-layer="connections">1. Connections</button>
      <button type="button" data-wf-layer="content">2. Content &amp; access</button>
      <button type="button" data-wf-layer="design">3. Design &amp; revisions</button>
      <button type="button" data-wf-layer="release">4. Preview &amp; release</button>
    </nav>
    <p data-wf-message role="status"></p>
    <section data-wf-view="connections">
      <h2>Hosting and routes</h2>
      <p>Use 777 Hosting to initialize a website, check the local server, or connect your tunnel. Managed galleries use stable addresses under /collections/.</p>
      <div class="row"><button data-wf-native="open777Setup" type="button">Hosting setup</button>
      <button data-wf-native="open777Studio" type="button">Open website host</button>
      <a href="https://777.xxxink.xyz/" target="_blank" rel="noopener">Live 777 website</a></div>
    </section>
    <section data-wf-view="content">
      <h2>Connect a collection</h2>
      <label>Saved gallery <select data-wf-existing></select></label>
      <label>Source album <select data-wf-album></select></label>
      <div class="row"><button type="button" data-wf-new>Start from album</button>
      <button type="button" data-wf-return>Return to linked source</button>
      <a href="#workdesk">Workdesk projects and pitches</a><a href="#rights">Ownership review</a></div>
      <div data-wf-policy hidden>
        <div class="row"><label>Ownership or evidence ${picker('data-wf-status',statusOptions())}</label>
          <label>Licensing ${picker('data-wf-license',{any:'Any',yes:'Under consideration',no:'Outside consideration'})}</label>
        </div>
        <div class="row">${bulk('wf')}<button type="button" data-wf-show>Show selected</button><button type="button" data-wf-hide>Hide selected</button>
          <span data-wf-count></span></div>
        <div data-wf-images></div>
      </div>
    </section>
    <section data-wf-view="design" hidden>
      <h2>Draft design</h2>
      <label>Gallery title <input data-wf-title maxlength="120"></label>
      <label>Template ${picker('data-wf-template',templates)}</label>
      <div class="row"><button type="button" data-wf-save>Save draft</button>
        <button type="button" data-wf-native="openWebsiteFoundry">Open visual homepage Foundry</button></div>
    </section>
    <section data-wf-view="release" hidden>
      <h2>Review and publish</h2><p data-wf-release-status></p>
      <div class="row"><button type="button" data-wf-preview>Preview draft</button><button type="button" data-wf-publish>Publish reviewed draft</button>
        <button type="button" data-wf-revert>Revert to last checkpoint</button><button type="button" data-wf-checkpoint>Preview last checkpoint</button><button type="button" data-wf-rebase>Sync draft with live checkpoint</button>
        <a data-wf-live hidden target="_blank" rel="noopener">Open live gallery</a></div>
      <div data-wf-preview-output></div>
    </section>
  </section>`;

  async function lineage(asset) {
    const ancestry=[], visited=new Set([asset.hash]);
    const parents=row=>[row?.parentHash,...(row?.sourceHashes||[])].filter(Boolean);
    const pending=parents(asset);
    while(pending.length){
      const hash=pending.pop();
      if(visited.has(hash))continue;
      if(!/^[a-f0-9]{64}$/.test(hash)||ancestry.length>=32)throw Error('Review the image lineage before publishing '+asset.name+'.');
      visited.add(hash);ancestry.push(hash);
      pending.push(...parents(await MediaCatalog.metadata(hash)));
    }
    return ancestry;
  }

  async function mountWebsite(root,items) {
    albums=items;
    const view=root.querySelector('[data-rights-website]');
    if(!view)return;
    const q=s=>view.querySelector(s), admin=ledger().admin, report=msg=>{q('[data-wf-message]').textContent=msg;};
    let draft, release={}, chosen=ledger().selection(), assets=new Map(), matching=[], previewVersion='', busy=false;
    const bridge=Boolean(window.ArchiveNative?.managedGallery);
    const layer=name=>{for(const section of view.querySelectorAll('[data-wf-view]'))section.hidden=section.dataset.wfView!==name;
      for(const button of view.querySelectorAll('[data-wf-layer]'))button.setAttribute('aria-pressed',String(button.dataset.wfLayer===name));};
    layer('content');
    q('[data-wf-album]').innerHTML='<option value="">Choose an album</option>'+items.map(a=>'<option value="'+escape(a.id)+'">'+escape(a.name)+'</option>').join('');
    const current=()=>({id:activeId});
    function loadMenu(){
      const galleries=bridge?admin('list').galleries:[];
      q('[data-wf-existing]').innerHTML='<option value="">Choose a saved gallery</option>'+
        galleries.map(item=>'<option value="'+escape(item.id)+'">'+escape(item.title)+(item.live?' · live':' · draft')+'</option>').join('');
      q('[data-wf-existing]').value=activeId;
    }
    async function refreshAssetStates(){
      assets=new Map();
      for(const photo of draft.photos){
        const record=await MediaCatalog.metadata(photo.hash);
        if(!record){photo.blocked=true;continue;}
        assets.set(photo.hash,record);
        photo.status=ledger().status(record)==='excluded'?'unverified':ledger().status(record);
        photo.considering=ledger().state(record).considering;
        try{await MediaCatalog.assertRights(record);photo.ancestry=await lineage(record);photo.blocked=false;}
        catch{photo.blocked=true;}
      }
    }
    function display(){
      q('[data-wf-policy]').hidden=!draft;
      if(!draft)return;
      const status=q('[data-wf-status]').value, licensing=q('[data-wf-license]').value;
      matching=draft.photos.filter(photo=>{
        const record=assets.get(photo.hash);
        return (!status||(record&&ledger().matches(record,status)))&&(licensing==='any'||photo.considering===(licensing==='yes'));
      });
      q('[data-wf-title]').value=draft.title;
      q('[data-wf-template]').value=draft.template;
      q('[data-wf-images]').innerHTML=matching.map(photo=>{
        const record=assets.get(photo.hash);
        return '<label class="wf-item"><input type=checkbox data-wf-pick="'+escape(photo.hash)+'" '+(chosen.has(photo.hash)?'checked':'')+'> <span>'+
          escape(record?.name||photo.name)+'<small>'+escape((record?ledger().badges(record).join(' · '):'Asset unavailable')+
          ' · '+(photo.blocked?'Blocked':photo.selected?'Will show':'Hidden'))+'</small></span></label><label class="field">Public caption<input maxlength="180" data-wf-caption="'+escape(photo.hash)+'" value="'+escape(photo.name)+'"></label>';
      }).join('');
      q('[data-wf-count]').textContent=chosen.size()+' selected · '+matching.length+' matches';
      q('[data-wf-release-status]').textContent=(release.live?'Live release exists. ':'Gallery is private. ')+
        (release.draft?.expected!==undefined&&release.draft.expected!==(release.revision||'')?'Live changed. Sync the draft first.':'Preview before publishing.');
      const live=q('[data-wf-live]');live.hidden=!release.live;
      live.href='https://777.xxxink.xyz/collections/'+encodeURIComponent(activeId)+'/';
      q('[data-wf-publish]').disabled=!bridge||!previewVersion;
      q('[data-wf-revert]').disabled=!bridge||!Object.hasOwn(release,'previous');
      q('[data-wf-checkpoint]').disabled=!bridge||!release.previous;
    }
    async function select(request){
      activeId=request.id;
      chosen=ledger().selection();
      release=bridge?admin('read',current()):{};
      const saved=release.draft?.photos?release.draft:null;
      const source=request.source||saved?.source;
      activeSource=source;
      if(request.hashes){
        const prior=new Map((saved?.photos||[]).map(photo=>[photo.hash,photo]));
        const photos=[], keys=[...new Set(request.hashes)].filter(key=>/^[a-f0-9]{64}$/.test(key));
        if(keys.length>120)throw Error('Use a curated shortlist of up to 120 images for this gallery.');
        for(const hash of keys){
          const record=await MediaCatalog.metadata(hash);
          if(!record)continue;
          photos.push(prior.get(hash)||{hash,name:'Image '+String(photos.length+1).padStart(2,'0'),
            selected:ledger().state(record).reviewed||ledger().state(record).registered});
        }
        if(!photos.length)throw Error('This gallery needs at least one catalog image with an exact file hash.');
        draft={title:saved?.title||request.title,template:saved?.template||'grid',photos};
      }else {
        if(!saved)throw Error('No managed draft is saved for this gallery.');
        draft=saved;
      }
      await refreshAssetStates();previewVersion='';q('[data-wf-preview-output]').replaceChildren();loadMenu();display();
    }
    function requireDraft(){
      if(!draft)throw Error('Choose a source album or send a curated shortlist or work order to Website Studio.');
    }
    async function save(){
      requireDraft();
      draft.title=q('[data-wf-title]').value.trim();
      draft.template=q('[data-wf-template]').value;
      if(!draft.title)throw Error('Enter a gallery title.');
      await refreshAssetStates();
      if(bridge){
        release=admin('save',{...current(),source:activeSource,draft});
        draft=release.draft;loadMenu();
      }
      previewVersion='';display();
    }
    async function drawPreview(layout,stage){

      const output=q('[data-wf-preview-output]');
      output.replaceChildren();
      const title=document.createElement('h3');title.textContent=layout.title;output.append(title);
      const grid=document.createElement('div');grid.className='wf-preview '+layout.template;output.append(grid);
      for(const photo of layout.photos){
        if(!photo.selected||photo.blocked)continue;
        const original=await MediaCatalog.original(photo.hash);
        if(!original)throw Error('Reconnect the original for '+photo.name+'.');
        const blob=await AlbumCurator.proof(original,'Collection',{maxSide:800,quality:.74});
        const data=await new Promise((resolve,reject)=>{
          const reader=new FileReader();reader.onload=()=>resolve(reader.result);reader.onerror=()=>reject(reader.error);reader.readAsDataURL(blob);
        });
        if(stage&&bridge)admin('photo',{...current(),version:draft.version,hash:photo.hash,jpeg:data.split(',',2)[1]});
        const figure=document.createElement('figure'), image=document.createElement('img'), caption=document.createElement('figcaption');
        const url=URL.createObjectURL(blob);image.src=url;image.alt=photo.name;image.onload=image.onerror=()=>URL.revokeObjectURL(url);
        caption.textContent=photo.name;figure.append(image,caption);grid.append(figure);
      }
      if(!grid.children.length)grid.textContent='No images will be visible in this release.';
    }
    async function preview(){
      await save();await drawPreview(draft,true);
      previewVersion=bridge?draft.version:'browser-preview';display();
      report(bridge?'Preview ready. Publish to apply these visibility and design changes.':'Private browser preview ready. Open the Android build to publish.');
    }
    async function work(task){
      if(busy)return;busy=true;view.setAttribute('aria-busy','true');
      try{await task();}catch(error){report(error.message);}
      finally{busy=false;view.removeAttribute('aria-busy');}
    }
    view.onchange=event=>{
      const input=event.target;
      if(input.matches('[data-wf-pick]')){chosen.set(input.dataset.wfPick,input.checked);q('[data-wf-count]').textContent=chosen.size()+' selected · '+matching.length+' matches';}
      else if(input.matches('[data-wf-status],[data-wf-license]')){chosen.clear();display();}
      else if(input.matches('[data-wf-existing]')&&input.value)void work(()=>select({id:input.value}));
      else if(input.matches('[data-wf-caption]')){
        const photo=draft?.photos.find(item=>item.hash===input.dataset.wfCaption);
        if(photo)photo.name=input.value.trim();
        previewVersion='';display();
      }else if(input.matches('[data-wf-title],[data-wf-template]')){
        draft.title=q('[data-wf-title]').value;draft.template=q('[data-wf-template]').value;previewVersion='';display();
      }
    };
    view.onclick=event=>{
      const target=event.target.closest('button');
      if(!target||busy)return;
      if(target.dataset.wfLayer){layer(target.dataset.wfLayer);return;}
      if(target.dataset.wfNative){window.ArchiveNative?.[target.dataset.wfNative]?.();return;}
      void work(async()=>{
        if(target.hasAttribute('data-wf-new')){
          const album=items.find(a=>a.id===q('[data-wf-album]').value);
          if(!album)throw Error('Choose the source album.');
          const records=await MediaCatalog.albumPhotos(album);
          await select({id:'album-'+album.id,title:album.name,hashes:records.map(row=>row.hash),source:'album:'+album.id});
          report('Draft linked to '+album.name+'. Select images to show, then review the release.');
        }else if(target.hasAttribute('data-wf-return')){
          if(activeSource?.startsWith('order:'))window.ArchiveWorkdesk.focus(activeSource.slice(6));
          else if(activeSource?.startsWith('album:'))window.openWorkspaceSetting('albums','[data-curation="'+CSS.escape(activeSource.slice(6))+'"] summary');
          else route('albums');
        }else if(target.hasAttribute('data-wf-all')){chosen.all(matching.map(photo=>photo.hash));display();}
        else if(target.hasAttribute('data-wf-none')){chosen.clear();display();}
        else if(target.hasAttribute('data-wf-show')||target.hasAttribute('data-wf-hide')){
          requireDraft();const show=target.hasAttribute('data-wf-show');
          for(const photo of draft.photos)if(chosen.has(photo.hash)&&(!show||!photo.blocked))photo.selected=show;
          previewVersion='';display();report('Draft visibility changed. Preview and publish to update the public gallery.');
        }else if(target.hasAttribute('data-wf-save')){await save();report('Private draft saved.');}
        else if(target.hasAttribute('data-wf-preview'))await preview();
        else if(target.hasAttribute('data-wf-publish')){
          if(!previewVersion||!confirm('Publish the current reviewed gallery to your phone-hosted website?'))return;
          await refreshAssetStates();
          if(draft.photos.some(photo=>photo.selected&&photo.blocked))throw Error('A selected image is now blocked. Preview the updated draft before publishing.');
          release=admin('publish',{...current(),version:previewVersion});draft=release.draft;
          loadMenu();display();report('Gallery published to the phone host. Use Open live gallery to check public reachability.');
        }else if(target.hasAttribute('data-wf-checkpoint')){
          release=admin('read',current());
          if(!release.checkpoint)throw Error('There is no earlier gallery to preview.');
          previewVersion='';display();await drawPreview(release.checkpoint,false);
          report('Checkpoint preview. Use Revert to restore it.');
        }else if(target.hasAttribute('data-wf-revert')){
          if(!confirm('Restore the previous live release? Excluded assets stay suppressed.'))return;
          release=admin('revert',{...current(),revision:release.revision});previewVersion='';display();report('Previous live checkpoint restored.');
        }else if(target.hasAttribute('data-wf-rebase')){
          release=admin('rebase',current());draft=release.draft;previewVersion='';display();report('Draft synced. Preview it again before publishing.');
        }
      });
    };
    try {
      loadMenu();
      if(deskRequest){const request=deskRequest;deskRequest=null;await select(request);}
      else if(activeId&&bridge){await select({id:activeId});}
      if(!bridge)report('Gallery design is available here. Release controls run in the Android build.');
    }catch(error){report(error.message);}
  }

  return {reviewAlbum,openGallery,reviewMarkup,websiteMarkup,mountReview,mountWebsite};
})();
