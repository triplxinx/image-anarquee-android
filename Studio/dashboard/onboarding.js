'use strict';
(()=>{
  const get=id=>document.getElementById(id);
  const dialog=get('welcome');
  const picker=get('welcome-track'), lessons=get('welcome-lessons');
  const resume=get('resume-training'), heading=get('welcome-title');
  const note=get('welcome-note'), example=get('welcome-examples');
  const action=get('welcome-action'), status=get('welcome-status'), progress=get('welcome-progress');
  const back=get('welcome-back'), next=get('welcome-next');
  const byId=new Map(window.FoundryLessons.map(lesson=>[lesson.id,lesson]));
  const tracks=window.FoundryTracks;
  const key='777.onboarding.v1';
  const setupIntroRevision=1;
  const object=value=>value && typeof value==='object' && !Array.isArray(value) ? value : {};
  let saved={};
  try{saved=object(JSON.parse(localStorage.getItem(key)));}catch{}
  const state={
    seen:saved.seen===true,
    current:byId.has(saved.current)?saved.current:tracks[0].lessons[0],
    track:tracks.some(item=>item.id===saved.track && item.lessons.includes(saved.current))?saved.track:saved.seen===true?'all':'start',
    completed:object(saved.completed),
    checks:object(saved.checks),
    notes:object(saved.notes),
    examples:saved.examples===true,
    practicing:byId.has(saved.practicing)?saved.practicing:null,
    setupReturn:typeof saved.setupReturn==='string'?saved.setupReturn:null,
    setupIntroRevision:Number.isInteger(saved.setupIntroRevision)?saved.setupIntroRevision:0
  };
  const track=()=>tracks.find(item=>item.id===state.track);
  const lesson=()=>byId.get(state.current);
  const done=item=>state.completed[item.id]===item.rev;
  const checks=item=>{
    const saved=state.checks[item.id];
    return saved?.rev===item.rev && Array.isArray(saved.steps)?saved.steps:[];
  };

  function message(text){
    status.textContent=text;
    status.hidden=!text;
  }
  function persist(){
    try{localStorage.setItem(key,JSON.stringify(state));}
    catch{message('This device could not save guide progress. Export Markdown to keep your notes.');}
  }
  function updateResume(){
    resume.textContent=state.setupReturn?'Return to setup':state.practicing?'Return to lesson':'Setup & onboarding';
    resume.setAttribute('aria-label',state.practicing&&!state.setupReturn
      ?resume.textContent+' · '+byId.get(state.practicing).title:resume.textContent);
  }
  function showPane(setup){
    get('setup-panel').hidden=!setup;
    get('setup-nav').hidden=!setup;
    get('welcome-reference').hidden=setup;
    get('welcome-reference-nav').hidden=setup;
    dialog.setAttribute('aria-labelledby',setup?'setup-title':'welcome-title');
    if(!dialog.open)dialog.showModal();
    dialog.scrollTop=0;
  }
  function leaveSetup(id){
    state.setupReturn=id;
    persist();
    updateResume();
    dialog.close();
  }
  function openSetup(id=state.setupReturn){
    window.FoundrySetup.render(leaveSetup,open,id);
    showPane(true);
    state.seen=true;
    state.setupReturn=null;
    state.setupIntroRevision=Math.max(state.setupIntroRevision,setupIntroRevision);
    persist();
    updateResume();
    if(id){
      const row=[...get('setup-tasks').querySelectorAll('details')].find(item=>item.dataset.setupId===id);
      row?.scrollIntoView({block:'nearest'});
      if(row){row.querySelector('summary').focus({preventScroll:true});return;}
    }
    get('setup-title').focus({preventScroll:true});
  }
  function paint(){
    const item=lesson(), active=track(), index=active.lessons.indexOf(item.id);
    picker.value=active.id;
    lessons.replaceChildren(...active.lessons.map(id=>{
      const entry=byId.get(id);
      const suffix=done(entry)?' (complete)':state.completed[id]?' (revised)':'';
      return new Option(entry.title+suffix,id);
    }));
    lessons.value=item.id;
    heading.textContent=item.title;
    get('welcome-description').textContent=item.why;
    progress.textContent=active.lessons.filter(id=>done(byId.get(id))).length+' of '+active.lessons.length+' complete'
      +(state.completed[item.id] && !done(item)?' · This lesson has been revised.':'');
    get('welcome-flow').replaceChildren(...item.flow.map(text=>{
      const li=document.createElement('li');
      li.textContent=text;
      return li;
    }));
    const checked=checks(item);
    get('welcome-steps').replaceChildren(...item.steps.map((text,i)=>{
      const li=document.createElement('li'), label=document.createElement('label'), control=document.createElement('input');
      control.type='checkbox';
      control.checked=checked.includes(i);
      control.onchange=()=>{
        const updated=new Set(checks(item));
        if(control.checked)updated.add(i);else updated.delete(i);
        state.checks[item.id]={rev:item.rev,steps:[...updated]};
        persist();
      };
      label.append(control,text);
      li.append(label);
      return li;
    }));
    example.open=state.examples;
    get('welcome-example').textContent=item.example;
    note.value=typeof state.notes[item.id]==='string'?state.notes[item.id]:'';
    get('welcome-notes').open=Boolean(note.value);
    const hasNative=item.native && typeof window.ArchiveNative?.[item.native]==='function';
    action.textContent=hasNative?item.nativeLabel:'Open '+names[item.tab];
    back.disabled=index===0;
    const last=index===active.lessons.length-1;
    next.textContent=done(item)?(last?'Close guide':'Next lesson'):(last?'Complete & close':'Complete & continue');
    updateResume();
  }
  function select(id,{focus=false}={}){
    state.current=id;
    message('');
    paint();
    persist();
    if(focus){dialog.scrollTop=0;heading.focus({preventScroll:true});}
  }
  function open(id=state.practicing||state.current){
    if(!byId.has(id))return;
    if(!track().lessons.includes(id)){
      state.track=(tracks.find(item=>item.id!=='all' && item.lessons.includes(id))||tracks[0]).id;
    }
    state.seen=true;
    state.practicing=null;
    select(id);
    showPane(false);
    heading.focus({preventScroll:true});
  }

  picker.replaceChildren(...tracks.map(item=>new Option(item.title,item.id)));
  picker.onchange=()=>{
    state.track=picker.value;
    const {lessons:ids}=track();
    const id=ids.find(id=>!done(byId.get(id)))||ids[0];
    select(id);
  };
  lessons.onchange=()=>select(lessons.value,{focus:true});
  back.onclick=()=>select(track().lessons[track().lessons.indexOf(state.current)-1],{focus:true});
  next.onclick=()=>{
    const item=lesson(), ids=track().lessons, following=ids[ids.indexOf(item.id)+1];
    state.completed[item.id]=item.rev;
    if(following)select(following,{focus:true});
    else{persist();dialog.close();}
  };
  example.ontoggle=()=>{
    if(state.examples===example.open)return;
    state.examples=example.open;
    persist();
  };
  note.oninput=()=>{
    if(note.value)state.notes[state.current]=note.value;
    else delete state.notes[state.current];
    persist();
  };
  action.onclick=()=>{
    const item=lesson(), launch=item.native && window.ArchiveNative?.[item.native];
    if(typeof launch==='function'){
      try{window.ArchiveNative[item.native]();}
      catch{message('Could not open this Android workspace. Try its button in the dashboard header.');return;}
    }else location.hash=item.tab;
    state.practicing=item.id;
    persist();
    updateResume();
    dialog.close();
    if(typeof launch!=='function')get('content').focus({preventScroll:true});
  };
  get('welcome-markup').onclick=async ()=>{
    const item=lesson(), checked=checks(item);
    const markdown=[
      '# '+item.title, item.why,
      '## Workflow\n'+item.flow.join(' → '),
      '## Practice checklist\n'+item.steps.map((text,i)=>'- ['+(checked.includes(i)?'x':' ')+'] '+text).join('\n'),
      '## Optional practice example\n'+item.example,
      note.value.trim()?'## My notes\n'+note.value.trim():''
    ].filter(Boolean).join('\n\n')+'\n';
    try{
      await window.CurationManufacture.save({name:'777-lesson-'+item.id+'.md',blob:new Blob([markdown],{type:'text/markdown'})});
      message(window.ArchiveNative?.saveFile?'Choose a destination in Android’s save dialog.':'Markdown download requested.');
    }catch(error){message(error.message||'Could not export Markdown.');}
  };

  get('show-welcome').onclick=()=>openSetup();
  resume.onclick=()=>state.setupReturn||!state.practicing?openSetup():open();
  get('setup-close').onclick=()=>dialog.close();
  get('setup-reference').onclick=()=>open();
  get('welcome-skip').onclick=()=>openSetup();
  window.openFoundryLesson=open;
  window.openFoundrySetup=openSetup;
  window.refreshFoundrySetup=window.FoundrySetup.refresh;
  if(state.setupIntroRevision<setupIntroRevision)openSetup();else updateResume();
})();
