'use strict';
window.AlbumSources = (() => {
  const mime = {jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',gif:'image/gif',avif:'image/avif'};
  const maxBytes = 100 * 1024 * 1024;
  async function zipEntries(file) {
    const tailStart = Math.max(0,file.size - 65557);
    const tail = new DataView(await file.slice(tailStart).arrayBuffer());
    let end = tail.byteLength - 22;
    while(end >= 0 && (tail.getUint32(end,true)!==0x06054b50 || end+22+tail.getUint16(end+20,true)!==tail.byteLength)) end--;
    if(end < 0 || tail.getUint32(end+4,true)!==0) throw Error('Choose a single complete album ZIP.');
    const count = tail.getUint16(end+10,true), size = tail.getUint32(end+12,true), start = tail.getUint32(end+16,true);
    if(count===65535 || size>32*1024*1024 || start+size>file.size) throw Error('Split this archive into smaller ZIPs and add each in turn.');
    const bytes = new Uint8Array(await file.slice(start,start+size).arrayBuffer()), directory=new DataView(bytes.buffer);
    const entries=[];
    let p=0;
    for(let i=0;i<count;i++){
      if(p+46>size || directory.getUint32(p,true)!==0x02014b50) throw Error('The album ZIP directory is damaged.');
      const method=directory.getUint16(p+10,true), flags=directory.getUint16(p+8,true), compressed=directory.getUint32(p+20,true), length=directory.getUint32(p+24,true);
      const nameLen=directory.getUint16(p+28,true), offset=directory.getUint32(p+42,true);
      const path=new TextDecoder().decode(bytes.subarray(p+46,p+46+nameLen));
      p+=46+nameLen+directory.getUint16(p+30,true)+directory.getUint16(p+32,true);
      const name=path.split('/').pop(), type=mime[name.split('.').pop().toLowerCase()];
      if(!type || path.includes('__MACOSX/') || name.startsWith('.') ) continue;
      entries.push({name,async blob(){
        if(flags&1 || ![0,8].includes(method) || length>maxBytes) throw Error('Unsupported or oversized ZIP entry.');
        const header=new DataView(await file.slice(offset,offset+30).arrayBuffer());
        if(header.getUint32(0,true)!==0x04034b50) throw Error('Invalid photo entry.');
        const at=offset+30+header.getUint16(26,true)+header.getUint16(28,true);
        if(at+compressed>start) throw Error('Incomplete photo entry.');
        const raw=file.slice(at,at+compressed,type);
        if(method===0 && raw.size===length)return raw;
        const reader=raw.stream().pipeThrough(new DecompressionStream('deflate-raw')).getReader();
        const chunks=[];let total=0;
        for(;;){const {done,value}=await reader.read();if(done)break;total+=value.length;if(total>length){await reader.cancel();throw Error('Invalid photo length.');}chunks.push(value);}
        if(total!==length)throw Error('Incomplete photo.');
        return new Blob(chunks,{type});
      }});
    }
    return entries;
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
  return {zipEntries,google};
})();
