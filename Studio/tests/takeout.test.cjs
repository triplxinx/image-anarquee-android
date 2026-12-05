const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const {deflateRawSync}=require('node:zlib');

const sandbox={window:{},Blob,TextDecoder,DecompressionStream};
const context=vm.createContext(sandbox);
for(const file of ['media-catalog.js','album-sources.js']){
  vm.runInContext(fs.readFileSync(require('node:path').join(__dirname,'../dashboard',file),'utf8'),context);
}
const {discover,zipEntries}=sandbox.window.AlbumSources;

function crc32(buffer){
  let crc=0xffffffff;
  for(const byte of buffer){
    crc^=byte;
    for(let i=0;i<8;i++)crc=(crc>>>1)^((crc&1)?0xedb88320:0);
  }
  return (crc^0xffffffff)>>>0;
}

function zip(name,files,{zip64=false}={}){
  let offset=0;
  const local=[], central=[];
  for(const [path,content,method=8] of files){
    const filename=Buffer.from(path),data=Buffer.from(content);
    const packed=method===8?deflateRawSync(data):data;
    const header=Buffer.alloc(30), row=Buffer.alloc(46), extra=Buffer.alloc(zip64?28:0);
    header.writeUInt32LE(0x04034b50);
    header.writeUInt16LE(method,8);
    header.writeUInt32LE(crc32(data),14);
    header.writeUInt16LE(filename.length,26);
    row.writeUInt32LE(0x02014b50);
    row.writeUInt16LE(method,10);
    row.writeUInt32LE(crc32(data),16);
    row.writeUInt32LE(zip64?0xffffffff:packed.length,20);
    row.writeUInt32LE(zip64?0xffffffff:data.length,24);
    row.writeUInt16LE(filename.length,28);
    row.writeUInt16LE(extra.length,30);
    row.writeUInt32LE(zip64?0xffffffff:offset,42);
    if(zip64){
      extra.writeUInt16LE(1,0);
      extra.writeUInt16LE(24,2);
      extra.writeBigUInt64LE(BigInt(data.length),4);
      extra.writeBigUInt64LE(BigInt(packed.length),12);
      extra.writeBigUInt64LE(BigInt(offset),20);
    }
    central.push(row,filename,extra);
    local.push(header,filename,packed);
    offset+=header.length+filename.length+packed.length;
  }
  const directory=Buffer.concat(central);
  const end=Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50);
  end.writeUInt16LE(zip64?0xffff:files.length,8);
  end.writeUInt16LE(zip64?0xffff:files.length,10);
  end.writeUInt32LE(zip64?0xffffffff:directory.length,12);
  end.writeUInt32LE(zip64?0xffffffff:offset,16);
  const parts=[...local,directory];
  if(zip64){
    const record=Buffer.alloc(56),locator=Buffer.alloc(20);
    record.writeUInt32LE(0x06064b50);
    record.writeBigUInt64LE(44n,4);
    record.writeBigUInt64LE(BigInt(files.length),24);
    record.writeBigUInt64LE(BigInt(files.length),32);
    record.writeBigUInt64LE(BigInt(directory.length),40);
    record.writeBigUInt64LE(BigInt(offset),48);
    locator.writeUInt32LE(0x07064b50);
    locator.writeBigUInt64LE(BigInt(offset+directory.length),8);
    locator.writeUInt32LE(1,16);
    parts.push(record,locator);
  }
  return Object.assign(new Blob([...parts,end]),{name});
}

test('groups named Takeout albums across parts and skips metadata and unrelated exports',async()=>{
  const files=[
    zip('part1.zip',[
      ['Takeout/Google Photos/Seattle/one.jpg','one'],
      ['Takeout/Google Photos/Seattle/one.jpg.supplemental-metadata.json','{}'],
      ['Takeout/Google Photos/Seattle/clip.mov','movie'],
      ['Takeout/Drive/private.jpg','outside']
    ]),
    zip('part2.zip',[
      ['Takeout/Google Photos/Seattle/two.png','two',0],
      ['Takeout/Google Photos/Portraits/foto.jpg','three']
    ],{zip64:true}),
    Object.assign(new Blob(['truncated']),{name:'bad.zip'})
  ];
  const result=await discover(files);
  const seattle=result.albums.find(album=>album.name==='Seattle');
  assert.equal(seattle.entries.length,3);
  assert.equal(seattle.skipped,0);
  assert.equal(await (await seattle.entries[0].blob()).text(),'one');
  assert.equal(await (await seattle.entries[1].blob()).text(),'movie');
  assert.equal(await (await seattle.entries[2].blob()).text(),'two');
  assert.equal(result.albums.length,2);
  assert.match(result.errors[0],/bad\.zip: ZIP directory missing/);
});

test('reads a plain album ZIP through bounded random reads and defers image bytes',async()=>{
  const blob=zip('Street.zip',[['IMG.png','photo',0]]);
  const reads=[];
  const file={name:blob.name,id:'picked-zip',size:blob.size,read(start,length){
    reads.push([start,length]);
    return blob.slice(start,start+length);
  }};
  const result=await discover([file]);
  assert.equal(result.albums[0].name,'Street');
  assert.equal(reads.length,2);
  const entry=(await zipEntries(file))[0];
  assert.equal(entry.source.archive,'picked-zip');
  assert.equal(reads.length,4);
  assert.equal(await (await entry.blob()).text(),'photo');
  assert.equal(reads.length,6);
});

test('rejects a ZIP whose entry contents disagree with the directory checksum',async()=>{
  const blob=zip('Damaged.zip',[['IMG.png','original',0]]);
  const bytes=new Uint8Array(await blob.arrayBuffer());
  bytes[30+'IMG.png'.length]^=1;
  const [entry]=await zipEntries(new Blob([bytes]));
  await assert.rejects(entry.blob(),/checksum differs/);
});
