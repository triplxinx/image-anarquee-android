'use strict';
window.AlbumCurator=(()=>{
  const android=location.hostname==='archive-launch-desk.internal';
  const sessions=new Map();
  let refreshOpenAlbums=()=>{};
  MediaCatalog.subscribe(()=>refreshOpenAlbums());
  const safe=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const keywords=s=>new Set(String(s).toLowerCase().match(/[\p{L}\p{N}]{3,}/gu)||[]);
  const session=id=>{
    if(!sessions.has(id))sessions.set(id,{rows:[],picks:[],busy:false,message:'Loading photos from the media catalog…'});
    return sessions.get(id);
  };
  let dbPromise;
  function database(){return dbPromise||=(new Promise((resolve,reject)=>{const q=indexedDB.open('777-curation-v1',1);q.onupgradeneeded=()=>{q.result.createObjectStore('rows',{keyPath:['album','key']});q.result.createObjectStore('settings',{keyPath:'album'});};q.onsuccess=()=>resolve(q.result);q.onerror=()=>reject(q.error); }));}
  async function store(name,mode,fn){const db=await database();return new Promise((resolve,reject)=>{const tx=db.transaction(name,mode),q=fn(tx.objectStore(name));tx.oncomplete=()=>resolve(q.result);tx.onabort=()=>reject(tx.error);tx.onerror=()=>reject(tx.error);});}
  const migrations=new Map();
  function persistRow(album,row){
    return store('rows','readwrite',t=>t.put({album:String(album),key:row.key,catalogHash:row.key,
      group:row.group,visualHash:row.visualHash,receipt:row.receipt,published:row.published}));
  }
  function persistSettings(album,s){return store('settings','readwrite',t=>t.put({album:String(album),brief:s.brief||'',limit:s.limit||12,genome:s.genome,deliverable:s.deliverable,lastError:s.lastError,niche:s.niche,picks:s.picks.map(p=>({key:p.row.key,chosen:p.chosen,score:p.score,reason:p.reason}))}));}
  async function migrateAlbum(album){
    const id=String(album.id);
    if(!migrations.has(id))migrations.set(id,(async()=>{
      const rows=await store('rows','readonly',t=>t.getAll(IDBKeyRange.bound([id,''],[id,'\uffff'])));
      for(const row of rows){
        if(row.catalogHash)continue;
        const key=await MediaCatalog.importLegacy(row,album);
        // Keep the old key as an alias for saved shortlists until their next save.
        await store('rows','readwrite',t=>t.put({album:id,key:row.key,catalogHash:key,group:row.group,
          visualHash:row.visualHash,receipt:row.receipt,published:row.published}));
      }
    })().catch(error=>{migrations.delete(id);throw error;}));
    return migrations.get(id);
  }
  async function migrate(albums){
    for(const album of albums)await migrateAlbum(album);
  }
  async function albumRows(album){
    await migrateAlbum(album);
    const id=String(album.id);
    const [records,annotations]=await Promise.all([
      MediaCatalog.albumPhotos(album),store('rows','readonly',t=>t.getAll(IDBKeyRange.bound([id,''],[id,'\uffff'])))
    ]);
    const metadata=new Map();
    for(const row of annotations){
      if(!metadata.has(row.catalogHash)||row.key===row.catalogHash)metadata.set(row.catalogHash,row);
    }
    return {rows:records.map(record=>{
      const annotation=metadata.get(record.hash);
      const group=annotation?.group||[record.palette,record.width>record.height*1.15?'landscape':
        record.height>record.width*1.15?'portrait':'square'].filter(Boolean).join(' ');
      return {key:record.hash,saved:record.hash,name:record.name,width:record.width,height:record.height,
        size:record.size,group,palette:record.palette,contrast:record.contrast,visualHash:annotation?.visualHash,
        subjects:record.wide?.subjects,styles:record.wide?.styles,receipt:annotation?.receipt,published:annotation?.published};
    }),aliases:new Map(annotations.map(row=>[row.key,row.catalogHash]))};
  }
  async function restore(album,s){
    if(s.restored)return;
    if(s.loading)return s.loading;
    s.loading=(async()=>{
      const [{rows,aliases},cfg]=await Promise.all([albumRows(album),store('settings','readonly',t=>t.get(String(album.id)))]);
      s.rows=rows;
      s.genome={...CurationGenome.defaults(),...cfg?.genome};
      s.deliverable={...DeliverableGenome.defaults(),...cfg?.deliverable};
      s.lastError=cfg?.lastError;s.niche=cfg?.niche;s.brief=cfg?.brief||'';s.limit=cfg?.limit||12;
      const byKey=new Map(rows.map(row=>[row.key,row]));
      s.picks=(cfg?.picks||[]).map(p=>({...p,row:byKey.get(aliases.get(p.key)||p.key)})).filter(p=>p.row);
      s.message=rows.length+' photos available from the media catalog.';
      s.restored=true;
    })();
    try{await s.loading;}finally{s.loading=null;}
  }

  async function loadPreviews(picks){
    for(const {row} of picks){
      if(!row.thumbnail)row.thumbnail=(await ArchiveIntake.getAsset(row.key))?.thumbnail;
    }
  }

  async function scanEntries(album,entries,report,signal){
    let added=0,failed=0,dupes=0;
    const errors=[];
    for(const [index,item] of entries.entries()){
      if(signal?.aborted)break;
      try{
        const blob=await item.blob(true);
        if(signal?.aborted)break;
        const result=await MediaCatalog.ingest(blob,{album,name:item.name,source:item.source,
          keep:!item.source?.archive,preview:ArchiveIntake.preview});
        if(result.duplicate)dupes++;else added++;
      }catch(error){
        if(error.name==='QuotaExceededError')throw Error('Device storage is full. Indexed files were saved. Free space and retry.');
        failed++;
        if(errors.length<5)errors.push(item.name+': '+error.message);
      }
      if((index+1)%10===0||index===entries.length-1)report('Indexed '+(index+1)+' of '+entries.length+'…');
    }
    return {added,failed,dupes,errors};
  }
  function scanSummary({added,failed,dupes,errors}){
    return added+' new · '+dupes+' exact matches · '+failed+' unreadable.'+(errors?.length?' '+errors.join(' · '):'');
  }
  async function importTakeout(album,entries,report,signal){
    const s=session(album.id);
    if(s.busy)throw Error('This album is already importing. Wait for it to finish, then retry.');
    s.busy=true;
    try{
      const result=await scanEntries(album,entries,report,signal);
      s.restored=false;
      await restore(album,s);
      s.message=scanSummary(result);
      return result;
    }finally{s.busy=false;}
  }
  function controls(a){
    return `<details class="curation" data-curation="${safe(a.id)}"><summary>Curate this album</summary>
      <p>Curate the images already in this album. Add files or import a ZIP from Media Intake to update the selection.</p>
      <label>Google Photos album link <input type="url" data-album-link placeholder="https://photos.app.goo.gl/…"></label><button type="button" data-open-album>Open album in Google Photos</button><button type="button" data-clear-scan>Clear shortlist</button>
      <fieldset data-fields>
      ${android?'':`<details data-google-setup><summary>Connect Google Photos directly</summary><label>Google OAuth web client ID <input data-client placeholder="…apps.googleusercontent.com"></label>
      <button type="button" data-google>Start Google selection</button></details>`}
      <label>Subject or buyer brief <input data-brief placeholder="e.g. Seattle night photography"></label>
      <label>Shortlist size <input data-limit type="number" value="12" min="1" max="60"></label>
      <details><summary>Curation Genome — experimental recomposition</summary><div data-genome></div><button type="button" data-mutate>Generate bespoke intersection</button><button type="button" data-genome-save>Save named template</button><button type="button" data-genome-load>Load named template</button><p data-concept></p></details><button type="button" data-cluster>Cluster visually similar photos</button><label>Similarity tolerance (0–16)<input type="number" data-distance min="0" max="16" value="8"></label><p data-cluster-result></p><button data-rank disabled>Curate</button></fieldset><a data-picker hidden target="_blank" rel="noopener">Choose photos in Google Photos ↗</a>
      <button data-cancel hidden>Cancel scan</button><p data-message role="status"></p><div data-picks></div>
      <div data-review hidden><details><summary>Manufacture selected deliverables</summary><label>Product title<input data-product-title maxlength="120"></label><label>Product format<select data-product-format><option value="html">Self-contained HTML exhibition</option><option value="contact-sheet">PNG contact sheet</option><option value="poster">PNG concept poster</option><option value="diptych">PNG diptych</option><option value="cover">PNG cover artwork</option></select></label><label>Source quality<select data-resolution><option value="preview">Fast thumbnail proof</option><option value="original">Original-source production draft</option></select></label><label><input type="checkbox" data-production-rights> I have permission to produce this deliverable.</label><details><summary>Deliverable Genome — layout and packaging</summary><div data-deliverable-settings></div></details><button type="button" data-preflight>Check production quality</button><pre data-qc role="status"></pre><button type="button" data-manufacture>Manufacture private deliverable</button><button type="button" data-diagnostics>Export troubleshooting report</button><button type="button" data-product-desk>Send concept and evidence to Workdesk</button></details><details><summary>Commercial niche validation</summary><label>Exact Wikipedia topic (optional)<input data-topic maxlength="180"></label><button type="button" data-validate>Check live topic evidence and verified leads</button><div data-niche-results></div></details><button data-save>Accept &amp; save selected originals</button>
      <label><input type="checkbox" data-rights> I have permission to publish these selected previews.</label>
      ${android?'<p>Approved watermarked previews publish directly to your 777 website storage.</p>':''}
      <button data-publish>Stage approved watermarked proofs in website gallery</button><button type="button" data-verify-gallery>Verify staged gallery links</button><div data-gallery-receipts role="status"></div></div></details>`;
  }
  function rank(rows,brief,titles,limit){
    const terms=keywords(brief), demand=keywords(titles.join(' '));
    const candidates=rows.map(row=>{
      const words=[...keywords(row.name.replace(/\.[^.]+$/,''))];
      const subject=words.filter(w=>terms.has(w)),market=words.filter(w=>demand.has(w));
      const quality=Math.min(4,Math.log2(1+row.width*row.height/1e6));
      return {row,score:quality+Math.min(1,row.contrast*3)+subject.length*5+market.length*2,reason:[row.width+' × '+row.height,row.palette+' palette',...subject.map(w=>'brief: '+w),...market.map(w=>'demand: '+w)].join(' · ')};
    }).sort((a,b)=>b.score-a.score||a.row.name.localeCompare(b.row.name));
    const kept=[],groups=new Map();
    while(candidates.length&&kept.length<limit){
      let best=0,score=-Infinity;
      for(let j=0;j<candidates.length;j++){
        const c=candidates[j],adjusted=c.score-(groups.get(c.row.group)||0)*1.3;
        if(adjusted>score){best=j;score=adjusted;}
      }
      const c=candidates.splice(best,1)[0];groups.set(c.row.group,(groups.get(c.row.group)||0)+1);
      kept.push({...c,chosen:true});
    }
    return kept;
  }
  async function proof(blob,title){
    const bmp=await createImageBitmap(blob);
    try{
      const factor=Math.min(1,1000/Math.max(bmp.width,bmp.height)),canvas=document.createElement('canvas');
      canvas.width=Math.max(1,Math.round(bmp.width*factor));canvas.height=Math.max(1,Math.round(bmp.height*factor));
      const ctx=canvas.getContext('2d');ctx.drawImage(bmp,0,0,canvas.width,canvas.height);
      const h=Math.max(14,Math.round(canvas.height*.065));ctx.fillStyle='#101010df';ctx.fillRect(0,canvas.height-h,canvas.width,h);
      ctx.fillStyle='#fff';ctx.font='bold '+Math.round(h*.57)+'px sans-serif';ctx.fillText('XXX!NK  /  PREVIEW  /  '+title,4,canvas.height-h*.25,canvas.width-8);
      return await new Promise((ok,fail)=>canvas.toBlob(b=>b?ok(b):fail(Error('Proof creation failed.')),'image/jpeg',.82));
    } finally {bmp.close();}
  }
  function mount(view,albums){
    const live=[];
    refreshOpenAlbums=()=>{for(const refresh of live)refresh();};
    for(const root of view.querySelectorAll('[data-curation]')){
      const a=albums.find(x=>String(x.id)===root.dataset.curation),s=session(a.id),q=k=>root.querySelector('[data-'+k+']');
      const report=msg=>{s.message=msg;q('message').textContent=msg;};
      const locks=new Set();
      function genomeUI(){
        const g=s.genome||=CurationGenome.defaults(),box=q('genome');box.replaceChildren();
        const add=(label,node)=>{const l=document.createElement('label');l.textContent=label+' ';l.append(node);box.append(l,document.createElement('br'));};
        const preset=document.createElement('select');preset.add(new Option('Choose a starting template',''));CurationGenome.presets.forEach((p,i)=>preset.add(new Option(p[0],String(i))));preset.onchange=()=>{if(preset.value==='')return;s.genome=CurationGenome.preset(Number(preset.value));genomeUI();persistSettings(a.id,s).catch(e=>report(e.message));};add('Starting template',preset);
        function change(k,v){g[k]=v;q('concept').textContent=CurationGenome.describe(g);persistSettings(a.id,s).catch(e=>report(e.message));}
        for(const [k,values] of Object.entries(CurationGenome.axes)){const input=document.createElement('input'),list=document.createElement('datalist'),id='genome-'+a.id+'-'+k;list.id=id;for(const v of values)list.append(new Option(v,v));input.setAttribute('list',id);input.value=g[k]||'';input.onchange=()=>change(k,input.value);add(k,input);box.append(list);const lock=document.createElement('input');lock.type='checkbox';lock.checked=locks.has(k);lock.onchange=()=>lock.checked?locks.add(k):locks.delete(k);add('Lock '+k,lock);}
        const palette=document.createElement('select');for(const v of ['any','warm','cool','neutral'])palette.add(new Option(v,v));palette.value=g.palette;palette.onchange=()=>change('palette',palette.value);add('Palette',palette);
        for(const k of ['contrast','diversity','quality','relevance','market','experiment']){const i=document.createElement('input');i.type='range';i.min=0;i.max=1;i.step=.05;i.value=g[k];i.onchange=()=>change(k,Number(i.value));add(k,i);}
        for(const k of ['include','exclude','custom']){const i=document.createElement('textarea');i.value=g[k]||'';i.maxLength=1000;i.onchange=()=>change(k,i.value);add(k,i);}
        q('concept').textContent=CurationGenome.describe(g);
      }
      q('mutate').onclick=()=>{s.genome=CurationGenome.mutate(s.genome||CurationGenome.defaults(),Date.now(),[...locks]);genomeUI();persistSettings(a.id,s).catch(e=>report(e.message));};
      q('genome-save').onclick=()=>{const name=prompt('Name this reusable template');if(!name?.trim())return;try{const all=JSON.parse(localStorage.getItem('777-genomes')||'{}');Object.defineProperty(all,name.trim().slice(0,100),{value:s.genome,enumerable:true,configurable:true,writable:true});localStorage.setItem('777-genomes',JSON.stringify(all));report('Template saved');}catch(e){report(e.message);}};
      q('genome-load').onclick=()=>{try{const all=JSON.parse(localStorage.getItem('777-genomes')||'{}'),name=prompt('Choose template: '+Object.keys(all).join(', '));if(name&&Object.hasOwn(all,name)){s.genome={...CurationGenome.defaults(),...all[name]};genomeUI();persistSettings(a.id,s).catch(e=>report(e.message));}}catch(e){report(e.message);}};
      function showNiche(){const box=q('niche-results');box.replaceChildren();if(!s.niche)return;const n=s.niche;const note=document.createElement('p');note.textContent='Checked '+n.checked+' · '+n.briefs.length+' matching previously verified briefs. '+(n.interest?'Topic views: '+n.interest.value+' ('+n.interest.days+' days); not sales evidence.':n.error||'No topic data requested.');box.append(note);if(n.interest?.url){try{const u=new URL(n.interest.url);if(u.protocol==='https:'){const a=document.createElement('a');a.href=u.href;a.textContent='Topic evidence source';box.append(a);}}catch{}}for(const b of n.briefs){const line=document.createElement('p'),a=document.createElement('a');try{const u=new URL(b.url);if(u.protocol==='https:')a.href=u.href;}catch{}a.textContent=b.title;line.append(a,document.createTextNode(' · checked '+b.checked+' · '+(b.competitionMeasured?'reported competition '+b.competitionCount:'competition unknown')+' · '+b.hits.join(', ')));box.append(line);}}
      q('validate').onclick=()=>work(async()=>{report('Checking current topic evidence and saved verified briefs…');s.niche=await WideNet.validateCuration(q('topic').value.trim(),[s.brief,CurationGenome.describe(s.genome)].join(' '));showNiche();report('Niche evidence recorded. Review buyer fit and competition.');});
      function productionUI(){const g=s.deliverable||=DeliverableGenome.defaults(),box=q('deliverable-settings');box.replaceChildren();for(const [k,label,type,min,max] of [['width','Output width px','number',800,4000],['columns','Columns','number',1,4],['margin','Margin px','number',8,100],['heading','Title size px','number',24,100],['dpi','Target DPI (planning)','number',72,600],['physicalWidth','Physical width inches','number',1,40],['background','Background','color'],['foreground','Text','color'],['layout','Fit or crop','select'],['package','Export ZIP with manifest and QC','checkbox']]){const l=document.createElement('label'),i=document.createElement(type==='select'?'select':'input');l.textContent=label+' ';if(type==='select'){for(const v of ['contain','cover'])i.add(new Option(v,v));}else i.type=type;if(min!==undefined){i.min=min;i.max=max;i.step=k==='physicalWidth'?.1:1;}if(type==='checkbox')i.checked=g[k];else i.value=g[k];i.onchange=()=>{g[k]=type==='checkbox'?i.checked:type==='number'?Number(i.value):i.value;persistSettings(a.id,s).catch(e=>report(e.message));};l.append(i);box.append(l,document.createElement('br'));}}
      function productionOptions(){return {resolution:q('resolution').value,rights:q('production-rights').checked,genome:s.deliverable};}
      async function checkProduction(){const chosen=s.picks.filter(p=>p.chosen),opts=productionOptions();
        await loadPreviews(chosen);
        if(opts.resolution==='original')for(const {row} of chosen)await MediaCatalog.assertRights(await MediaCatalog.metadata(row.saved));
        const qc=DeliverableGenome.preflight(s.picks,q('product-format').value,opts,s.deliverable);q('qc').textContent=[qc.errors.length?'BLOCKED':'Preflight passed — visual review required',...qc.errors.map(x=>'ERROR: '+x),...qc.warnings.map(x=>'WARNING: '+x)].join('\n');return qc;}
      q('preflight').onclick=()=>work(async()=>{await checkProduction();});
      q('diagnostics').onclick=()=>work(async()=>{const data={created:new Date().toISOString(),module:'curation',indexed:s.rows.length,selected:s.picks.filter(p=>p.chosen).length,configuration:s.deliverable,lastError:s.lastError||null,publication:s.rows.filter(r=>r.receipt).map(r=>({status:r.receipt.status,localVerified:r.receipt.localVerified,publicVerified:r.receipt.publicVerified,error:r.receipt.error}))};await CurationManufacture.save({name:'777-diagnostics.json',blob:new Blob([JSON.stringify(data,null,2)],{type:'application/json'})});});
      q('manufacture').onclick=()=>work(async()=>{const qc=await checkProduction();if(qc.errors.length)throw Error('QC_PREFLIGHT: '+qc.errors.join('; '));const title=q('product-title').value.trim()||s.genome?.concept||a.name;const opts=productionOptions();let product=await CurationManufacture.manufacture(s.picks,s.genome,title,q('product-format').value,report,opts);if(s.deliverable.package)product=await DeliverableGenome.packageProduct(product,{deliverable:qc.genome,curation:s.genome,format:q('product-format').value,title},qc,s.picks,opts);await CurationManufacture.save(product);report('Private deliverable generated; complete the save dialog. No publication.');});
      q('product-desk').onclick=()=>work(async()=>{
        const chosen=s.picks.filter(p=>p.chosen);
        if(!chosen.length||chosen.length>24)throw Error('Select 1–24 images for a work order.');
        const keys=[];
        for(const {row} of chosen){
          if(/^[a-f0-9]{64}$/.test(row.saved))keys.push(row.saved);
          else{
            const blob=await ArchiveIntake.savedOriginal(row.saved);
            if(!blob)throw Error('Relink or reimport the original for '+row.name+'.');
            keys.push(await ArchiveIntake.saveCurated(blob,row.name,a));
          }
        }
        const title=q('product-title').value.trim()||s.genome?.concept||a.name;
        const format=q('product-format').value;
        const notes=[CurationGenome.describe(s.genome),'Selected images: '+chosen.map(p=>p.row.name).join(', '),
          'Evidence: '+(s.niche?.briefs||[]).map(b=>b.title+' '+b.url).join('; ')].join('\n').slice(0,3000);
        const row={id:crypto.randomUUID(),name:title,kind:'prospect',category:format==='html'?'landing':'design',
          verified:false,approval:'draft',notes,assetSelection:[...new Set(keys)].join(','),
          workSpec:{...s.deliverable,title,format,rights:false},quoteScope:'Prepare '+format+' using '+chosen.length+' selected images.'};
        if(!window.ArchiveWorkdesk.addCampaign(row))throw Error('Workdesk save failed.');
        window.ArchiveWorkdesk.focus(row.id);
      });
      q('cluster').onclick=()=>work(async()=>{
        const limit=Math.max(0,Math.min(16,Number(q('distance').value)||0));
        s.rows=(await albumRows(a)).rows;
        for(const [index,row] of s.rows.entries()){
          if(row.visualHash)continue;
          const asset=await ArchiveIntake.getAsset(row.key);
          if(asset?.thumbnail)row.visualHash=await CurationManufacture.fingerprint(asset.thumbnail);
          if(index%25===0)report('Reading image fingerprints '+(index+1)+' of '+s.rows.length+'…');
        }
        const groups=await CurationManufacture.cluster(s.rows.filter(row=>row.visualHash),limit,report);
        for(const [i,group] of groups.entries())for(const row of group){row.group='visual-'+i;await persistRow(a.id,row);}
        q('cluster-result').textContent=groups.length+' visual groups · '+groups.filter(group=>group.length>1).length+' with similar photos.';
        report('Clusters saved. Curate again to spread the shortlist across groups.');
      });
      function showReceipts(){const box=q('gallery-receipts');box.replaceChildren();for(const {row} of s.picks){const r=row.receipt;if(!r)continue;const line=document.createElement('p');line.textContent=row.name+' — '+(r.written?'Stored':'Not stored')+' · '+(r.localVerified?'Local HTTP verified':'Local HTTP unverified')+' · '+(r.publicVerified?'Public HTTP verified':'Public HTTP unverified')+(r.error?' · '+r.error:'');box.append(line);if(r.publicVerified&&r.path){const link=document.createElement('a');link.href='https://777.xxxink.xyz'+r.path;link.textContent='Open verified image';box.append(link);}}}
      q('verify-gallery').onclick=()=>work(async()=>{if(!android||!window.ArchiveNative?.verify777GalleryReceipt)throw Error('Native receipt verification unavailable. Use the website gallery directly.');let verified=0;for(const {row} of s.picks.filter(p=>p.chosen)){if(!row.receipt?.written)continue;const r=JSON.parse(ArchiveNative.verify777GalleryReceipt(row.receipt.path,row.receipt.hash));Object.assign(row.receipt,r);await persistRow(a.id,row);if(r.publicVerified)verified++;showReceipts();}report(verified+' public image links verified. Gallery presentation still requires visual review.');});
      function update(){
        q('fields').disabled=s.busy||!s.restored;q('rank').disabled=s.busy||!s.rows.length;
        q('rank').className=s.rows.length?'primary':'quiet';q('review').hidden=!s.picks.length;
        q('save').disabled=q('publish').disabled=q('manufacture').disabled=q('validate').disabled=q('product-desk').disabled=q('verify-gallery').disabled=s.busy;q('message').textContent=s.message;
      }
      let drawId=0;
      async function draw(){
        const ticket=++drawId;
        try{await loadPreviews(s.picks);}catch(error){report(error.message);return;}
        if(ticket!==drawId||!root.isConnected)return;
        for(const img of q('picks').querySelectorAll('img'))URL.revokeObjectURL(img.src);
        q('picks').replaceChildren();
        for(const p of s.picks){
          const label=document.createElement('label'),check=document.createElement('input'),img=document.createElement('img');
          check.type='checkbox';check.checked=p.chosen;check.onchange=()=>{p.chosen=check.checked;persistSettings(a.id,s).catch(e=>report(e.message));};
          if(p.row.thumbnail)img.src=URL.createObjectURL(p.row.thumbnail);img.alt='';img.width=96;
          img.onload=img.onerror=()=>URL.revokeObjectURL(img.src);
          label.append(check,img,document.createTextNode(p.row.name+' · '+p.reason));q('picks').append(label);
        }showReceipts();update();
      }
      async function work(fn){
        if(s.busy)return;s.busy=true;update();
        try{await restore(a,s);await fn();await persistSettings(a.id,s);}catch(e){s.lastError={at:new Date().toISOString(),message:String(e.message||'Operation interrupted').slice(0,500)};report(s.lastError.message+' — check source access, configuration and available storage; retry after correction.');await persistSettings(a.id,s).catch(()=>{});}
        finally{s.busy=false;draw();if(!root.isConnected)mountCurrent();}
      }
      function mountCurrent(){const current=document.querySelector('#content');if(current)mount(current,albums);}
      async function scan(entries){
        const result=await scanEntries(a,entries,report);
        s.rows=(await albumRows(a)).rows;
        report(scanSummary(result));
      }
      q('album-link').value=localStorage.getItem('777-album-link:'+a.id)||a.url||'';
      q('open-album').onclick=()=>{try{const u=new URL(q('album-link').value);if(u.protocol!=='https:'||!['photos.app.goo.gl','photos.google.com'].includes(u.hostname)||u.username||u.password)throw Error('Enter a Google Photos HTTPS album link');localStorage.setItem('777-album-link:'+a.id,u.href);const link=document.createElement('a');link.href=u.href;link.target='_blank';link.rel='noopener';link.click();}catch(e){report(e.message);}};
      q('clear-scan').onclick=()=>work(async()=>{s.picks=[];report('Shortlist cleared.');});
      q('brief').onchange=()=>{s.brief=q('brief').value;persistSettings(a.id,s).catch(e=>report(e.message));};
      q('limit').onchange=()=>{s.limit=Number(q('limit').value)||12;persistSettings(a.id,s).catch(e=>report(e.message));};
      if(!android){
        q('google-setup').ontoggle=()=>{
          if(!q('google-setup').open||document.getElementById('google-identity'))return;
          const script=document.createElement('script');script.id='google-identity';script.src='https://accounts.google.com/gsi/client';
          script.onerror=()=>{script.remove();report('Google sign-in could not load. Reopen setup to retry.');};document.head.append(script);
        };
        q('client').value=localStorage.getItem('ia-google-web-client')||'';
        q('google').onclick=()=>work(async()=>{
          const id=q('client').value.trim();if(!/^[\w-]+\.apps\.googleusercontent\.com$/.test(id))throw Error('Enter the public web client ID registered for this Studio address.');
          localStorage.setItem('ia-google-web-client',id);const controller=new AbortController();q('cancel').hidden=false;q('cancel').onclick=()=>controller.abort();
          try{
            const data=await AlbumSources.google(id,url=>{q('picker').href=url;q('picker').hidden=false;report('Open Google Photos below, choose the album photos, and tap Done.');},report,controller.signal);
            (s.cleanup ||= []).push(data.close);await scan(data.entries);
          }finally{q('cancel').hidden=q('picker').hidden=true;}
        });
      }
      q('rank').onclick=()=>work(async()=>{
        s.brief=q('brief').value;s.limit=Number(q('limit').value)||12;
        s.rows=(await albumRows(a)).rows;
        s.picks=CurationGenome.rank(s.rows,s.brief,window.WideNet?.currentDemandTitles?.()||[],
          Math.max(1,Math.min(60,s.limit)),s.genome);
        report('Review '+s.picks.length+' suggested photos. Uncheck any you want to leave out.');
      });
      async function accept(publish){
        const selected=s.picks.filter(p=>p.chosen);
        if(!selected.length)throw Error('Select at least one photo.');
        if(publish&&!q('rights').checked)throw Error('Confirm permission for the selected previews.');
        if(publish)for(const {row} of selected){
          const meta=await MediaCatalog.metadata(row.saved);
          await MediaCatalog.assertRights(meta);
          if(!row.published&&!meta?.original&&!meta?.linked)throw Error('Relink or reimport '+row.name+' before publishing.');
        }
        const token=q('token')?.value.trim();
        if(publish&&android&&!window.ArchiveNative?.publish777Proof)throw Error('Install the unified 777 build to publish locally.');
        const url=android?new URL('https://777.xxxink.xyz/'):new URL('../',location.href);
        let csrf='';
        if(publish&&!android){url.search='?action=studio-session';const auth=await fetch(url);if(!auth.ok)throw Error('Sign in to archive admin, then retry.');csrf=(await auth.json()).csrf;}
        let done=0;
        for(const {row} of selected){
          report((publish?'Publishing':'Saving')+' '+(done+1)+' of '+selected.length+'…');
          if(!publish)await MediaCatalog.keepOriginal(row.saved);
          const original=publish&&!row.published?await ArchiveIntake.savedOriginal(row.saved):null;
          if(publish&&!row.published&&!original)throw Error('Relink or reimport '+row.name+' before publishing.');
          if(publish&&!row.published){
            if(android){
              const blob=await proof(original,a.name);
              const jpeg=await new Promise((resolve,reject)=>{const reader=new FileReader();reader.onload=()=>resolve(reader.result);reader.onerror=reject;reader.readAsDataURL(blob);});
              if(!ArchiveNative.publish777ProofReceipt)throw Error('Install the new receipt-enabled APK.');
              row.receipt=JSON.parse(ArchiveNative.publish777ProofReceipt(a.name,row.name,jpeg));await persistRow(a.id,row);showReceipts();
              if(!row.receipt.written)throw Error(row.receipt.error||'GALLERY_WRITE: Local publication failed');
              row.published=true;await persistRow(a.id,row);
            }else{
            const form=new FormData();for(const [key,val] of Object.entries({csrf,source:'curated-proof',approved:'1',title:row.name,gallery:a.name}))form.set(key,val);
            form.set('file',await proof(original,a.name),'preview.jpg');url.search='?action=upload';
            const r=await fetch(url,{method:'POST',headers:android?{Authorization:'Bearer '+token}:{},body:form,redirect:'error'});
            if(!r.ok||!(await r.json()).public)throw Error('Site did not confirm publication. '+done+' completed. Check the site setup and retry.');row.published=true;await persistRow(a.id,row);
            }
          }
          done++;
        }
        report(done+(publish?(android?' watermarked proofs staged locally. Verify gallery links before claiming public availability.':' watermarked proofs accepted by the website; review public gallery.'):' originals saved in Album intake.'));
        ArchiveIntake.mount(albums);
      }
      q('save').onclick=()=>work(()=>accept(false));q('publish').onclick=()=>work(()=>accept(true));
      let initialized=false, refreshing=false;
      async function refresh(){
        if(!root.isConnected||!root.open||s.busy||refreshing)return;
        refreshing=true;
        try{
          await restore(a,s);
          s.rows=(await albumRows(a)).rows;
          if(!initialized){
            q('brief').value=s.brief;q('limit').value=s.limit;
            genomeUI();productionUI();showNiche();initialized=true;
            await draw();
          }
          report(s.rows.length+' photos available from the media catalog.'+(s.picks.length?' · '+s.picks.length+' shortlisted':''));
          update();
        }catch(error){report(error.message);}
        finally{refreshing=false;}
      }
      root.ontoggle=()=>void refresh();
      live.push(()=>void refresh());
      update();
      if(root.open)void refresh();
    }
  }
  window.addEventListener('pagehide',()=>{for(const s of sessions.values())for(const close of s.cleanup||[])close();});
  return {controls,mount,rank,importTakeout,migrate,proof};
})();
