'use strict';

window.MediaCatalog = (() => {
  const maxBytes = 100 * 1024 * 1024;
  const types = {
    jpg:['image','image/jpeg'],jpeg:['image','image/jpeg'],png:['image','image/png'],webp:['image','image/webp'],
    gif:['image','image/gif'],avif:['image','image/avif'],heic:['image','image/heic'],heif:['image','image/heif'],
    tif:['image','image/tiff'],tiff:['image','image/tiff'],bmp:['image','image/bmp'],
    mp4:['video','video/mp4'],mov:['video','video/quicktime'],webm:['video','video/webm'],m4v:['video','video/mp4'],
    mp3:['audio','audio/mpeg'],wav:['audio','audio/wav'],m4a:['audio','audio/mp4'],aac:['audio','audio/aac'],
    ogg:['audio','audio/ogg'],opus:['audio','audio/ogg'],flac:['audio','audio/flac'],
    pdf:['document','application/pdf'],txt:['text','text/plain'],md:['text','text/plain'],csv:['text','text/plain']
  };
  const sortFields = {newest:['created','prev'],oldest:['created','next'],name:['nameKey','next'],largest:['size','prev']};
  const albumKey = name => 'label:'+String(name||'Unassigned').trim().toLowerCase();
  const isHash = value => typeof value==='string' && /^[a-f0-9]{64}$/.test(value);
  let connection;
  const listeners = new Set();
  let changeTimer;
  function changed() {
    if(changeTimer)return;
    changeTimer=setTimeout(() => {
      changeTimer=null;
      for(const listener of listeners)listener();
    },80);
  }

  function identify(name,type='') {
    const ext = String(name).split('.').pop().toLowerCase();
    if(Object.hasOwn(types,ext))return types[ext];
    const recognized=Object.values(types).find(([,mime])=>mime===type);
    return recognized || null;
  }

  function summary(row) {
    const {hash,name,created,size,width,height,palette,contrast,wide,wideEnabled} = row;
    return {hash,name:name||'Unnamed file',nameKey:(name||'').toLocaleLowerCase(),created:created||0,
      size:size||0,width,height,palette,contrast,wide,wideEnabled,
      kind:row.kind||identify(name,row.type)?.[0]||'image',type:row.type||'',
      original:Boolean(row.original),linked:Boolean(row.sources?.length),edited:Boolean(row.edited),
      preview:Boolean(row.thumbnail),album:row.album||'Unassigned',albums:row.albums||[row.album||'Unassigned'],
      aliases:row.aliases||[],imports:row.imports||1,legacy:Boolean(row.legacy),parentHash:row.parentHash,sourceHashes:row.sourceHashes,review:row.review};
  }

  function putAlbum(stores,hash,album) {
    stores.members.put({album:album.id,hash});
  }

  function open() {
    if(connection)return connection;
    connection=new Promise((resolve,reject)=>{
      const request=indexedDB.open('archive-launch-desk-media',3);
      let blocked=false;
      request.onblocked=()=>{
        blocked=true;
        reject(Error('Close other iMAG3 tabs and reopen Media Intake to finish its catalog upgrade.'));
      };
      request.onupgradeneeded=()=>{
        if(blocked){request.transaction.abort();return;}
        const db=request.result, tx=request.transaction;
        const images=db.objectStoreNames.contains('images')?tx.objectStore('images'):db.createObjectStore('images',{keyPath:'hash'});
        if(!images.indexNames.contains('wideEnabled'))images.createIndex('wideEnabled','wideEnabled');
        const meta=db.createObjectStore('catalog',{keyPath:'hash'});
        for(const key of ['created','nameKey','size'])meta.createIndex(key,key);
        const members=db.createObjectStore('members',{keyPath:['album','hash']});
        members.createIndex('album','album');
        const jobs=db.createObjectStore('imports',{keyPath:'id'});
        jobs.createIndex('created','created');
        const cursor=images.openCursor();
        cursor.onsuccess=()=>{
          const item=cursor.result;
          if(!item)return;
          const row=item.value;
          meta.put(summary(row));
          for(const name of row.albums||[row.album||'Unassigned'])putAlbum({members},row.hash,{id:albumKey(name)});
          item.continue();
        };
      };
      request.onerror=()=>reject(request.error);
      request.onsuccess=()=>{
        const db=request.result;
        if(blocked){db.close();return;}
        db.onversionchange=()=>{db.close();connection=null;};
        resolve(db);
      };
    }).catch(error=>{connection=null;throw error;});
    return connection;
  }

  async function transact(names,mode,operation) {
    const db=await open();
    return new Promise((resolve,reject)=>{
      const tx=db.transaction(names,mode);
      let result;
      const stores=Object.fromEntries(names.map(name=>[name,tx.objectStore(name)]));
      tx.oncomplete=()=>resolve(result);
      tx.onabort=()=>reject(tx.error||Error('Catalog change could not be saved.'));
      try{operation(stores,value=>{result=value;});}
      catch(error){tx.abort();reject(error);}
    });
  }

  function read(name,key) {
    return transact([name],'readonly',(stores,done)=>{
      const request=stores[name].get(key);
      request.onsuccess=()=>done(request.result);
    });
  }
  const get = hash => read('images',hash);
  const metadata = hash => read('catalog',hash);

  async function fingerprint(blob) {
    if(!blob?.size)throw Error('File is empty.');
    if(blob.size>maxBytes)throw Error('File exceeds the 100 MiB catalog limit.');
    const digest=await crypto.subtle.digest('SHA-256',await blob.arrayBuffer());
    return Array.from(new Uint8Array(digest),byte=>byte.toString(16).padStart(2,'0')).join('');
  }

  function writeAssets(records,album,job) {
    return transact(['images','catalog','members','imports'],'readwrite',(stores,done)=>{
      const results=[];
      function next(index){
        const record=records[index];
        if(!record){
          if(job)stores.imports.delete(job);
          done(results);return;
        }
        const request=stores.images.get(record.hash);
        request.onsuccess=()=>{
          const existing=request.result;
          const row=existing?{...existing}:record;
          if(existing){
            if(!row.thumbnail&&record.thumbnail)Object.assign(row,{thumbnail:record.thumbnail,width:record.width,
              height:record.height,palette:record.palette,contrast:record.contrast});
            row.original ||= record.original;
            row.edited ||= record.edited;
            row.parentHash ||= record.parentHash;
            row.edit ||= record.edit;
            if(record.kind)row.kind=record.kind;
            row.size ||= record.size;
            row.type ||= record.type;
            if(record.name!==row.name)row.aliases=[...new Set([...(row.aliases||[]),record.name])].slice(-30);
            if(!record.legacy)row.imports=(row.imports||1)+1;
          }
          if(record.sources?.length){
            const sources=new Map((row.sources||[]).map(item=>[item.archive+':'+item.offset,item]));
            for(const item of record.sources)sources.set(item.archive+':'+item.offset,item);
            row.sources=[...sources.values()].slice(-12);
          }
          row.albums=[...new Set([...(row.albums||[row.album]),album.name].filter(Boolean))];
          stores.images.put(row);
          stores.catalog.put(summary(row));
          putAlbum(stores,row.hash,album);
          results.push({hash:row.hash,duplicate:Boolean(existing),preview:Boolean(row.thumbnail),kind:row.kind});
          next(index+1);
        };
      }
      next(0);
    });
  }
  const writeAsset=(record,album)=>writeAssets([record],album);

  function target(album) {
    if(typeof album==='object'&&album?.id&&album.name)return {id:String(album.id),name:String(album.name)};
    const name=String(album||'Unassigned');
    return {id:albumKey(name),name};
  }

  async function ingest(blob,{name=blob?.name,album,keep=true,source,preview,info,edited,edit,job}={}) {
    name=String(name||'Unnamed file').trim().slice(0,250);
    const format=identify(name,blob?.type);
    if(!format)throw Error('Choose an image, video, audio file, PDF or text file in a supported format.');
    const [kind,type]=format;
    const hash=await fingerprint(blob);
    const previous=await metadata(hash);
    if(kind==='image'&&!previous?.preview&&!info&&preview) {
      try{info=await preview(blob);}catch(error){
        if(error.name==='QuotaExceededError')throw error;
      }
    }
    const destination=target(album), created=Date.now();
    const records=[{hash,name,size:blob.size,type,kind,created,album:destination.name,
      ...info,original:keep||(!previous?.preview&&!info?.thumbnail&&!source?.archive)?blob:undefined,
      sources:source?.archive?[source]:undefined}];
    if(edited){
      const derivedHash=await fingerprint(edited);
      if(derivedHash!==hash){
        const derived=await metadata(derivedHash);
        const ext=edited.type==='image/webp'?'.webp':'.png';
        records.push({hash:derivedHash,parentHash:hash,edit,name:name.replace(/\.[^.]+$/,'')+' · edit'+ext,
          size:edited.size,type:edited.type,kind:'image',created,album:destination.name,
          original:edited,...(!derived?.preview&&preview?await preview(edited):{})});
      }
    }
    const [result,derivative]=await writeAssets(records,destination,job);
    changed();
    return {...result,derivative};
  }

  async function saveVersion(blob,{parentHash,sourceHashes=[],edit,name,album,preview}) {
    const hash=await fingerprint(blob);
    const parents=[...new Set([parentHash,...sourceHashes])];
    if (parents.includes(hash)) throw Error('This render matches one of its source files.');
    for (const id of parents) {
      if (!isHash(id) || !await metadata(id)) throw Error('An editing source is missing from the catalog.');
    }
    const destination=target(album), info=await preview(blob);
    const row={...info,hash,parentHash,sourceHashes:parents.slice(1),edit,name,
      size:blob.size,type:blob.type,kind:'image',created:Date.now(),original:blob,
      album:destination.name,albums:[destination.name]};
    const version=await transact(['images','catalog','members'],'readwrite',(stores,done)=>{
      const existing=stores.images.get(hash);
      existing.onsuccess=()=>{
        if (existing.result) {
          const stored=existing.result;
          if(stored.edit?.kind!==edit.kind||stored.parentHash!==parentHash||
              JSON.stringify(stored.sourceHashes||[])!==JSON.stringify(row.sourceHashes)){
            done(null);return;
          }
          done({hash,duplicate:true});return;
        }
        stores.images.add(row);
        stores.catalog.add(summary(row));
        putAlbum(stores,hash,destination);
        done({hash,duplicate:false});
      };
    });
    if(!version)throw Error('An identical file is cataloged with different sources. Make a visible change and save again.');
    changed();
    return version;
  }

  async function importLegacy(row,album) {
    const hash=isHash(row.saved)?row.saved:isHash(row.key)?row.key:
      'legacy:'+String(album.id)+':'+String(row.key);
    await writeAsset({hash,name:String(row.name||'Unnamed image'),kind:'image',type:row.type||'',
      size:row.size||row.source?.length||0,thumbnail:row.thumbnail,width:row.width,height:row.height,
      palette:row.palette,contrast:row.contrast,created:Date.now(),album:album.name,legacy:true,
      sources:row.source?.archive&&isHash(hash)?[row.source]:undefined},target(album));
    changed();
    return hash;
  }

  async function importFingerprints(rows) {
    const album=target('Previously indexed');
    for(const row of rows){
      if(!row||!isHash(row.hash)||typeof row.name!=='string')continue;
      if(await metadata(row.hash))continue;
      await writeAsset({hash:row.hash,name:row.name.slice(0,250),size:row.size||0,kind:'image',
        created:0,album:album.name,legacy:true},album);
    }
    changed();
  }

  async function assertRights(record) {
    const checked=new Set(), pending=record?[record]:[];
    while(pending.length){
      const asset=pending.pop();
      if(checked.has(asset.hash))continue;
      checked.add(asset.hash);
      const rights=asset.wide;
      if(asset.review?.decision==='excluded'||rights?.rights==='restricted'||(rights?.rightsUntil&&rights.rightsUntil<new Date().toISOString().slice(0,10))) {
        throw Error('Check the recorded rights for '+asset.name+'.');
      }
      for(const hash of [asset.parentHash,...(asset.sourceHashes||[])].filter(Boolean)){
        if(checked.has(hash))continue;
        const parent=await metadata(hash);
        if(!parent&&asset.sourceHashes)throw Error('An editing source for '+asset.name+' is missing.');
        if(parent)pending.push(parent);
      }
    }
  }

  async function original(hash) {
    const row=await get(hash);
    if(!row)return undefined;
    if(row.original)return row.original;
    for(const source of row.sources||[]){
      try {
        const blob=await window.AlbumSources.linkedOriginal(source);
        if(await fingerprint(blob)===hash)return blob;
      } catch {}
    }
    return undefined;
  }

  async function keepOriginal(hash) {
    const file=await original(hash);
    if(!file)throw Error('Reselect or relink the original to continue.');
    await update(hash,row=>({...row,original:file}));
    return file;
  }

  async function update(hash,change) {
    await transact(['images','catalog'],'readwrite',(stores,done)=>{
      const request=stores.images.get(hash);
      request.onsuccess=()=>{
        if(!request.result){done(false);return;}
        const row=change(request.result);
        stores.images.put(row);
        stores.catalog.put(summary(row));
        done(true);
      };
    });
    changed();
  }

  async function recordReview(hashes,patch,event) {
    await transact(['images','catalog'],'readwrite',stores=>{
      for(const hash of new Set(hashes)){
        const request=stores.images.get(hash);
        request.onsuccess=()=>{
          const row=request.result;
          if(!row)return;
          const review=row.review||{};
          row.review={...review,...patch,history:[event,...(review.history||[])].slice(0,100)};
          stores.images.put(row);stores.catalog.put(summary(row));
        };
      }
    });
    changed();
  }

  function matches(row,{search='',kind='',source='',rights='',duplicate=false,wide=false}={}) {
    if(kind&&row.kind!==kind)return false;
    if(wide&&row.wideEnabled!==1)return false;
    if(rights&&(row.wide?.rights||'review')!==rights)return false;
    if(source==='ready'&&!row.original&&!row.linked)return false;
    if(source==='preview'&&(row.original||row.linked))return false;
    if(duplicate&&row.imports<2)return false;
    const terms=search.toLocaleLowerCase().trim().split(/\s+/).filter(Boolean);
    if(!terms.length)return true;
    const haystack=[row.name,...row.aliases,...row.albums,row.wide?.subjects,row.wide?.styles].join(' ').toLocaleLowerCase();
    return terms.every(term=>haystack.includes(term));
  }

  function membersFor(stores,album,callback) {
    if(!album){callback(null);return;}
    const aliases=Array.isArray(album.aliases)?album.aliases:[];
    const keys=[...new Set([album.id,...[album.name,...aliases].map(albumKey)])];
    const hashes=new Set();
    let pending=keys.length;
    for(const key of keys) {
      const request=stores.members.index('album').getAll(IDBKeyRange.only(key));
      request.onsuccess=()=>{
        for(const record of request.result)hashes.add(record.hash);
        if(!--pending)callback(hashes);
      };
    }
  }

  function query(filter={}) {
    const {album,start=0,limit=24,sort='newest'}=filter;
    const [field,direction]=sortFields[sort]||sortFields.newest;
    return transact(['catalog','members'],'readonly',(stores,done)=>{
      membersFor(stores,album,members=>{
        const records=[];
        let total=0;
        const request=stores.catalog.index(field).openCursor(null,direction);
        request.onsuccess=()=>{
          const cursor=request.result;
          if(!cursor){done({records,total});return;}
          if((!members||members.has(cursor.primaryKey))&&matches(cursor.value,filter)){
            if(total>=start&&records.length<limit)records.push(cursor.value);
            total++;
          }
          cursor.continue();
        };
      });
    });
  }

  async function albumPhotos(album) {
    const rows=await transact(['catalog','members'],'readonly',(stores,done)=>{
      membersFor(stores,album,keys=>{
        const rows=[];
        let pending=keys.size;
        if(!pending){done(rows);return;}
        for(const hash of keys){
          const request=stores.catalog.get(hash);
          request.onsuccess=()=>{
            if(request.result?.kind==='image'&&request.result.preview&&request.result.review?.decision!=='excluded')rows.push(request.result);
            if(!--pending)done(rows);
          };
        }
      });
    });
    const eligible=[];
    for(const row of rows){
      if(!row.parentHash){eligible.push(row);continue;}
      try{await assertRights(row);eligible.push(row);}catch{}
    }
    return eligible;
  }

  async function addToAlbum(hashes,album) {
    const destination=target(album);
    await transact(['images','catalog','members'],'readwrite',stores=>{
      for(const hash of new Set(hashes)){
        const request=stores.images.get(hash);
        request.onsuccess=()=>{
          if(!request.result)return;
          const row=request.result;
          row.albums=[...new Set([...(row.albums||[row.album]),destination.name])];
          stores.images.put(row);
          stores.catalog.put(summary(row));
          putAlbum(stores,hash,destination);
        };
      }
    });
    changed();
  }

  function queue() {
    return transact(['imports'],'readonly',(stores,done)=>{
      const request=stores.imports.index('created').getAll();
      request.onsuccess=()=>done(request.result);
    });
  }

  async function enqueue(files,album,keep) {
    const selected=[...files];
    if(selected.some(file=>!file.size||file.size>maxBytes))throw Error('Remove empty files or files over 100 MiB, then select the batch again.');
    return transact(['imports'],'readwrite',(stores,done)=>{
      const request=stores.imports.getAll();
      request.onsuccess=()=>{
        const existing=request.result;
        const bytes=[...existing.map(job=>job.file),...selected].reduce((total,file)=>total+file.size,0);
        if(existing.length+selected.length>500 || bytes>512*1024*1024){done(false);return;}
        const created=Date.now();
        selected.forEach((file,i)=>stores.imports.add({id:crypto.randomUUID(),file,album:target(album),keep,created:created+i}));
        done(true);
      };
    });
  }

  function saveJob(job) {
    return transact(['imports'],'readwrite',stores=>{
      const request=stores.imports.getKey(job.id);
      request.onsuccess=()=>{if(request.result)stores.imports.put(job);};
    });
  }

  function removeJob(id) {
    return transact(['imports'],'readwrite',stores=>stores.imports.delete(id));
  }

  return {identify,fingerprint,ingest,saveVersion,importLegacy,importFingerprints,assertRights,metadata,get,original,keepOriginal,update,query,albumPhotos,
    queue,enqueue,saveJob,removeJob,addToAlbum,recordReview,subscribe:listener=>listeners.add(listener)};
})();
