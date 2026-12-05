'use strict';

window.WorkOrder = (() => {
  const activeKey = 'imag3.active-work-order';
  const cap = 24;
  const sizeLimit = 40 * 1024 * 1024;
  const formats = {html:'HTML exhibition','contact-sheet':'PNG contact sheet',poster:'PNG poster',diptych:'PNG diptych',cover:'PNG cover'};
  const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  let database, currentPanel, activeId = '';
  const pending = new Set();
  try { activeId = localStorage.getItem(activeKey) || ''; } catch {}

  function request(mode, operation) {
    database ||= new Promise((resolve,reject) => {
      const open = indexedDB.open('imag3-work-order-media', 1);
      open.onupgradeneeded = () => open.result.createObjectStore('packages', {keyPath:'id'});
      open.onsuccess = () => resolve(open.result);
      open.onerror = () => {database = null; reject(open.error);};
    });
    return database.then(db => new Promise((resolve,reject) => {
      const tx = db.transaction('packages',mode);
      const op = operation(tx.objectStore('packages'));
      tx.oncomplete = () => resolve(op.result);
      tx.onabort = () => reject(tx.error || Error('Could not save the work order package.'));
    }));
  }

  const packageFor = id => request('readonly',store => store.get(id));
  const savePackage = value => request('readwrite',store => store.put(value));
  const hashes = row => [...new Set(String(row.assetSelection || '').split(',').filter(id => /^[a-f0-9]{64}$/.test(id)))];
  function settings(row) {
    const spec = row.workSpec || {};
    return {title:spec.title || row.name.slice(0,120),
      format:Object.hasOwn(formats,spec.format)?spec.format:'contact-sheet',
      rights:spec.rights === true, width:spec.width ?? 2400, columns:spec.columns ?? 2,
      includeOriginals:spec.includeOriginals !== false};
  }
  const proofKey = row => JSON.stringify([hashes(row),settings(row).title]);
  const productionKey = row => JSON.stringify([hashes(row),settings(row)]);
  function matching(record, row) {
    return record?.productionKey === productionKey(row) && record.proofKey === proofKey(row);
  }

  function activate(id) {
    activeId = id;
    try { localStorage.setItem(activeKey,id); } catch {}
    refreshStrip();
  }

  let stripRender = 0;
  async function refreshStrip() {
    const strip = document.getElementById('current-work-order');
    if (!strip) return;
    const row = window.ArchiveWorkdesk.get(activeId);
    const render = ++stripRender;
    strip.hidden = !row;
    if (!row) { window.Cockpit?.updateJob(null); return; }
    const label = strip.querySelector('strong'), status = strip.querySelector('small');
    label.textContent = row.name;
    status.textContent = hashes(row).length ? 'Build or review package' : 'Choose assets';
    const pkg = await packageFor(row.id).catch(()=>null);
    if (render !== stripRender) return;
    let ready = '';
    if (matching(pkg?.approved,row)) { ready = 'approved'; status.textContent = 'Approved · choose delivery'; }
    else if (matching(pkg?.candidate,row)) { ready = 'candidate'; status.textContent = 'Package ready to review'; }
    window.Cockpit?.updateJob({id:row.id,title:row.name,hashes:hashes(row),status:status.textContent,ready});
  }

  function update(id, changes) {
    if (!window.ArchiveWorkdesk.update(id,changes)) throw Error('Could not save this work order.');
  }

  function attach(id, hash) {
    const row = window.ArchiveWorkdesk.get(id);
    if (!row) throw Error('Open a saved work order first.');
    const selected = hashes(row);
    if (selected.includes(hash)) return;
    if (selected.length >= cap) throw Error('A work order holds up to '+cap+' images.');
    update(id,{assetSelection:[...selected,hash].join(','),workSpec:{...settings(row),rights:false}});
    const rights = document.querySelector('[data-work-order][data-order-id="'+id+'"] [data-order-spec=rights]');
    if (rights) rights.checked = false;
    currentPanel?.refresh(id);
  }

  async function attachSelection(id, selection, title) {
    const incoming = [...new Set(selection)];
    if (!incoming.length || incoming.some(hash=>!/^[a-f0-9]{64}$/.test(hash))) throw Error('Choose catalog images to attach.');
    if (incoming.length > cap) throw Error('A work order holds up to '+cap+' images.');
    for (const hash of incoming) {
      const asset = await MediaCatalog.metadata(hash);
      if (asset?.kind !== 'image' || !asset.preview) throw Error('Each selection needs a usable catalog image preview.');
      await MediaCatalog.assertRights(asset);
    }
    if (!id) id = create(title || 'Image selection');
    const row = window.ArchiveWorkdesk.get(id);
    if (!row) throw Error('Open a saved work order first.');
    const previous = hashes(row);
    const combined = [...new Set([...previous,...incoming])];
    if (combined.length > cap) throw Error('A work order holds up to '+cap+' images.');
    if (combined.length !== previous.length) {
      update(id,{assetSelection:combined.join(','),workSpec:{...settings(row),rights:false}});
      currentPanel?.refresh(id);
      void refreshStrip();
    }
    return id;
  }

  async function importAsset(id, blob, filename) {
    if (!blob?.size || blob.size > sizeLimit) throw Error('Choose an image up to 40 MiB.');
    if(window.MediaCatalog.identify(filename,blob.type)?.[0]!=='image')throw Error('Choose an image for this package.');
    const hash = await window.ArchiveIntake.saveCurated(blob,filename,'Work orders');
    attach(id,hash);
  }

  async function chooseAsset(hash) {
    const asset = await window.ArchiveIntake.getAsset(hash);
    if(asset)await MediaCatalog.assertRights(asset);
    if (!asset?.thumbnail) throw Error('This photo has no usable preview.');
    const dialog = document.getElementById('work-order-attach');
    const label = dialog.querySelector('[data-order-asset-name]');
    const form = dialog.querySelector('form');
    const current = window.ArchiveWorkdesk.get(activeId);
    label.textContent = asset.name;
    form.reset();
    form.elements.variant.options[1].disabled = !asset.edited;
    form.elements.variant.options[0].textContent = asset.original||asset.sources?.length?'Original':'Catalog thumbnail only';
    form.elements.job.options[0].disabled = !current;
    form.elements.job.options[0].textContent = current ? current.name : 'No active work order';
    form.elements.job.value = current ? 'current' : 'new';
    const status = dialog.querySelector('[role=status]');
    status.textContent = '';
    form.onsubmit = async event => {
      event.preventDefault();
      const button = form.querySelector('[type=submit]');
      button.disabled = true;
      try {
        const id = form.elements.job.value === 'current' ? current?.id : create(asset.name);
        if (form.elements.variant.value === 'edited') {
          if (!asset.edited) throw Error('The edited file is unavailable.');
          await importAsset(id,asset.edited,'Edit · '+asset.name);
        }else if(/^[a-f0-9]{64}$/.test(hash))attach(id,hash);
        else{
          const original=await ArchiveIntake.savedOriginal(hash);
          if(!original)throw Error('Reimport the original for this older preview.');
          await importAsset(id,original,asset.name);
        }
        dialog.close();
        window.ArchiveWorkdesk.focus(id);
      } catch (error) {status.textContent = error.message;}
      finally {button.disabled = false;}
    };
    dialog.showModal();
  }

  function create(title) {
    const id = crypto.randomUUID();
    if (!window.ArchiveWorkdesk.addCampaign({id,name:title.slice(0,120),category:'licensing',
      kind:'prospect',approval:'draft',verified:false})) throw Error('Could not create a work order.');
    activate(id);
    return id;
  }

  async function cameraResult() {
    const bridge = window.ArchiveNative;
    if (!bridge?.workOrderCapture || pending.has('camera')) return;
    const item = JSON.parse(bridge.workOrderCapture());
    if (!item?.name) return;
    pending.add('camera');
    try {
      const response = await fetch('./card-image/'+encodeURIComponent(item.name));
      if (!response.ok) throw Error('The captured photo is unavailable.');
      const blob=await response.blob(), name='Capture '+item.name;
      if(item.job==='catalog'){
        await ArchiveIntake.importCapture(blob,name);
        bridge.finishWorkOrderCapture(item.name);
        return;
      }
      const id = window.ArchiveWorkdesk.get(item.job)?.id || create('Camera capture');
      await importAsset(id,blob,name);
      bridge.finishWorkOrderCapture(item.name);
      window.ArchiveWorkdesk.focus(id);
    } catch (error) {
      document.getElementById('work-order-camera-status').textContent = error.message+' Use Capture again to retry.';
    } finally {pending.delete('camera');}
  }

  function capture(id = '') {
    if (!window.ArchiveNative?.openWorkOrderCamera) return false;
    if (JSON.parse(window.ArchiveNative.workOrderCapture())?.name) void cameraResult();
    else window.ArchiveNative.openWorkOrderCamera(id);
    return true;
  }

  async function proofOutputs(assets,spec,report) {
    const picks = [];
    for (const [index,asset] of assets.entries()) {
      report('Watermarking image '+(index+1)+' of '+assets.length+'…');
      const image = await window.AlbumCurator.proof(asset.original || asset.thumbnail,'Work order');
      picks.push({chosen:true,row:{name:'Image '+(index+1),thumbnail:image,width:asset.width,height:asset.height}});
    }
    const options = {resolution:'preview',genome:{...DeliverableGenome.defaults(),columns:2}};
    const curation = CurationGenome.defaults();
    const gallery = await CurationManufacture.manufacture(picks,curation,spec.title,'html',report,options);
    const cover = picks[0].row.thumbnail;
    return {gallery,cover};
  }

  async function productionOutput(picks,spec,report) {
    const genome = DeliverableGenome.normalize({width:spec.width,columns:spec.columns});
    const options = {resolution:'original',rights:spec.rights,genome};
    const qc = DeliverableGenome.preflight(picks,spec.format,options,genome);
    if (qc.errors.length) throw Error(qc.errors.join(' · '));
    const product = await CurationManufacture.manufacture(picks,CurationGenome.defaults(),spec.title,spec.format,report,options);
    const configuration = {format:spec.format,title:spec.title,deliverable:genome};
    const originals = spec.includeOriginals ? picks.map(({row},index) => ({
      name:'source-'+String(index+1).padStart(2,'0')+'.'+({
        'image/jpeg':'jpg','image/png':'png','image/webp':'webp','image/gif':'gif','image/avif':'avif',
        'image/heic':'heic','image/heif':'heif','image/tiff':'tif'
      }[row.original.type] || 'bin'),blob:row.original
    })) : [];
    const file = await DeliverableGenome.packageProduct(product,configuration,qc,picks,options,originals);
    return {product,file,warnings:qc.warnings};
  }

  async function build(id,report) {
    const row = window.ArchiveWorkdesk.get(id);
    const spec = settings(row), selected = hashes(row);
    if (!selected.length) throw Error('Choose at least one image.');
    if (selected.length > cap) throw Error('Choose up to '+cap+' images.');
    if (!spec.rights) throw Error('Confirm that you can use this selection for the deliverable.');
    const record = await packageFor(id) || {id};
    if (matching(record.candidate,row) || matching(record.approved,row)) return;
    const previous = [record.candidate,record.approved].filter(Boolean);
    const proof = previous.find(item => item.proofKey === proofKey(row));
    const production = previous.find(item => item.productionKey === productionKey(row));
    const assets = [];
    let originalBytes = 0;
    for (const hash of selected) {
      const asset = await window.ArchiveIntake.getAsset(hash);
      if(asset&&!asset.original&&asset.sources?.length)asset.original=await ArchiveIntake.savedOriginal(hash);
      if (!asset?.original || !asset.thumbnail) throw Error('An original is missing. Import the original for '+(asset?.name||hash.slice(0,8))+'.');
      originalBytes += asset.original.size;
      if (originalBytes > sizeLimit) throw Error('The selected originals exceed the 40 MiB mobile build budget. Use a smaller set.');
      await window.MediaCatalog.assertRights(asset);
      assets.push(asset);
    }
    const picks = assets.map(row => ({chosen:true,row:{...row,key:row.hash,saved:row.hash}}));
    const productionFiles = production?.production || await productionOutput(picks,spec,report);
    const previewFiles = proof?.preview || await proofOutputs(assets,spec,report);
    const candidate = {version:crypto.randomUUID(),proofKey:proofKey(row),productionKey:productionKey(row),
      production:productionFiles,preview:previewFiles,title:spec.title,created:new Date().toISOString()};
    if (!matching(candidate,window.ArchiveWorkdesk.get(id))) throw Error('The work order changed during the build. Build again with the current selection.');
    await savePackage({...record,candidate});
  }

  function reviewBlob(product) {
    const dialog = document.getElementById('work-order-preview');
    const frame = dialog.querySelector('iframe'), image = dialog.querySelector('img');
    const isImage = product.blob.type.startsWith('image/');
    const url = URL.createObjectURL(product.blob);
    frame.hidden = isImage;
    image.hidden = !isImage;
    (isImage ? image : frame).src = url;
    dialog.querySelector('h2').textContent = product.name;
    dialog.addEventListener('close',() => {
      frame.removeAttribute('src');image.removeAttribute('src');URL.revokeObjectURL(url);
    },{once:true});
    dialog.showModal();
  }

  function dataURL(blob) {
    return new Promise((resolve,reject) => {
      const reader = new FileReader();
      reader.onload = () => resolve(reader.result);
      reader.onerror = () => reject(reader.error);
      reader.readAsDataURL(blob);
    });
  }

  async function exportPackage(id,version,product) {
    if (window.ArchiveNative?.saveWorkOrderFile) {
      const data = (await dataURL(product.blob)).split(',',2)[1];
      window.ArchiveNative.saveWorkOrderFile(id,version,product.name,product.blob.type,data);
    } else {
      await CurationManufacture.save(product);
      receipt(id,'Export',product.name+' · download requested');
    }
  }

  function receipt(id,action,result,event='') {
    const row = window.ArchiveWorkdesk.get(id);
    if (!row) return;
    const history = Array.isArray(row.workHistory)?row.workHistory.filter(entry=>entry&&typeof entry.result==='string'):[];
    if(event&&history.some(entry=>entry.event===event))return;
    update(id,{workHistory:[{action,result,event,date:new Date().toISOString()},...history].slice(0,12)});
    currentPanel?.refresh(id);
  }

  function syncNativeReceipts() {
    const bridge=window.ArchiveNative;
    if(!bridge?.workOrderReceipts)return;
    const events=JSON.parse(bridge.workOrderReceipts()).sort((a,b)=>a.time-b.time);
    for(const entry of events){
      try {
        receipt(entry.job,entry.action,entry.result,entry.key);
        bridge.acknowledgeWorkOrderReceipt(entry.key);
      } catch(error) {
        document.getElementById('work-order-camera-status').textContent=error.message;
        break;
      }
    }
  }

  function markup(row) {
    const spec = settings(row);
    return `<div class="order-heading"><h3>Work order</h3><p class="small" data-order-state role="status">Loading your package…</p></div>
      <div class="row">
        <a class="quiet" href="#albums" data-help="Open the Image catalog. Use an image in the active work order or start a new one.">Browse catalog</a>
        ${window.ArchiveNative?.openWorkOrderCamera?'<button type="button" data-order-capture>Capture</button>':''}
        <label class="field">Add image files <input type="file" data-order-files accept="image/*" multiple></label>
      </div>
      <ul class="order-assets" data-order-assets aria-label="Selected images"></ul>
      <details data-order-settings open>
        <summary>Deliverable Genome</summary>
        <div class="desk-fields">
          <label class="field">Package and gallery title <input data-order-spec="title" maxlength="120" value="${esc(spec.title)}"></label>
          <label class="field">Production format <select data-order-spec="format">${Object.entries(formats).map(([v,label])=>`<option value="${v}" ${spec.format===v?'selected':''}>${label}</option>`).join('')}</select></label>
          <label class="field">Output width <input data-order-spec="width" type="number" min="800" max="4000" value="${esc(spec.width)}"></label>
          <label class="field">Columns <input data-order-spec="columns" type="number" min="1" max="4" value="${esc(spec.columns)}"></label>
        </div>
        <label class="photo-option"><input data-order-spec="includeOriginals" type="checkbox" ${spec.includeOriginals?'checked':''}> Include full-resolution source files in the private ZIP</label>
        <label class="photo-option"><input data-order-spec="rights" type="checkbox" ${spec.rights?'checked':''}> I have permission to use this selection for this deliverable</label>
      </details>
      <div class="row"><button type="button" class="primary" data-order-action="build">Build package</button></div>
      <div data-order-review></div><div data-order-release></div>
      <p role="status" class="small" data-order-progress></p>
      <details data-order-history hidden><summary>Delivery history</summary><ul></ul></details>`;
  }

  function mount(root,row) {
    root.innerHTML = markup(row);
    const id = row.id, q = selector => root.querySelector(selector);
    const status = q('[data-order-progress]');
    const report = message => { if (root.dataset.orderId === id) status.textContent = message; };
    const get = () => window.ArchiveWorkdesk.get(id);
    root.dataset.orderId = id;
    let packageState, dragged = '', render = 0;
    function saveSpec() {
      const values = Object.fromEntries([...root.querySelectorAll('[data-order-spec]')].map(input =>
        [input.dataset.orderSpec,input.type==='checkbox'?input.checked:input.value.trim()]));
      values.title ||= get().name.slice(0,120);
      update(id,{workSpec:values});
    }
    async function refresh(job) {
      if (job !== id || root.hidden || !root.isConnected || root.dataset.orderId !== id) return;
      const latest = get(), ticket = ++render;
      try {
        const [stored,assets] = await Promise.all([packageFor(id),Promise.all(hashes(latest).map(hash => window.ArchiveIntake.getAsset(hash)))]);
        if (ticket !== render || root.dataset.orderId !== id || !root.isConnected) return;
        packageState = stored;
        const field = root.closest('.card')?.querySelector('[name=assetSelection]');
        if (field) field.value = latest.assetSelection || '';
        const selection = hashes(latest);
        const ready = matching(stored?.candidate,latest);
        const approved = stored?.approved;
        const current = matching(approved,latest);
        q('[data-order-state]').textContent = current?'Approved · choose a delivery route':
          ready?'New package ready to review':approved?'Selection or settings changed · previous approval saved':
          selection.length?selection.length+' selected · build a package':'Choose images to start.';
        q('[data-order-assets]').innerHTML = selection.map((hash,index) => {
          const asset = assets[index];
          return `<li draggable="true" data-order-hash="${hash}">
            <strong>${esc(asset?.name || 'Missing image')}</strong><small>${(asset?.original||asset?.sources?.length)?asset.width+' × '+asset.height:'Original required'}</small>
            <div class="row"><button type="button" data-order-move="-1" aria-label="Move image earlier" ${index===0?'disabled':''}>↑</button>
            <button type="button" data-order-move="1" aria-label="Move image later" ${index===selection.length-1?'disabled':''}>↓</button>
            <button type="button" data-order-remove>Remove</button></div></li>`;
        }).join('');
        q('[data-order-review]').innerHTML = (ready || current) ? `<div class="row">
          <button type="button" data-order-action="gallery">View watermarked gallery</button>
          <button type="button" data-order-action="product">View production output</button>
          ${ready?'<button type="button" data-order-action="approve">Approve this package</button>':''}</div>
          <p class="small">${esc((ready?stored.candidate:approved).production.warnings.join(' · '))}</p>` : '';
        q('[data-order-release]').innerHTML = approved ? `<p class="small">${current?'Approved package':'Previous approved package'} · ${esc(approved.production.file.name)}</p><div class="row">
          <button type="button" data-order-action="export">Export approved ZIP</button>
          ${current?'<button type="button" data-order-action="pitch">Open private pitch</button>':''}
          ${current?'<button type="button" data-order-action="site">Open private website draft</button>':''}</div>` : '';
        const log = q('[data-order-history]'), history = Array.isArray(latest.workHistory)?latest.workHistory.filter(entry=>entry&&typeof entry.result==='string'):[];
        const lastGallery = history.find(entry=>entry.action==='Website gallery' && (entry.result.startsWith('Written on phone') || entry.result.startsWith('Unpublished on phone')));
        const path = lastGallery?.result.match(/\/galleries\/work-order-[a-f0-9-]{36}\/$/)?.[0];
        if(path&&lastGallery.result.startsWith('Written on phone')){
          const link=document.createElement('a');
          link.className='quiet';link.href='https://777.xxxink.xyz'+path;
          link.textContent='Check published gallery';
          q('[data-order-release]').append(link);
        }
        log.hidden = !history.length;
        log.querySelector('ul').innerHTML = history.map(entry => '<li>'+esc(entry.action+' · '+entry.result+' · '+new Date(entry.date).toLocaleString())+'</li>').join('');
      } catch (error) {report(error.message);}
    }
    currentPanel = {refresh};

    function setAssets(selection) {
      update(id,{assetSelection:selection.join(',')});
      void refresh(id);
    }
    root.onchange = async event => {
      try {
        if (event.target.matches('[data-order-spec]')) {saveSpec();await refresh(id);}
        if (event.target.matches('[data-order-files]')) {
          const files = [...event.target.files];
          event.target.value = '';
          for (const file of files) {
            report('Importing '+file.name+'…');
            await importAsset(id,file,file.name);
          }
          q('[data-order-spec=rights]').checked = settings(get()).rights;
          report(files.length+' images added to this work order.');
        }
      } catch (error) {report(error.message);}
    };
    root.ondragstart = event => {dragged = event.target.closest('[data-order-hash]')?.dataset.orderHash || '';if(dragged)event.dataTransfer.setData('text/plain',dragged);};
    root.ondragover = event => {if(dragged&&event.target.closest('[data-order-hash]')) event.preventDefault();};
    root.ondragend = () => {dragged = '';};
    root.ondrop = event => {
      const target = event.target.closest('[data-order-hash]')?.dataset.orderHash;
      if (!dragged || !target || dragged === target) return;
      event.preventDefault();
      const selection = hashes(get()), index = selection.indexOf(target);
      const moved = selection.filter(hash => hash !== dragged);
      moved.splice(index,0,dragged);
      dragged = '';
      try {setAssets(moved);} catch (error) {report(error.message);}
    };
    root.onclick = async event => {
      const button = event.target.closest('button');
      if (!button || pending.has(id)) return;
      const asset = button.closest('[data-order-hash]')?.dataset.orderHash;
      try {
        if (asset) {
          const selection = hashes(get()), index = selection.indexOf(asset);
          if (button.hasAttribute('data-order-remove')) selection.splice(index,1);
          else if (button.dataset.orderMove) {
            const next = index + Number(button.dataset.orderMove);
            [selection[index],selection[next]] = [selection[next],selection[index]];
          } else return;
          setAssets(selection);
          return;
        }
        if (button.hasAttribute('data-order-capture')) {capture(id);return;}
        const action = button.dataset.orderAction;
        if (!action) return;
        pending.add(id);
        button.disabled = true;
        const candidate = packageState?.candidate;
        const approved = packageState?.approved;
        const review = matching(candidate,get()) ? candidate : matching(approved,get()) ? approved : null;
        if (action === 'build') {
          saveSpec();
          report('Preparing images and checking the production package…');
          await build(id,report);
          report('Package available. Review the watermarked gallery and production output.');
        }
        if (action === 'gallery' && review) reviewBlob(review.preview.gallery);
        if (action === 'product' && review) reviewBlob(review.production.product);
        if (action === 'approve' && candidate && review === candidate) {
          for(const hash of hashes(get()))await MediaCatalog.assertRights(await MediaCatalog.metadata(hash));
          await savePackage({...packageState,candidate:null,approved:candidate});
          report('Package approved. Choose an export or prepare a private preview.');
        }
        if (action === 'export' && approved) await exportPackage(id,approved.version,approved.production.file);
        if((action==='pitch'||action==='site')&&matching(approved,get())){
          for(const hash of hashes(get()))await MediaCatalog.assertRights(await MediaCatalog.metadata(hash));
        }
        if (action === 'pitch' && matching(approved,get())) {
          const brief = window.ArchiveWorkdesk.pitchHandoff(id);
          const result = window.ArchiveLicensing.launch(brief,(await dataURL(approved.preview.cover)).split(',',2)[1]);
          receipt(id,'Private pitch',result==='attached'?'Watermarked cover attached for review':'Offer draft opened; attach a proof in the offer desk');
        }
        if (action === 'site' && matching(approved,get())) {
          window.RightsFoundry.openGallery({id:'order-'+id,title:approved.title,hashes:hashes(get()),source:'order:'+id});
          receipt(id,'Website draft','Approved images opened in Website Studio');
        }
        await refresh(id);
        refreshStrip();
      } catch (error) {report(error.message);}
      finally {pending.delete(id);button.disabled = false;}
    };
    void refresh(id);
  }

  return {mount,chooseAsset,attachSelection,activate,active:()=>activeId,refreshStrip,cameraResult,capture,receipt,syncNativeReceipts};
})();
