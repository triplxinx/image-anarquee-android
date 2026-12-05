'use strict';
window.AlbumSources = (() => {
  const mime = {jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',gif:'image/gif',avif:'image/avif'};
  const maxBytes = 100 * 1024 * 1024;
  const archiveReadLimit = 128 * 1024 * 1024;
  const decoder = new TextDecoder();
  const crcTable=Uint32Array.from({length:256},(_,i)=>{
    for(let bit=0;bit<8;bit++)i=(i>>>1)^((i&1)?0xedb88320:0);
    return i>>>0;
  });
  function crcUpdate(crc,bytes){
    for(const byte of bytes)crc=(crc>>>8)^crcTable[(crc^byte)&255];
    return crc;
  }

  async function range(file, start, length) {
    if(!Number.isSafeInteger(start)||!Number.isSafeInteger(length)||start<0||length<0||
       start>file.size-length||length>archiveReadLimit)throw Error('Invalid ZIP byte range.');
    if(!length)return new Blob();
    const bytes=file.read?await file.read(start,length):file.slice(start,start+length);
    if(bytes.size!==length)throw Error('ZIP download is incomplete or the file changed.');
    return bytes;
  }
  async function view(file,start,length) {
    return new DataView(await (await range(file,start,length)).arrayBuffer());
  }
  function safeNumber(number) {
    if(number>BigInt(Number.MAX_SAFE_INTEGER))throw Error('ZIP value is too large.');
    return Number(number);
  }
  async function zipDirectory(file) {
    const tailStart=Math.max(0,file.size-65557),tail=await view(file,tailStart,file.size-tailStart);
    let end=tail.byteLength-22;
    while(end>=0&&(tail.getUint32(end,true)!==0x06054b50||end+22+tail.getUint16(end+20,true)!==tail.byteLength))end--;
    if(end<0)throw Error('ZIP directory missing. Download every complete ZIP part before adding it.');
    if(tail.getUint32(end+4,true)!==0)throw Error('Split-disk ZIPs are unsupported. Use standard Google Takeout ZIP parts.');
    let count=tail.getUint16(end+10,true), size=tail.getUint32(end+12,true), start=tail.getUint32(end+16,true);
    if(count===65535||size===0xffffffff||start===0xffffffff){
      const locator=await view(file,tailStart+end-20,20);
      if(locator.getUint32(0,true)!==0x07064b50||locator.getUint32(4,true)!==0||locator.getUint32(16,true)!==1)throw Error('Missing single-file ZIP64 directory.');
      const record=await view(file,safeNumber(locator.getBigUint64(8,true)),56);
      if(record.getUint32(0,true)!==0x06064b50||record.getUint32(16,true)!==0||record.getUint32(20,true)!==0)throw Error('Invalid ZIP64 directory.');
      count=safeNumber(record.getBigUint64(32,true));
      size=safeNumber(record.getBigUint64(40,true));
      start=safeNumber(record.getBigUint64(48,true));
    }else if(tail.getUint16(end+8,true)!==count)throw Error('Incomplete ZIP directory.');
    if(size>64*1024*1024||count>250000||start+size>tailStart+end)throw Error('ZIP directory is too large or incomplete. Choose a smaller export part.');
    const directory=await view(file,start,size);
    const entries=[],skipped=[];
    const bytes=new Uint8Array(directory.buffer);
    let position=0, takeout=false;
    for(let i=0;i<count;i++){
      const p=position;
      if(p+46>size||directory.getUint32(p,true)!==0x02014b50)throw Error('The ZIP directory is damaged.');
      const flags=directory.getUint16(p+8,true),method=directory.getUint16(p+10,true);
      let compressed=directory.getUint32(p+20,true),length=directory.getUint32(p+24,true),offset=directory.getUint32(p+42,true);
      const nameStart=p+46, nameEnd=nameStart+directory.getUint16(p+28,true);
      const extraEnd=nameEnd+directory.getUint16(p+30,true);
      position=extraEnd+directory.getUint16(p+32,true);
      if(position>size)throw Error('The ZIP directory entry is truncated.');
      const path=decoder.decode(bytes.subarray(nameStart,nameEnd)), parts=path.split('/');
      if(parts[0]==='Takeout'||parts[0]==='Google Photos')takeout=true;
      const name=parts.at(-1),ext=name.split('.').pop().toLowerCase();
      const type=window.MediaCatalog?.identify(name)?.[1]||mime[ext];
      if(!name||parts.some(part=>part.startsWith('.')||part==='__MACOSX')||path.includes('\\'))continue;
      if(!type){
        if(/^(heic|heif|dng|raw|tif|tiff|bmp|svg|mp4|mov|webm|m4v|avi|mkv|3gp)$/.test(ext))skipped.push(path);
        continue;
      }
      if(length===0xffffffff||compressed===0xffffffff||offset===0xffffffff){
        let extra=nameEnd,found=false;
        while(extra+4<=extraEnd){
          const tag=directory.getUint16(extra,true), fieldEnd=extra+4+directory.getUint16(extra+2,true);
          if(fieldEnd>extraEnd)break;
          extra+=4;
          if(tag===1){
            const next=()=>{if(extra+8>fieldEnd)throw Error('Incomplete ZIP64 entry.');const value=safeNumber(directory.getBigUint64(extra,true));extra+=8;return value;};
            if(length===0xffffffff)length=next();
            if(compressed===0xffffffff)compressed=next();
            if(offset===0xffffffff)offset=next();
            found=true;break;
          }
          extra=fieldEnd;
        }
        if(!found)throw Error('Missing ZIP64 entry sizes.');
      }
      if(flags&1||![0,8].includes(method)||length>maxBytes||compressed>archiveReadLimit||!length||offset+30>start){
        skipped.push(path);continue;
      }
      const source={archive:file.id||null,offset,compressed,length,method,type,boundary:start,crc:directory.getUint32(p+16,true)};
      entries.push({name,path,source,blob:()=>entryBlob(file,source)});
    }
    return {entries,skipped,takeout};
  }
  async function entryBlob(file,source) {
    const {offset,compressed,length,method,type,boundary}=source;
    const header=await view(file,offset,30);
    if(header.getUint32(0,true)!==0x04034b50||header.getUint16(8,true)!==method)throw Error('Invalid photo entry.');
    const at=offset+30+header.getUint16(26,true)+header.getUint16(28,true);
    if(at+compressed>boundary)throw Error('Incomplete photo entry.');
    const raw=await range(file,at,compressed);
    if(method===0&&raw.size!==length)throw Error('Invalid stored file length.');
    const stream=method===0?raw.stream():raw.stream().pipeThrough(new DecompressionStream('deflate-raw'));
    const reader=stream.getReader(), chunks=[];
    let total=0,crc=0xffffffff;
    try{
      for(;;){
        const {done,value}=await reader.read();
        if(done)break;
        total+=value.length;
        if(total>length){await reader.cancel();throw Error('Invalid ZIP entry length.');}
        if(source.crc!==undefined)crc=crcUpdate(crc,value);
        if(method!==0)chunks.push(value);
      }
    }finally{reader.releaseLock();}
    if(total!==length)throw Error('Incomplete ZIP entry.');
    if(source.crc!==undefined&&((crc^0xffffffff)>>>0)!==source.crc)throw Error('ZIP checksum differs. Download or export this ZIP again.');
    return new Blob(method===0?[raw]:chunks,{type});
  }
  async function zipEntries(file) {return (await zipDirectory(file)).entries;}

  function androidFile(record){
    return {...record,async read(start,length){
      const request=new URL('/takeout-bytes',location.href);
      request.search=new URLSearchParams({id:record.id,offset:start,length}).toString();
      const result=await fetch(request);
      if(!result.ok)throw Error('Linked ZIP is unavailable. Keep it in Downloads or link it again.');
      return result.blob();
    }};
  }
  function linkedFiles(){
    const records=window.ArchiveNative?.linkedTakeoutZips?.();
    return records?JSON.parse(records).map(androidFile):[];
  }
  async function linkedOriginal(source){
    const file=linkedFiles().find(file=>file.id===source.archive);
    if(!file)throw Error('Link the original Takeout ZIP again, then scan this album to reconnect the photo.');
    return entryBlob(file,source);
  }
  function takeoutGroup(path){
    const parts=path.split('/');
    const root=parts.findIndex((part,index)=>index<2&&part==='Google Photos');
    if(root<0)return null;
    return parts.length>root+2?parts[root+1]:'Google Photos';
  }
  async function discover(files,onProgress=()=>{}){
    const albums=new Map(),errors=[];
    for(const file of files){
      onProgress(file.name);
      try{
        const {entries,skipped,takeout}=await zipDirectory(file);
        const fallback=file.name.replace(/\.zip$/i,'');
        function group(path){
          const name=takeout?takeoutGroup(path):fallback;
          if(name===null)return null;
          const key=(takeout?'takeout:':'zip:')+name;
          if(!albums.has(key))albums.set(key,{key,name,entries:[],skipped:0});
          return albums.get(key);
        }
        for(const entry of entries)group(entry.path)?.entries.push(entry);
        for(const path of skipped){const album=group(path);if(album)album.skipped++;}
        if(!entries.length&&!skipped.length)errors.push(file.name+': no photos found.');
      }catch(error){errors.push(file.name+': '+error.message);}
    }
    return {albums:[...albums.values()].sort((a,b)=>a.name.localeCompare(b.name)),errors};
  }

  const api='https://photospicker.googleapis.com/v1/';
  async function google(clientId,onLink,progress,signal){
    if(!window.google?.accounts?.oauth2)throw Error('Google sign-in is loading or blocked. Retry or choose album files.');
    const token=await new Promise((resolve,reject)=>{
      googleTokenClient().requestAccessToken();
      function googleTokenClient(){return window.google.accounts.oauth2.initTokenClient({client_id:clientId,scope:'https://www.googleapis.com/auth/photospicker.mediaitems.readonly',callback:r=>r.access_token?resolve(r.access_token):reject(Error('Google did not grant photo access.')),error_callback:()=>reject(Error('Google sign-in closed.'))});}
    });
    async function get(url,options={}){
      const r=await fetch(url,{...options,signal,headers:{Authorization:'Bearer '+token,...options.headers}});
      if(!r.ok)throw Error(r.status===401?'Google access expired. Select the photos again.':'Google Photos returned '+r.status+'.');
      return r;
    }
    const session=await (await get(api+'sessions',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})).json();
    const sessionUrl=api+'sessions/'+encodeURIComponent(session.id);
    const close=()=>fetch(sessionUrl,{method:'DELETE',headers:{Authorization:'Bearer '+token}}).catch(()=>{});
    try{
      onLink(session.pickerUri);
      let status=session;
      while(!status.mediaItemsSet){
        const delay=Math.max(2,parseFloat(status.pollingConfig?.pollInterval)||5);
        await new Promise(resolve=>setTimeout(resolve,delay*1000));
        status=await (await get(sessionUrl)).json();
      }
      const entries=[];let page='';
      do{
        const url=new URL(api+'mediaItems');url.searchParams.set('sessionId',session.id);
        if(page)url.searchParams.set('pageToken',page);
        const data=await (await get(url)).json();
        for(const item of data.mediaItems||[]){
          if(item.type!=='PHOTO')continue;
          const media=item.mediaFile;
          entries.push({id:item.id,name:media.filename||item.id,width:media.mediaFileMetadata?.width,height:media.mediaFileMetadata?.height,
            blob:async thumb=>(await get(media.baseUrl+(thumb?'=w320-h320':'=d'))).blob()});
        }
        progress('Indexed '+entries.length+' Google photos…');page=data.nextPageToken;
      }while(page);
      return {entries,close};
    }catch(error){close();throw error;}
  }
  return {zipEntries,google,discover,linkedFiles,linkedOriginal};
})();
