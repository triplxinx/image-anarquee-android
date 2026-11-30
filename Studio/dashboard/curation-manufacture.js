'use strict';
window.CurationManufacture=(()=>{
 const escape=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
 function dataURL(blob){return new Promise((resolve,reject)=>{const r=new FileReader();r.onload=()=>resolve(r.result);r.onerror=reject;r.readAsDataURL(blob);});}
 async function canvasImage(blob){const im=await createImageBitmap(blob);return im;}
 async function manufacture(picks,genome,title,format,progress,options={}){
  const selected=picks.filter(p=>p.chosen);if(!selected.length)throw Error('Select images first.');
  const high=options.resolution==='original';
  if(!['html','contact-sheet','poster','diptych','cover'].includes(format))throw Error('Unknown deliverable format');
  const cap=format==='diptych'?2:format==='cover'?1:format==='poster'?6:format==='contact-sheet'?24:60;
  if(selected.length>cap)throw Error('This format accepts at most '+cap+' images. Refine the shortlist.');
  if(high&&!options.rights)throw Error('Confirm rights for this production export.');
  const qc=options.genome?DeliverableGenome.preflight(picks,format,options,options.genome):null;
  if(qc?.errors.length)throw Error('QC_PREFLIGHT: '+qc.errors.join('; '));
  const g=qc?.genome;
  const items=[];let total=0;
  for(const [i,p] of selected.entries()){
    progress('Preparing '+(i+1)+' / '+selected.length);
    const blob=high?(p.row.saved?await ArchiveIntake.savedOriginal(p.row.saved):await p.row.blob(false)):p.row.thumbnail;
    if(!blob)throw Error('Missing source for '+p.row.name+'; reselect the original.');
    if(blob.size>40*1024*1024)throw Error('Source exceeds 40 MiB mobile rendering limit: '+p.row.name);
    let rendered=blob;
    if(format==='html'&&high){
      const im=await canvasImage(blob);try{const c=document.createElement('canvas'),ratio=Math.min(1,2048/Math.max(im.width,im.height));c.width=Math.max(1,Math.round(im.width*ratio));c.height=Math.max(1,Math.round(im.height*ratio));const ctx=c.getContext('2d',{alpha:false});ctx.fillStyle='#fff';ctx.fillRect(0,0,c.width,c.height);ctx.drawImage(im,0,0,c.width,c.height);rendered=await new Promise((ok,fail)=>c.toBlob(b=>b?ok(b):fail(Error('Image encoding failed')),'image/jpeg',.9));}finally{im.close();}
    }
    total+=rendered.size;if(total>40*1024*1024)throw Error('Batch exceeds safe 40 MiB source/export budget. Use a smaller collection.');
    items.push({name:p.row.name,reason:p.reason,image:format==='html'?await dataURL(rendered):'',blob:rendered});
  }
  if(!items.length)throw Error('No usable preview images.');
  const description=CurationGenome.describe(genome);
  const slug='777-'+String(title).replace(/[^a-z0-9]+/gi,'-').slice(0,60);
  if(format==='contact-sheet'||format==='poster'||format==='diptych'||format==='cover'){
   const count=format==='cover'?1:format==='diptych'?Math.min(2,items.length):format==='poster'?Math.min(6,items.length):Math.min(24,items.length);
   const cols=qc?.cols||(format==='cover'?1:format==='diptych'?2:format==='poster'?2:4),rows=Math.ceil(count/cols),w=qc?.width||(high?3200:1600),cell=w/cols,h=Math.ceil(240+rows*cell);
   if(w*h>32_000_000)throw Error('Canvas exceeds safe mobile pixel budget. Reduce the selection.');
   const c=document.createElement('canvas');c.width=w;c.height=h;const x=c.getContext('2d');x.fillStyle=g?.background||'#151515';x.fillRect(0,0,w,h);x.fillStyle=g?.foreground||'#eee';x.font='bold '+(g?.heading||42)+'px sans-serif';x.fillText(title,40,70,w-80);x.font='22px sans-serif';x.fillText(high?'HIGH-RESOLUTION DRAFT — REVIEW BEFORE DELIVERY':'PRIVATE CONCEPT PROOF — NOT PRINT READY',40,110,w-80);
   for(let i=0;i<count;i++){const im=await canvasImage(items[i].blob);try{const m=g?.margin||12,dx=(i%cols)*cell+m,dy=160+Math.floor(i/cols)*cell,iw=cell-2*m,ih=cell-65;const scale=Math.min(1,g?.layout==='cover'?Math.max(iw/im.width,ih/im.height):Math.min(iw/im.width,ih/im.height));x.save();x.beginPath();x.rect(dx,dy,iw,ih);x.clip();x.drawImage(im,dx+(iw-im.width*scale)/2,dy+(ih-im.height*scale)/2,im.width*scale,im.height*scale);x.restore();x.fillStyle=g?.foreground||'#ddd';x.font='18px sans-serif';x.fillText(items[i].name,dx,dy+cell-40,cell-24);}finally{im.close();}}
   const blob=await new Promise((ok,fail)=>c.toBlob(b=>b?ok(b):fail(Error('Canvas export failed')),'image/png'));return {name:slug+'-'+format+'.png',blob};
  }
  const body=items.map((a,i)=>'<figure><img src="'+escape(a.image)+'" alt="'+escape(a.name)+'"><figcaption>'+String(i+1)+'. '+escape(a.name)+'<small>'+escape(a.reason)+'</small></figcaption></figure>').join('');
  const html='<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src \'none\'; img-src data:; style-src \'unsafe-inline\'"><title>'+escape(title)+'</title><style>body{background:'+ (g?.background||'#151515') +';color:'+ (g?.foreground||'#eee') +';font:16px system-ui;margin:0;padding:2rem}header{max-width:64rem;margin:auto}main{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:1rem}figure{margin:0;border:1px solid #555;padding:1rem}img{width:100%;height:220px;object-fit:'+ (g?.layout||'contain') +'}small{display:block;color:#bbb}footer{padding:2rem 0}</style><header><h1>'+escape(title)+'</h1><p>'+escape(description)+'</p><p>Private draft · '+(high?'web-optimized original sources':'thumbnail resolution')+' · rights and production review required</p></header><main>'+body+'</main><footer>777 Digital Foundry</footer></html>';
  return {name:slug+'.html',blob:new Blob([html],{type:'text/html'})};
 }
 async function save(product){if(product.blob.size>40*1024*1024)throw Error('Export exceeds 40 MiB mobile limit. Reduce the output size.');if(window.ArchiveNative?.saveFile){const url=await dataURL(product.blob);window.ArchiveNative.saveFile(product.name,product.blob.type,url.split(',')[1]);return;}const u=URL.createObjectURL(product.blob),a=document.createElement('a');a.href=u;a.download=product.name;a.click();setTimeout(()=>URL.revokeObjectURL(u),30000);}
 async function fingerprint(blob){const im=await createImageBitmap(blob);try{const c=document.createElement('canvas');c.width=9;c.height=8;const x=c.getContext('2d');x.drawImage(im,0,0,9,8);const d=x.getImageData(0,0,9,8).data;let bits='';const lum=i=>d[i*4]*.299+d[i*4+1]*.587+d[i*4+2]*.114;for(let y=0;y<8;y++)for(let j=0;j<8;j++)bits+=lum(y*9+j)>lum(y*9+j+1)?'1':'0';return bits;}finally{im.close();}}
 function distance(a,b){if(!a||!b||a.length!==64||b.length!==64)return 65;let n=0;for(let i=0;i<64;i++)n+=a[i]!==b[i]?1:0;return n;}
 async function cluster(rows,threshold,progress){const groups=[];for(const [i,r] of rows.entries()){if(!r.visualHash)r.visualHash=await fingerprint(r.thumbnail);let best=null,dist=65;for(const g of groups){const d=distance(r.visualHash,g[0].visualHash);if(d<dist){best=g;dist=d;}}if(best&&dist<=threshold)best.push(r);else groups.push([r]);if(i%25===0)progress('Comparing '+(i+1)+' / '+rows.length);}return groups;}
 return {manufacture,save,fingerprint,distance,cluster};
})();