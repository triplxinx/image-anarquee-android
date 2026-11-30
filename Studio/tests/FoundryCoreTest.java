package com.xxxink.foundry;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class FoundryCoreTest {
    private static void require(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    private interface Checked {void run()throws Exception;}
    private static void rejects(Checked work)throws Exception {
        try{work.run();throw new AssertionError("Expected failure");}
        catch(IOException expected){}
    }
    private static byte[] zip(String path)throws IOException{
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(output)){
            zip.putNextEntry(new ZipEntry(path));zip.write(DraftStore.bytes("invalid"));zip.closeEntry();
        }
        return output.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("foundry-test-");
        try{
            DraftStore store=new DraftStore(root.toFile());
            String html="<!doctype html><html><head><script>window.fixture=1;</script></head><body><main><p id='one'>Original</p><p>Second</p></main></body></html>";
            Map<String,byte[]> seed=new TreeMap<>();
            seed.put("index.html",DraftStore.bytes(html));seed.put("base.css",DraftStore.bytes("p{color:#333}"));
            DraftStore.Revision base=store.seed(seed);
            require(store.publicFile("index.html")==null,"unpublished data leaked");
            store.fork("alternate",base.id);
            SiteMarkup markup=new SiteMarkup(html);
            int first=0,second=0,section=0;
            for(int i=0;i<markup.nodes.size();i++){
                SiteMarkup.Node node=markup.nodes.get(i);
                if(node.tag.equals("main"))section=i;
                if(!node.tag.equals("p"))continue;
                if(node.attributes.containsKey("id"))first=i;else second=i;
            }
            require(markup.preview("data-test").contains("data-test=\""+first+"\""),"missing inspector IDs");
            String edited=markup.text(first,"Draft <text>");
            require(edited.contains("Draft &lt;text&gt;"),"failed to escape text");
            require(edited.contains("<script>window.fixture=1;</script>"),"destroyed original script");
            require(markup.style(first,"width","240px",390).contains("@media(max-width:390px)"),"breakpoint lost");
            String moved=markup.move(second,first,false);
            require(moved.indexOf("Second")<moved.indexOf("Original"),"move failed");
            require(markup.insert(section,"<h2>Widget</h2>").contains("<h2>Widget</h2></main>"),"component insert failed");
            final int movingMain=section,movingChild=first;
            rejects(()->markup.move(movingMain,movingChild,true));
            rejects(()->store.importZip("main",base.id,new ByteArrayInputStream(zip("../index.html"))));
            rejects(()->store.importZip("main",base.id,new ByteArrayInputStream(zip("private/index.html"))));
            rejects(()->store.edit("main",base.id,"secrets.txt",DraftStore.bytes("unsafe")));
            DraftStore.Revision next=store.edit("main",base.id,"index.html",DraftStore.bytes(edited));
            require(store.head("alternate").id.equals(base.id),"branch changed concurrently");
            rejects(()->store.edit("main",base.id,"base.css",DraftStore.bytes("body{}")));
            require(store.step("main",next.id,false).id.equals(base.id),"undo failed");
            require(store.step("main",base.id,true).id.equals(next.id),"redo failed");
            CountDownLatch start=new CountDownLatch(1);
            ExecutorService editors=Executors.newFixedThreadPool(2);
            Callable<Boolean> editA=()->{start.await();try{store.edit("main",next.id,"a.css",DraftStore.bytes("a{}"));return true;}catch(IOException err){return false;}};
            Callable<Boolean> editB=()->{start.await();try{store.edit("main",next.id,"b.css",DraftStore.bytes("b{}"));return true;}catch(IOException err){return false;}};
            Future<Boolean> aa=editors.submit(editA),bb=editors.submit(editB);start.countDown();
            require(aa.get()!=bb.get(),"concurrent edits overwrote one another");editors.shutdown();
            FoundryJobs jobs=new FoundryJobs(store);
            DraftStore.Revision chosen=store.head("main");
            FoundryJobs.Job job=jobs.create("main",chosen.id);
            rejects(()->jobs.execute(job.id));
            require(jobs.dryRun(job.id).stage==FoundryJobs.Stage.APPROVE,"dry run failed");
            jobs.approve(job.id);
            String receipt=store.publishJob("main",chosen.id,null,job.id);
            require(jobs.execute(job.id).receipt.equals(receipt),"publication retry created a second receipt");
            require(store.published().equals(chosen.id),"release pointer failed");
            require(store.releaseHistory().size()==1,"duplicate release receipt");
            rejects(()->store.publicFile("private/index.html"));
            rejects(()->store.publicFile("../index.html"));
            rejects(()->store.publicFile("%2e%2e/index.html"));
            DraftStore.Revision draft=store.edit("main",chosen.id,"index.html",DraftStore.bytes("<h1>Second release</h1>"));
            require(!Files.readString(store.publicFile("index.html").toPath()).contains("Second release"),"draft leaked");
            Files.write(root.resolve(".writing-interrupted"),DraftStore.bytes("partial switch"));
            require(new DraftStore(root.toFile()).published().equals(chosen.id),"crash replaced release pointer");
            rejects(()->store.publish("main",draft.id,null));
            store.publish("main",draft.id,chosen.id);
            store.rollback(chosen.id,draft.id);
            require(store.published().equals(chosen.id),"rollback did not restore old generation");
            DraftStore.Revision bad=store.edit("main",draft.id,"notes.txt",DraftStore.bytes("-----BEGIN PRIVATE KEY-----"));
            rejects(()->store.publish("main",bad.id,chosen.id));
            require(store.published().equals(chosen.id),"failed validation touched release");
            ByteArrayOutputStream exported=new ByteArrayOutputStream();store.export(chosen,exported);
            require(store.importZip("alternate",base.id,new ByteArrayInputStream(exported.toByteArray())).files.equals(chosen.files),"ZIP round-trip differs");
            System.out.println("Foundry core passed: isolation, source preservation, branches, undo/redo, collisions, crash recovery, approval, rollback, secrets and ZIP.");
        }finally{
            try(java.util.stream.Stream<Path> all=Files.walk(root)){
                for(Path item:(Iterable<Path>)all.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(item);
            }
        }
    }
}
