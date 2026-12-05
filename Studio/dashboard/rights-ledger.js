'use strict';

window.RightsLedger = (() => {
  const isHash = value => /^[a-f0-9]{64}$/.test(value);
  const labels = {unverified:'Unverified',reviewed:'Ownership reviewed',
    'timestamp-pending':'Timestamp submitted','timestamp-verified':'Timestamp verified',
    registered:'Registration recorded',excluded:'Excluded'};
  const calendars=['https://a.pool.opentimestamps.org','https://b.pool.opentimestamps.org'];
  let database, loader;
  const event=(label,details={})=>({label,date:new Date().toISOString(),...details});

  function selection() {
    const keys=new Set();
    return {
      has:key=>keys.has(key),size:()=>keys.size,
      set(key,on){if(on)keys.add(key);else keys.delete(key);},
      all(items){for(const key of items)keys.add(key);},
      clear:()=>keys.clear(),values:()=>[...keys]
    };
  }

  function state(asset) {
    const review=asset.review||{};
    return {excluded:review.decision==='excluded',reviewed:review.decision==='reviewed',
      considering:review.considering===true,queued:review.timestampQueued===true,
      timestamp:review.timestamp?.state||'',registered:Boolean(review.registration?.number)};
  }

  function status(asset) {
    const info=state(asset);
    if(info.excluded)return 'excluded';
    if(info.registered)return 'registered';
    if(info.timestamp==='verified')return 'timestamp-verified';
    if(info.timestamp==='pending')return 'timestamp-pending';
    return info.reviewed?'reviewed':'unverified';
  }

  function matches(asset,id){
    const info=state(asset);
    return id==='unverified'?status(asset)==='unverified':
      id==='reviewed'?info.reviewed:id==='timestamp-pending'?info.timestamp==='pending':
      id==='timestamp-verified'?info.timestamp==='verified':id==='registered'?info.registered:
      id==='excluded'?info.excluded:id==='queued'?info.queued:true;
  }

  function badges(asset) {
    const info=state(asset);
    return [info.excluded?'Excluded':info.reviewed?'Ownership reviewed':'Ownership unverified',
      info.queued?'Queued for timestamp':'',info.timestamp==='pending'?'Timestamp pending':
      info.timestamp==='verified'?'Timestamp verified':'',info.registered?'Registration recorded':'',
      info.considering?'Considering for licensing':''].filter(Boolean);
  }

  function admin(action,data={}) {
    const bridge=window.ArchiveNative;
    if(!bridge?.managedGallery)throw Error('Website publication is available in the Android review build.');
    const result=JSON.parse(bridge.managedGallery(action,JSON.stringify(data)));
    if(result.error)throw Error(result.error);
    return result;
  }

  async function review(hashes,patch,label,details={}) {
    for(let i=0;i<hashes.length;i+=500){
      const batch=hashes.slice(i,i+500);
      if(patch.decision==='excluded'&&window.ArchiveNative?.managedGallery)admin('suppress',{hashes:batch});
      await MediaCatalog.recordReview(batch,patch,event(label,details));
    }
  }

  function db() {
    return database ||= new Promise((resolve,reject)=>{
      const open=indexedDB.open('imag3-rights-evidence',1);
      open.onupgradeneeded=()=>open.result.createObjectStore('records',{keyPath:'id'});
      open.onsuccess=()=>resolve(open.result);
      open.onerror=()=>{database=null;reject(open.error);};
    });
  }

  async function store(mode,operation) {
    const database=await db();
    return new Promise((resolve,reject)=>{
      const tx=database.transaction('records',mode);
      const request=operation(tx.objectStore('records'));
      tx.oncomplete=()=>resolve(request.result);
      tx.onabort=()=>reject(tx.error);
    });
  }

  const get=id=>store('readonly',table=>table.get(id));
  const save=record=>store('readwrite',table=>table.put(record));
  const list=()=>store('readonly',table=>table.getAll());

  function client() {
    if(window.OpenTimestamps)return Promise.resolve(window.OpenTimestamps);
    return loader||=new Promise((resolve,reject)=>{
      const script=document.createElement('script');
      script.src='./opentimestamps.min.js';
      script.onload=()=>{
        if(!window.OpenTimestamps){reject(Error('OpenTimestamps client did not load.'));return;}
        connectNative(window.OpenTimestamps);
        resolve(window.OpenTimestamps);
      };
      script.onerror=()=>{script.remove();reject(Error('OpenTimestamps client is missing from this build.'));};
      document.head.append(script);
    }).catch(error=>{loader=null;throw error;});
  }

  function nativeRequest(service,operation,value){
    const data=JSON.parse(window.ArchiveNative.timestampTransport(service,operation,String(value)));
    if(!data.bytes)throw Error(data.error||'Timestamp service unavailable.');
    return Uint8Array.from(atob(data.bytes),char=>char.charCodeAt(0));
  }

  function connectNative(ots){
    if(!window.ArchiveNative?.timestampTransport)return;
    const transport=operation=>async function(commitment){
      const index=calendars.indexOf(String(this.url).replace(/\/$/,''));
      if(index<0)throw Error('Unrecognized timestamp calendar.');
      const bytes=nativeRequest(index===0?'calendar-a':'calendar-b',operation,
        Array.from(commitment,byte=>byte.toString(16).padStart(2,'0')).join(''));
      return ots.Timestamp.deserialize(new ots.Context.StreamDeserialization(bytes),commitment);
    };
    ots.Calendar.RemoteCalendar.prototype.submit=transport('submit');
    ots.Calendar.RemoteCalendar.prototype.getTimestamp=transport('lookup');
  }

  async function verify(ots,proof,context){
    if(!window.ArchiveNative?.timestampTransport){
      return ots.verify(proof,context,{ignoreBitcoinNode:true,calendars,timeout:12000});
    }
    if(!context.fileDigest().every((byte,index)=>byte===proof.fileDigest()[index]))
      throw Error('This timestamp receipt is for a different manifest.');
    await ots.upgrade(proof,{calendars});
    const candidates=[];
    for(const [commitment,attestation] of proof.timestamp.allAttestations()){
      if(!(attestation instanceof ots.Notary.BitcoinBlockHeaderAttestation))continue;
      const blockHash=new TextDecoder().decode(nativeRequest('bitcoin','height',attestation.height)).trim();
      const block=JSON.parse(new TextDecoder().decode(nativeRequest('bitcoin','block',blockHash)));
      if(block.id!==blockHash||block.height!==attestation.height)throw Error('The explorer returned a different block.');
      const timestamp=attestation.verifyAgainstBlockheader(commitment.slice().reverse(),
        {merkleroot:block.merkle_root,time:block.timestamp});
      candidates.push({height:attestation.height,timestamp});
    }
    return {bitcoin:candidates.sort((a,b)=>a.height-b.height)[0]};
  }

  async function digest(bytes) {
    return new Uint8Array(await crypto.subtle.digest('SHA-256',bytes));
  }

  function detached(ots,bytes) {
    return ots.DetachedTimestampFile.fromHash(new ots.Ops.OpSHA256(),Array.from(bytes));
  }

  async function runTimestamp(record) {
    const ots=await client(), input=await digest(new TextEncoder().encode(record.manifest));
    const context=detached(ots,input);
    let proof;
    if(record.receipt){
      proof=ots.DetachedTimestampFile.deserialize(new Uint8Array(await record.receipt.arrayBuffer()));
      const result=await verify(ots,proof,context);
      if(result.bitcoin&&Number.isFinite(result.bitcoin.timestamp)&&Number.isSafeInteger(result.bitcoin.height)){
        record.state='verified';
        record.bitcoin=result.bitcoin;
      }
    }else{
      proof=context;
      await ots.stamp(proof,{calendars,m:1,timeout:12000});
      if(!proof.timestamp.allAttestations().size)throw Error('No calendar returned a timestamp receipt. Retry this batch.');
      record.state='pending';
    }
    record.receipt=new Blob([new Uint8Array(proof.serializeToBytes())],{type:'application/octet-stream'});
    record.checked=new Date().toISOString();
    await save(record);
    // Per-asset history is updated only for the batch actually associated with that asset.
    for(const hash of record.hashes){
      const row=await MediaCatalog.metadata(hash);
      if(row?.review?.timestamp?.id!==record.id&&row?.review?.timestamp?.state==='verified')continue;
      if(row?.review?.timestamp?.id!==record.id&&record.state==='verified')continue;
      if(row?.review?.timestamp?.id===record.id&&row.review.timestamp.state===record.state)continue;
      await review([hash],{timestampQueued:false,timestamp:{id:record.id,state:record.state}},
        record.state==='verified'?'Timestamp verified':'Timestamp receipt saved',{batch:record.id});
    }
    return record;
  }

  async function stamp(hashes) {
    const eligible=[];
    for(const hash of [...new Set(hashes)].sort()){
      const item=await MediaCatalog.metadata(hash);
      if(!item||!isHash(hash)||state(item).excluded)continue;
      await MediaCatalog.assertRights(item);
      if(!await MediaCatalog.original(hash))throw Error('Reconnect the exact original for '+item.name+'.');
      eligible.push(hash);
    }
    if(!eligible.length)throw Error('Select at least one eligible original.');
    const id=crypto.randomUUID();
    const manifest=JSON.stringify({schema:'imag3-provenance-v1',batch:id,algorithm:'sha256',assets:eligible},null,2)+'\n';
    const record={id,kind:'timestamp',state:'retry',manifest,hashes:eligible,created:new Date().toISOString()};
    await save(record);
    return runTimestamp(record);
  }

  async function importReceipt(record,file) {
    if(!file||file.size<40||file.size>65536)throw Error('Choose a valid .ots receipt up to 64 KiB.');
    const ots=await client();
    const receipt=ots.DetachedTimestampFile.deserialize(new Uint8Array(await file.arrayBuffer()));
    const expected=await digest(new TextEncoder().encode(record.manifest));
    if(!expected.every((byte,index)=>receipt.fileDigest()[index]===byte))throw Error('This receipt belongs to a different manifest.');
    if(!receipt.timestamp.allAttestations().size)throw Error('This receipt has no timestamp attestation.');
    await save({...record,receipt:file,state:'pending'});
    for(const hash of record.hashes){
      const row=await MediaCatalog.metadata(hash);
      if(row?.review?.timestamp?.state==='verified')continue;
      await review([hash],{timestampQueued:false,timestamp:{id:record.id,state:'pending'}},
        'Timestamp receipt imported',{batch:record.id});
    }
    return runTimestamp({...record,receipt:file,state:'pending'});
  }

  async function registration(hashes,{title,kind,reference,date='',certificate,filingRoute='unpublished',publicationMonth=''}){
    const allowed=[];
    for(const hash of hashes){
      const asset=await MediaCatalog.metadata(hash);
      if(!asset||asset.kind!=='image'||state(asset).excluded)throw Error('Review the selected images before recording a filing.');
      await MediaCatalog.assertRights(asset);
      if(!isHash(hash))throw Error('Reimport the original for '+asset.name+' first.');
      allowed.push(asset);
    }
    if(!allowed.length||!title.trim())throw Error('Select the covered images and enter the group or work title.');
    if(kind!=='prepared'&&!reference.trim())throw Error('Enter the filing or registration reference.');
    if(!['unpublished','published','other'].includes(filingRoute))throw Error('Choose a filing route.');
    if(kind==='prepared'&&filingRoute==='published'&&!/^\d{4}-(0[1-9]|1[0-2])$/.test(publicationMonth))
      throw Error('Enter the shared publication month, or prepare separate batches for other months.');
    if(kind==='registered'){
      if(!date||date>new Date().toISOString().slice(0,10)||!certificate||certificate.size>10*1024*1024)
        throw Error('Add the issue date and a copy of the certificate up to 10 MiB.');
      const bytes=new Uint8Array(await certificate.slice(0,8).arrayBuffer());
      const pdf=String.fromCharCode(...bytes.slice(0,5))==='%PDF-';
      const png=[137,80,78,71,13,10,26,10].every((byte,i)=>bytes[i]===byte);
      const jpg=bytes[0]===255&&bytes[1]===216&&bytes[2]===255;
      if(!pdf&&!png&&!jpg)throw Error('Use a PDF, PNG or JPEG copy of the issued certificate.');
    }
    const record={id:crypto.randomUUID(),kind:'registration',state:kind,title:title.trim(),reference:reference.trim(),
      date,filingRoute,publicationMonth,created:new Date().toISOString(),hashes:allowed.map(x=>x.hash),
      assets:allowed.map((x,index)=>({hash:x.hash,name:x.name,number:index+1})),
      certificate:kind==='registered'?certificate:undefined};
    await save(record);
    await review(record.hashes,kind==='registered'?{registration:{id:record.id,number:record.reference,date}}:
      {filing:{id:record.id,state:kind,reference:record.reference}},'Registration '+kind,{batch:record.id});
    return record;
  }

  async function photoDeposit(record) {
    if(record.filingRoute==='other')throw Error('Use the applicable Copyright Office deposit instructions for this work type.');
    const entries=[], rows=[];
    for(const asset of record.assets){
      const current=await MediaCatalog.metadata(asset.hash);
      await MediaCatalog.assertRights(current);
      const original=await MediaCatalog.original(asset.hash);
      if(!original)throw Error('Reconnect the original for '+asset.name+'.');
      const head=new Uint8Array(await original.slice(0,6).arrayBuffer());
      const text=String.fromCharCode(...head);
      const format=head[0]===255&&head[1]===216&&head[2]===255?'jpg':
        /^(GIF87a|GIF89a)$/.test(text)?'gif':
        (head[0]===73&&head[1]===73&&head[2]===42&&head[3]===0)||
        (head[0]===77&&head[1]===77&&head[2]===0&&head[3]===42)?'tif':'';
      if(!format)throw Error('Use an eligible JPEG, GIF or TIFF file for '+asset.name+'.');
      const name='photo-'+String(asset.number).padStart(3,'0')+'.'+format;
      entries.push({name,blob:original});
      rows.push({name,title:asset.name,number:asset.number});
    }
    const cell=value=>'"'+String(value).replace(/^[=+@\-\t\r]/,char=>"'"+char).replace(/"/g,'""')+'"';
    const headings=['Number','Title','File name',...(record.filingRoute==='published'?['Publication (YYYY-MM)']:[])];
    const entriesList=rows.map(row=>[row.number,row.title,row.name,
      ...(record.filingRoute==='published'?[record.publicationMonth]:[])]);
    const worksheet=[headings,...entriesList].map(row=>row.map(cell).join(',')).join('\r\n')+'\r\n';
    return {zip:await DeliverableGenome.zip(entries),worksheet};
  }

  return {labels,state,status,matches,badges,selection,review,admin,get,list,stamp,runTimestamp,importReceipt,registration,photoDeposit};
})();
