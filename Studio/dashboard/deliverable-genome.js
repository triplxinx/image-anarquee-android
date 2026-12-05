'use strict';
window.DeliverableGenome=(()=>{
 const defaults=()=>({width:2400,background:'#151515',foreground:'#eeeeee',columns:2,layout:'contain',margin:24,heading:48,dpi:300,physicalWidth:8,package:true});
 function normalize(raw={}){
  const g={...defaults(),...raw};
  for(const [k,min,max] of [['width',800,4000],['columns',1,4],['margin',8,100],['heading',24,100],['dpi',72,600],['physicalWidth',1,40]]){g[k]=Number(g[k]);if(!Number.isFinite(g[k])||g[k]<min||g[k]>max)throw Error('QC_CONFIG: invalid '+k);if(k!=='physicalWidth')g[k]=Math.round(g[k]);}
  for(const k of ['background','foreground'])if(!/^#[0-9a-f]{6}$/i.test(g[k]))throw Error('QC_CONFIG: invalid '+k);
  if(!['contain','cover'].includes(g.layout))throw Error('QC_CONFIG: invalid layout');
  return g;
 }
 function preflight(picks,format,options,g){
  g=normalize(g);const selected=picks.filter(x=>x.chosen),errors=[],warnings=[];
  const caps={html:60,'contact-sheet':24,poster:6,diptych:2,cover:1};
  if(!Object.hasOwn(caps,format))errors.push('Unknown format');
  if(!selected.length||selected.length>caps[format])errors.push('Select 1–'+(caps[format]||0)+' images');
  if(format==='diptych'&&selected.length!==2)errors.push('Diptych requires two images');
  if(options.resolution==='original'&&!options.rights)errors.push('Confirm production rights');
  const cols=format==='cover'?1:format==='diptych'?2:g.columns;
  const width=options.resolution==='original'?g.width:Math.min(1600,g.width);
  const cell=width/cols,height=Math.ceil(240+Math.ceil(selected.length/cols)*cell);
  if(format!=='html'&&width*height>24e6)errors.push('Canvas pixel budget exceeded; reduce width or increase columns');
  if(options.resolution!=='original')warnings.push('Thumbnail proof only');
  if(format!=='html'&&width/g.physicalWidth<g.dpi)warnings.push('Output width below requested physical width × DPI');
  for(const {row} of selected){if(!row.thumbnail&&options.resolution!=='original')errors.push('Missing thumbnail: '+row.name);if(options.resolution==='original'&&Math.min(Number(row.width)||0,Number(row.height)||0)<cell-g.margin*2)warnings.push('Source may be too small for its cell: '+row.name);}
  return {errors,warnings,width,height,cols,genome:g};
 }
 const enc=new TextEncoder();
 function crc32(bytes){let c=0xffffffff;for(const b of bytes){c^=b;for(let i=0;i<8;i++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
 async function zip(entries){
  const chunks=[],central=[];let offset=0,centralSize=0;
  for(const entry of entries){if(!/^[a-zA-Z0-9_.-]+$/.test(entry.name))throw Error('QC_PACKAGE: unsafe filename');const name=enc.encode(entry.name),bytes=new Uint8Array(await entry.blob.arrayBuffer()),crc=crc32(bytes);
   if(offset+bytes.length>40*1024*1024)throw Error('QC_PACKAGE: 40 MiB package limit');
   const local=new Uint8Array(30+name.length),l=new DataView(local.buffer);l.setUint32(0,0x04034b50,true);l.setUint16(4,20,true);l.setUint16(12,33,true);l.setUint32(14,crc,true);l.setUint32(18,bytes.length,true);l.setUint32(22,bytes.length,true);l.setUint16(26,name.length,true);local.set(name,30);
   const dir=new Uint8Array(46+name.length),d=new DataView(dir.buffer);d.setUint32(0,0x02014b50,true);d.setUint16(4,20,true);d.setUint16(6,20,true);d.setUint16(14,33,true);d.setUint32(16,crc,true);d.setUint32(20,bytes.length,true);d.setUint32(24,bytes.length,true);d.setUint16(28,name.length,true);d.setUint32(42,offset,true);dir.set(name,46);chunks.push(local,bytes);central.push(dir);offset+=local.length+bytes.length;centralSize+=dir.length;
  }
  const end=new Uint8Array(22),e=new DataView(end.buffer);e.setUint32(0,0x06054b50,true);e.setUint16(8,entries.length,true);e.setUint16(10,entries.length,true);e.setUint32(12,centralSize,true);e.setUint32(16,offset,true);return new Blob([...chunks,...central,end],{type:'application/zip'});
 }
 async function packageProduct(product,config,qc,picks,options,originals=[]){
  const sha=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',await product.blob.arrayBuffer())),x=>x.toString(16).padStart(2,'0')).join('');
  const manifest={schema:1,created:new Date().toISOString(),file:product.name,sha256:sha,bytes:product.blob.size,configuration:config,qualityControl:qc,sourceMode:options.resolution,rightsAttested:!!options.rights,assets:picks.filter(p=>p.chosen).map(p=>({name:p.row.name,sourceId:p.row.key,savedHash:p.row.saved,width:p.row.width,height:p.row.height})),status:'draft; human approval required'};
  if(originals.length){
   manifest.originals=[];
   for(const {name,blob} of originals){
    const sha256=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',await blob.arrayBuffer())),x=>x.toString(16).padStart(2,'0')).join('');
    manifest.originals.push({name,bytes:blob.size,sha256});
   }
  }
  const json=new Blob([JSON.stringify(manifest,null,2)],{type:'application/json'});
  const readme=new Blob(['777 PRODUCTION PACKAGE\nReview output, rights, source identity, color, trim and supplier requirements before delivery.\nDPI is a planning target, not embedded print certification.\nSee manifest.json for checks and SHA-256.'],{type:'text/plain'});
  return {name:product.name.replace(/\.[^.]+$/,'')+'-package.zip',blob:await zip([{name:product.name,blob:product.blob},{name:'manifest.json',blob:json},{name:'README.txt',blob:readme},...originals])};
 }
 return {defaults,normalize,preflight,zip,crc32,packageProduct};
})();