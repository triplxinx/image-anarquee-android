#!/usr/bin/env python3
"""777 Foundry media worker. Runs locally in Termux; never publishes."""
import argparse, fcntl, hashlib, json, os, pathlib, shutil, sqlite3, subprocess, time

EXT = {".mp4":"video", ".mov":"video", ".mkv":"video", ".webm":"video",
       ".mp3":"audio", ".wav":"audio", ".flac":"audio", ".m4a":"audio", ".ogg":"audio",
       ".jpg":"image", ".jpeg":"image", ".png":"image", ".webp":"image", ".tif":"image", ".tiff":"image",
       ".pdf":"pdf", ".txt":"text"}
def signature(p):
    s=p.stat()
    return f"{s.st_size}:{s.st_mtime_ns}"
def call(args, timeout=3600):
    # Bound log size, and never invoke a shell for media paths.
    with open(os.devnull,"wb") as sink:
        subprocess.run(args, stdin=subprocess.DEVNULL, stdout=sink, stderr=sink,
                       check=True, timeout=timeout)
def process(src, stage, kind, recipe):
    width, image_size, crf = {"compact":(854,1000,28),"balanced":(1280,1600,24),"quality":(1920,2400,19)}[recipe["profile"]]
    p=str(src)
    if kind=="video":
        call(["ffmpeg","-nostdin","-v","error","-y","-i",p,"-map","0:v:0","-map","0:a:0?",
              "-vf",f"scale=w='min({width},iw)':h=-2","-c:v","libx264","-preset","veryfast","-crf",str(crf),
              "-c:a","aac","-b:a","128k","-movflags","+faststart",str(stage/"mobile.mp4")])
        call(["ffmpeg","-nostdin","-v","error","-y","-i",p,"-frames:v","1",
              "-vf","scale=640:-2",str(stage/"poster.jpg")])
    elif kind=="audio":
        call(["ffmpeg","-nostdin","-v","error","-y","-i",p,"-vn","-c:a","aac","-b:a","128k",str(stage/"audio.m4a")])
    elif kind=="image":
        call(["magick","-limit","memory","128MiB","-limit","map","256MiB",p+"[0]",
              "-auto-orient","-thumbnail",f"{image_size}x{image_size}>","-strip","-quality","85",str(stage/"preview.jpg")])
    elif kind=="pdf":
        call(["pdftoppm","-f","1","-l","1","-scale-to","1200","-jpeg","-singlefile",p,str(stage/"cover")])
        call(["pdftotext","-layout",p,str(stage/"text.txt")])
    elif kind=="text":
        shutil.copyfile(src,stage/"text.txt")
    if recipe["metadata"] and kind in ("image","pdf"):
        # Keep only an explicit non-location allowlist.
        with (stage/"metadata.json").open("wb") as out:
            subprocess.run(["exiftool","-json","-FileType","-MIMEType","-ImageWidth","-ImageHeight","-PageCount",p],
                           stdout=out,stderr=subprocess.DEVNULL,check=True,timeout=60)
    if recipe["ocr"] and kind=="image":
        call(["tesseract",str(stage/"preview.jpg"),str(stage/"ocr"),"-l","eng"],timeout=300)
    if recipe["ocr"] and kind=="pdf" and not (stage/"text.txt").read_text(encoding="utf8",errors="replace").strip():
        # Bounded fallback: first ten pages, one page at a time.
        import tempfile
        with (stage/"ocr.txt").open("w",encoding="utf8") as out:
            for page in range(1,11):
                with tempfile.TemporaryDirectory() as td:
                    base=pathlib.Path(td)/"page"
                    try: call(["pdftoppm","-f",str(page),"-l",str(page),"-r","180","-png","-singlefile",p,str(base)],timeout=120)
                    except subprocess.CalledProcessError:
                        if page==1: raise
                        break
                    img=base.with_suffix(".png")
                    if not img.exists(): break
                    call(["tesseract",str(img),str(base),"-l","eng"],timeout=300)
                    out.write(f"\\n--- Page {page} ---\\n"+base.with_suffix(".txt").read_text(encoding="utf8",errors="replace"))
    if recipe["metadata"] and kind in ("video","audio"):
        with (stage/"metadata.json").open("wb") as out:
            subprocess.run(["ffprobe","-v","error","-show_format","-show_streams","-of","json",p],
                           stdout=out,stderr=subprocess.DEVNULL,check=True,timeout=60)
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("root",type=pathlib.Path)
    parser.add_argument("--once",action="store_true")
    parser.add_argument("--settle",type=int,default=20)
    parser.add_argument("--poll",type=int,default=10)
    parser.add_argument("--retry-failed",action="store_true")
    parser.add_argument("--profile",choices=["compact","balanced","quality"],default="balanced")
    parser.add_argument("--ocr",action="store_true")
    parser.add_argument("--metadata",action="store_true")
    a=parser.parse_args()
    recipe={"profile":a.profile,"ocr":a.ocr,"metadata":a.metadata}
    recipe_key=json.dumps(recipe,sort_keys=True)
    root=a.root.resolve(strict=True)
    if not root.is_dir(): raise SystemExit("Workspace is not a directory")
    state=pathlib.Path.home()/".local/share/777-media-queue"/hashlib.sha256(str(root).encode()).hexdigest()[:24]
    state.mkdir(parents=True,exist_ok=True,mode=0o700)
    with (state/"lock").open("w") as lock:
        try: fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        except BlockingIOError: raise SystemExit("Worker already running")
        db=sqlite3.connect(state/"queue.sqlite3")
        db.execute("create table if not exists jobs (id text primary key, name text, sig text, kind text, state text, attempts integer default 0, due real default 0, error text default '')")
        if "recipe" not in {r[1] for r in db.execute("pragma table_info(jobs)")}:
            db.execute("alter table jobs add column recipe text not null default ''")
        db.execute("update jobs set state='queued' where state='running'")
        if a.retry_failed: db.execute("update jobs set state='queued',attempts=0,due=0 where state='failed'")
        db.commit()
        out=root/"777-Processed"
        out.mkdir(exist_ok=True)
        if out.is_symlink() or out.resolve().parent!=root: raise SystemExit("Unsafe output directory")
        seen={}
        while True:
            now=time.time()
            present=set()
            for p in root.iterdir():
                if p.name.startswith(".") or p.is_symlink() or not p.is_file() or p.suffix.lower() not in EXT: continue
                try: sig=signature(p)
                except OSError: continue
                present.add(p.name)
                prev=seen.get(p.name)
                if not prev or prev[0]!=sig:
                    seen[p.name]=(sig,now)
                    if a.settle>0: continue
                    prev=(sig,now)
                if now-prev[1]<a.settle: continue
                key=hashlib.sha256((p.name+"\0"+sig+"\0"+recipe_key).encode()).hexdigest()
                db.execute("insert or ignore into jobs(id,name,sig,kind,state,recipe) values(?,?,?,?,'queued',?)",(key,p.name,sig,EXT[p.suffix.lower()],recipe_key))
            seen={k:v for k,v in seen.items() if k in present}
            db.commit()
            row=db.execute("select id,name,sig,kind,attempts,recipe from jobs where state='queued' and due<=? order by rowid limit 1",(now,)).fetchone()
            if row:
                key,name,sig,kind,attempts,saved_recipe=row
                job_recipe=json.loads(saved_recipe) if saved_recipe else {"profile":"balanced","ocr":False,"metadata":True}
                src=root/name
                final=out/key
                stage=out/("."+key+".partial")
                db.execute("update jobs set state='running' where id=?",(key,));db.commit()
                try:
                    if src.is_symlink() or signature(src)!=sig: raise ValueError("Input changed or removed")
                    if not final.exists():
                        if shutil.disk_usage(root).free<256*1024*1024: raise OSError("Low workspace storage")
                        if stage.is_symlink(): raise OSError("Unsafe staging path")
                        if stage.exists(): shutil.rmtree(stage)
                        stage.mkdir()
                        process(src,stage,kind,job_recipe)
                        if signature(src)!=sig: raise ValueError("Input changed during processing")
                        (stage/"manifest.json").write_text(json.dumps({"source":name,"signature":sig,"kind":kind,"recipe":job_recipe}),encoding="utf8")
                        stage.rename(final)
                    if final.is_symlink() or not (final/"manifest.json").is_file(): raise OSError("Invalid output")
                    db.execute("update jobs set state='done',error='' where id=?",(key,))
                except Exception as e:
                    attempts+=1
                    db.execute("update jobs set state=?,attempts=?,due=?,error=? where id=?",("failed" if attempts>=5 or isinstance(e,ValueError) else "queued",attempts,time.time()+min(3600,30*2**attempts),str(e)[:500],key))
                db.commit()
            status={"updated":time.time(),"counts":dict(db.execute("select state,count(*) from jobs group by state")),
                    "recent":[dict(zip(("name","kind","state","attempts","error"),r)) for r in db.execute("select name,kind,state,attempts,error from jobs order by rowid desc limit 20")]}
            tmp=state/"status.tmp";tmp.write_text(json.dumps(status,indent=2),encoding="utf8");tmp.replace(state/"status.json")
            print(json.dumps(status["counts"]),flush=True)
            if a.once: break
            time.sleep(max(1,a.poll) if not row else 2)
if __name__=="__main__": main()
