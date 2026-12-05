const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs');
const path=require('node:path');
const context=vm.createContext({window:{},console,Blob,Math,Date,URL,TextEncoder,crypto:require('node:crypto').webcrypto});
for(const f of ['curation-genome.js','deliverable-genome.js','curation-manufacture.js','workdesk.js']){
 vm.runInContext(fs.readFileSync(path.join(__dirname,'../dashboard',f),'utf8'),context);
 Object.assign(context,context.window);
}
const G=context.window.CurationGenome,M=context.window.CurationManufacture,W=context.window.ArchiveWorkdesk;
test('seeded mutation is repeatable and respects locks',()=>{
 const g=G.preset(0),a=G.mutate(g,123,['theme','format']),b=G.mutate(g,123,['theme','format']);
 assert.equal(a.theme,g.theme);assert.equal(a.format,g.format);assert.equal(JSON.stringify(a),JSON.stringify(b));
});
test('ranking honors exclusions and limits',()=>{
 const rows=[{name:'industrial.jpg',palette:'cool',contrast:.2,width:1600,height:1200,group:'a'},{name:'excluded.jpg',palette:'warm',contrast:.3,width:1600,height:1200,group:'b'}];
 const r=G.rank(rows,'industrial',[],1,{exclude:'excluded'});assert.equal(r.length,1);assert.equal(r[0].row.name,'industrial.jpg');
});
test('perceptual hash distance and grouping',async()=>{
 const a='0'.repeat(64),b='1'+'0'.repeat(63),c='1'.repeat(64);
 assert.equal(M.distance(a,b),1);assert.equal(M.distance(a,c),64);assert.equal(M.distance('',b),65);
 const groups=await M.cluster([{visualHash:a},{visualHash:b},{visualHash:c}],1,()=>{});assert.equal(groups.length,2);assert.equal(groups[0].length,2);
});
test('commercial quote accounts for fee and rejects invalid values',()=>{
 assert.equal(W.commercialQuote({quoteHours:'3',quoteRate:'35',quoteCosts:'5',quoteFee:'3.5'}),113.99);
 assert.throws(()=>W.commercialQuote({quoteHours:'3',quoteRate:'35',quoteCosts:'5',quoteFee:'100'}));
});
test('manufacturing rejects empty selections, oversized selections and missing rights',async()=>{
 const p={chosen:true,row:{name:'x'}};
 await assert.rejects(M.manufacture([],G.defaults(),'x','html',()=>{}),/Select images/);
 await assert.rejects(M.manufacture([p,p],G.defaults(),'x','cover',()=>{}),/at most 1/);
 await assert.rejects(M.manufacture([p],G.defaults(),'x','cover',()=>{},{resolution:'original'}),/Confirm rights/);
});
test('deliverable genome preflight and package integrity',async()=>{
 const D=context.window.DeliverableGenome;
 const picks=[{chosen:true,row:{name:'test',thumbnail:new Blob(['test']),width:2400,height:2400,key:'a'}}];
 const options={resolution:'original',rights:true};
 const g=D.defaults(),qc=D.preflight(picks,'cover',options,g);
 assert.equal(qc.errors.length,0);
 assert.ok(D.preflight(picks,'diptych',options,g).errors.length);
 assert.ok(D.preflight(picks,'cover',{resolution:'original',rights:false},g).errors.length);
 assert.throws(()=>D.normalize({width:999999}));
 assert.equal(D.crc32(new TextEncoder().encode('123456789')),0xcbf43926);
 const output=await D.packageProduct({name:'test.png',blob:new Blob(['test'])},g,qc,picks,options);
 const bytes=Buffer.from(await output.blob.arrayBuffer());
 assert.equal(bytes.readUInt32LE(0),0x04034b50);
 assert.equal(bytes.readUInt32LE(bytes.length-22),0x06054b50);
 assert.equal(bytes.readUInt16LE(bytes.length-12),3);
 fs.writeFileSync(process.env.FOUNDRY_TEST_ZIP||'/tmp/foundry-test-package.zip',bytes);
});
test('repeated opportunity refresh keeps the work order, edits and approval',()=>{
 const workdesk=context.window.ArchiveWorkdesk;
 context.window.WorkOrder={refreshStrip(){}};
 const original={id:'existing',source:'https://example.com/lead?item=27&utm_source=first',board:'Test Board',
   name:'Edited brief',category:'design',draft:'Reviewed pitch',approval:'reviewed',assetSelection:'a'.repeat(64)};
 let rows=[original];
 workdesk.connect({read:()=>rows,write:value=>{rows=value;return true;}});
 const lead={url:'https://example.com/lead?utm_source=second&item=27',board:'Test Board',
   name:'Source title',category:'licensing',background:'Description',caveat:'Check terms'};
 const checked={checked:1,total:1,completed:['Test Board'],leads:[lead]};
 workdesk.receive(checked);
 workdesk.receive(checked);
 assert.equal(rows.length,1);
 assert.equal(rows[0].verified,true);
 for(const [key,value] of Object.entries(original))assert.equal(rows[0][key],value);
 workdesk.receive({checked:0,total:1,leads:[]});
 assert.equal(rows[0].verified,true);
 workdesk.receive({...checked,leads:[]});
 assert.equal(rows[0].verified,false);
 assert.equal(rows[0].draft,original.draft);
 assert.equal(rows[0].assetSelection,original.assetSelection);
});


test('rights review keeps timestamps, registrations and licensing flags distinct',()=>{
 const sandbox={window:{}};
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../dashboard/rights-ledger.js'),'utf8'),sandbox);
 const ledger=sandbox.window.RightsLedger;
 const row={review:{decision:'reviewed',considering:true,timestamp:{state:'pending'},registration:{number:'TEST'}}};
 assert.equal(ledger.status(row),'registered');
 assert.equal(ledger.matches(row,'timestamp-pending'),true);
 assert.equal(ledger.matches(row,'timestamp-verified'),false);
 assert.equal(ledger.matches(row,'reviewed'),true);
 assert.equal(ledger.state(row).considering,true);
 row.review.decision='excluded';
 assert.equal(ledger.status(row),'excluded');
 assert.equal(ledger.matches(row,'reviewed'),false);
});

test('public gallery suppression precedes recording a catalog exclusion',async()=>{
 const operations=[];
 const sandbox={window:{ArchiveNative:{managedGallery(action,input){
   operations.push([action,JSON.parse(input).hashes.length]);return '{}';
 }}},MediaCatalog:{async recordReview(ids,patch){operations.push([patch.decision,ids.length]);}}};
 vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../dashboard/rights-ledger.js'),'utf8'),sandbox);
 const ledger=sandbox.window.RightsLedger;
 await ledger.review(Array.from({length:501},(_,i)=>i.toString(16).padStart(64,'0')),{decision:'excluded'},'Test');
 assert.deepEqual(operations,[['suppress',500],['excluded',500],['suppress',1],['excluded',1]]);
});
