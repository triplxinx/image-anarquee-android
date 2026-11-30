const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs');
const path=require('node:path');
const context=vm.createContext({window:{},console,Blob,Math,Date,TextEncoder,crypto:require('node:crypto').webcrypto});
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