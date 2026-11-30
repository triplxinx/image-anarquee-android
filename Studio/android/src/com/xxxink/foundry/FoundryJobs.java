package com.xxxink.foundry;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Fixed, typed publication DAG. Transitions are durable and approval binds the inspected revision. */
final class FoundryJobs {
    enum Stage { INGEST, HASH, VALIDATE, APPROVE, PUBLISH, DONE, CANCELED }
    private final DraftStore store;
    FoundryJobs(DraftStore store){this.store=store;}
    static final class Job {
        final String id,branch,revision,release,receipt;
        final Stage stage;
        Job(String id,String branch,String revision,String release,Stage stage,String receipt){
            this.id=id;this.branch=branch;this.revision=revision;this.release=release;this.stage=stage;this.receipt=receipt;
        }
    }
    private Path locate(String id)throws IOException{
        if(id==null||!id.matches("[a-f0-9-]{36}"))throw new IOException("Invalid job");
        return store.jobs().resolve(id);
    }
    Job get(String id)throws IOException{
        List<String> lines=Files.readAllLines(locate(id),StandardCharsets.UTF_8);
        return new Job(id,lines.get(0),lines.get(1),lines.get(2).equals("-")?null:lines.get(2),
            Stage.valueOf(lines.get(3)),lines.get(4));
    }
    List<Job> list()throws IOException{
        ArrayList<Job> jobs=new ArrayList<>();
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(store.jobs())){
            for(Path file:stream){
                String id=file.getFileName().toString();if(id.matches("[a-f0-9-]{36}"))jobs.add(get(id));
            }
        }
        Collections.reverse(jobs);return jobs;
    }
    private Job save(Job job,Stage stage,String receipt)throws IOException{
        DraftStore.atomic(locate(job.id),DraftStore.bytes(job.branch+"\n"+job.revision+"\n"+
            (job.release==null?"-":job.release)+"\n"+stage.name()+"\n"+receipt+"\n"));
        return new Job(job.id,job.branch,job.revision,job.release,stage,receipt);
    }
    Job create(String branch,String revision)throws IOException{
        store.revision(revision);
        Job initial=new Job(UUID.randomUUID().toString(),branch,revision,store.published(),Stage.INGEST,"-");
        return save(initial,Stage.INGEST,"-");
    }
    Job dryRun(String id)throws IOException{
        Job job=get(id);
        if(job.stage==Stage.DONE||job.stage==Stage.CANCELED||job.stage==Stage.PUBLISH)throw new IOException("This job is closed or awaiting publication");
        DraftStore.Revision input=store.revision(job.revision);
        save(job,Stage.HASH,"-");
        for(String name:input.files.keySet()){
            File file=store.file(input,name);
            try(InputStream stream=new FileInputStream(file)){
                if(!DraftStore.hash(DraftStore.read(stream,DraftStore.MAX_FILE)).equals(input.files.get(name)))
                    throw new IOException("Hash mismatch for "+name);
            }
        }
        save(job,Stage.VALIDATE,"-");
        store.validate(input);
        return save(job,Stage.APPROVE,"-");
    }
    Job approve(String id)throws IOException{
        Job job=get(id);
        if(job.stage!=Stage.APPROVE)throw new IOException("Complete the dry run first");
        if(!store.head(job.branch).id.equals(job.revision)||!Objects.equals(store.published(),job.release))
            throw new IOException("Branch or release changed. Queue a fresh dry run.");
        return save(job,Stage.PUBLISH,"-");
    }
    Job execute(String id)throws IOException{
        Job job=get(id);
        if(job.stage!=Stage.PUBLISH)throw new IOException("Explicit approval required");
        String receipt=store.publishJob(job.branch,job.revision,job.release,job.id);
        return save(job,Stage.DONE,receipt);
    }
    Job cancel(String id)throws IOException{
        Job job=get(id);
        if(job.stage==Stage.PUBLISH)throw new IOException("Complete this approved publication or inspect release history first");
        if(job.stage==Stage.DONE)throw new IOException("Job already published");
        return save(job,Stage.CANCELED,"-");
    }
}
