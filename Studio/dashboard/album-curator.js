'use strict';
window.AlbumCurator=(()=>{
  const android=location.hostname==='archive-launch-desk.internal';
  const sessions=new Map();
  const safe=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const keywords=s=>new Set(String(s).toLowerCase().match(/[\p{L}\p{N}]{3,}/gu)||[]);
  const session=id=>{
    if(!sessions.has(id))sessions.set(id,{rows:[],ids:new Set(),picks:[],busy:false,message:'Choose the photos you want iA to consider.'});
    return sessions.get(id);
  };
  function controls(a){
    return `<details class="curation" data-curation="${safe(a.id)}"><summary>Scan &amp; curate this album</summary>
      <p>Open your saved album to check its contents. Choose photos from that album or add its downloaded ZIP. Add more batches before curating.</p>
      <fieldset data-fields><label>Scan photos <input type="file" data-files accept="image/*" multiple></label>
      <label>Scan an album ZIP <input type="file" data-zip accept=".zip,application/zip"></label>
      ${android?'':`<details data-google-setup><summary>Connect Google Photos directly</summary><label>Google OAuth web client ID <input data-client placeholder="…apps.googleusercontent.com"></label>
      <button type="button" data-google>Start Google selection</button></details>`}
      <label>Subject or buyer brief <input data-brief placeholder="e.g. Seattle night photography"></label>
      <label>Shortlist size <input data-limit type="number" value="12" min="1" max="60"></label>
      <button data-rank disabled>Curate</button></fieldset><a data-picker hidden target="_blank" rel="noopener">Choose photos in Google Photos ↗</a>
      <button data-cancel hidden>Cancel scan</button><p data-message role="status"></p><div data-picks></div>
      <div data-review hidden><button data-save>Accept &amp; save selected originals</button>
      <label><input type="checkbox" data-rights> I have permission to publish these selected previews.</label>
      ${android?'<p>Approved watermarked previews publish directly to your 777 website storage.</p>':''}
      <button data-publish>Publish selected watermarked proofs to XXX!NK</button></div></details>`;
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
    for(const root of view.querySelectorAll('[data-curation]')){
      const a=albums.find(x=>String(x.id)===root.dataset.curation),s=session(a.id),q=k=>root.querySelector('[data-'+k+']');
      const report=msg=>{s.message=msg;q('message').textContent=msg;};
      function update(){
        q('fields').disabled=s.busy;q('rank').disabled=s.busy||!s.rows.length;
        q('rank').className=s.rows.length?'primary':'quiet';q('review').hidden=!s.picks.length;
        q('save').disabled=q('publish').disabled=s.busy;q('message').textContent=s.message;
      }
      function draw(){
        for(const img of q('picks').querySelectorAll('img'))URL.revokeObjectURL(img.src);
        q('picks').replaceChildren();
        for(const p of s.picks){
          const label=document.createElement('label'),check=document.createElement('input'),img=document.createElement('img');
          check.type='checkbox';check.checked=p.chosen;check.onchange=()=>p.chosen=check.checked;
          img.src=URL.createObjectURL(p.row.thumbnail);img.alt='';img.width=96;
          img.onload=img.onerror=()=>URL.revokeObjectURL(img.src);
          label.append(check,img,document.createTextNode(p.row.name+' · '+p.reason));q('picks').append(label);
        }update();
      }
      async function work(fn){
        if(s.busy)return;s.busy=true;update();
        try{await fn();}catch(e){report(e.message||'Operation interrupted. Retry this step.');}
        finally{s.busy=false;draw();if(!root.isConnected)mountCurrent();}
      }
      function mountCurrent(){const current=document.querySelector('#content');if(current)mount(current,albums);}
      async function scan(entries){
        let failed=0,dupes=0;
        s.picks=[];
        for(const [index,item] of entries.entries()){
          try{
            const blob=await item.blob(true),info=await ArchiveIntake.preview(blob);
            // File selections can be compared exactly. Remote IDs are stable within this selection.
            const key=item.id||await crypto.subtle.digest('SHA-256',await blob.arrayBuffer()).then(b=>Array.from(new Uint8Array(b),n=>n.toString(16).padStart(2,'0')).join(''));
            if(s.ids.has(key)){dupes++;continue;}
            const width=Number(item.width)||info.width,height=Number(item.height)||info.height;
            s.rows.push({...item,...info,width,height,group:info.palette+' '+(width>height*1.15?'landscape':height>width*1.15?'portrait':'square')});s.ids.add(key);
          }catch{failed++;}
          finally{if(index%10===0)report('Scanning '+(index+1)+' / '+entries.length+'…');}
        }
        report(s.rows.length+' indexed in this album · '+dupes+' repeated · '+failed+' unreadable. Add more photos or tap Curate.');
      }
      q('files').onchange=e=>{const files=Array.from(e.target.files);e.target.value='';work(()=>scan(files.map(f=>({name:f.name,blob:async()=>f}))));};
      q('zip').onchange=e=>{const f=e.target.files[0];e.target.value='';if(f)work(async()=>scan(await AlbumSources.zipEntries(f)));};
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
      q('rank').onclick=()=>{s.picks=rank(s.rows,q('brief').value,window.WideNet?.currentDemandTitles?.()||[],Math.max(1,Math.min(60,Number(q('limit').value)||12)));
        report('Review '+s.picks.length+' suggested photos. Uncheck any you want to leave out.');draw();};
      async function accept(publish){
        const selected=s.picks.filter(p=>p.chosen);
        if(!selected.length)throw Error('Select at least one photo.');
        if(publish&&!q('rights').checked)throw Error('Confirm permission for the selected previews.');
        const token=q('token')?.value.trim();
        if(publish&&android&&!window.ArchiveNative?.publish777Proof)throw Error('Install the unified 777 build to publish locally.');
        const url=android?new URL('https://777.xxxink.xyz/'):new URL('../',location.href);
        let csrf='';
        if(publish&&!android){url.search='?action=studio-session';const auth=await fetch(url);if(!auth.ok)throw Error('Sign in to archive admin, then retry.');csrf=(await auth.json()).csrf;}
        let done=0;
        for(const {row} of selected){
          report((publish?'Publishing':'Saving')+' '+(done+1)+' of '+selected.length+'…');
          if(!row.saved){const original=await row.blob(false);row.saved=await ArchiveIntake.saveCurated(original,row.name,a.name,row);}
          if(publish&&!row.published){
            if(android){
              const blob=await proof(await ArchiveIntake.savedOriginal(row.saved),a.name);
              const jpeg=await new Promise((resolve,reject)=>{const reader=new FileReader();reader.onload=()=>resolve(reader.result);reader.onerror=reject;reader.readAsDataURL(blob);});
              if(!ArchiveNative.publish777Proof(a.name,row.name,jpeg))throw Error('Local publication failed. Import the website in 777 Studio first.');
              row.published=true;
            }else{
            const form=new FormData();for(const [key,val] of Object.entries({csrf,source:'curated-proof',approved:'1',title:row.name,gallery:a.name}))form.set(key,val);
            form.set('file',await proof(await ArchiveIntake.savedOriginal(row.saved),a.name),'preview.jpg');url.search='?action=upload';
            const r=await fetch(url,{method:'POST',headers:android?{Authorization:'Bearer '+token}:{},body:form,redirect:'error'});
            if(!r.ok||!(await r.json()).public)throw Error('Site did not confirm publication. '+done+' completed. Check the site setup and retry.');row.published=true;
            }
          }
          done++;
        }
        report(done+(publish?' watermarked previews published in the XXX!NK gallery.':' originals saved in Album intake.'));
        ArchiveIntake.mount(albums);
      }
      q('save').onclick=()=>work(()=>accept(false));q('publish').onclick=()=>work(()=>accept(true));
      draw();
    }
  }
  window.addEventListener('pagehide',()=>{for(const s of sessions.values())for(const close of s.cleanup||[])close();});
  return {controls,mount,rank};
})();
