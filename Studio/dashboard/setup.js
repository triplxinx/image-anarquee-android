'use strict';
window.FoundrySetup=(()=>{
  const container=document.getElementById('setup-tasks');
  const native=window.ArchiveNative;
  const supports=method=>typeof native?.[method]==='function';
  const storageKey='ia-google-web-client';
  function clientId(){
    try{return localStorage.getItem(storageKey)||'';}
    catch{return '';}
  }
  const tasks=[
    {
      id:'takeout', title:'Import albums from Google Takeout', defaultOpen:true,
      description:'Open the Google Photos export page. Pick the albums you want and request ZIP files.',
      steps:supports('chooseTakeoutFolder')
        ?['Tap Search for Google Takeout ZIPs and choose a folder such as Documents/Google Takeout. This grants iMAG3 read access to that folder.',
          'Open Google Photos Takeout, pick your albums, and create the ZIP export. Save or move every downloaded ZIP part into the folder you chose.',
          'Return to iMAG3. It checks the folder and lists the albums in completed ZIPs for you to review.']
        :['Open Google Photos Takeout and create a ZIP export for your selected albums. Once Google finishes, download every part.',
          'Return to Album intake and add the ZIP files together.'],
      status:()=>TakeoutIntake.folderName()?'Auto-scan is on · '+TakeoutIntake.folderName()
        :supports('chooseTakeoutFolder')?'Choose a folder to enable auto-scan':'Import downloaded ZIPs in Album intake',
      actions:[
        ...(supports('chooseTakeoutFolder')?[{label:'Search for Google Takeout ZIPs',takeoutSearch:true}]:[]),
        {label:'Open Google Photos Takeout',takeoutOpen:true},
        {label:'Go to Album intake',tab:'albums',selector:'#takeout-intake'}
      ]
    },
    {
      id:'profile', title:'Profile and sales goal', description:'Set the name you work under, an optional reply address, and the revenue goal shown on the launch dashboard.',
      status:()=>hasWorkspaceProfile()?'Profile saved':'Default profile',
      form:()=>`<label>Display name<input name="name" maxlength="100" value="${esc(state.profile.name)}" required></label>
        <label>Public reply email<input name="email" type="email" maxlength="254" value="${esc(state.profile.email)}"></label>
        <label>Cash goal (USD)<input name="goal" type="number" min="1" step="1" value="${esc(state.profile.goal)}" required></label>`,
      save:values=>{if(!values.name.trim())throw Error('Enter a display name.');if(!saveWorkspaceProfile(values))throw Error('Profile could not be saved.');if(['launch','systems'].includes(current()))render();}
    },
    {
      id:'photos', title:'Photo and album sources',
      description:native?'Use the Android picker for device photos or an enabled cloud media provider. Import whole albums from Google Takeout ZIPs. A shared album link opens the album in Google Photos.':'Use files or an album ZIP without Google sign-in. For direct selection, enable the Google Photos Picker API in your Google Cloud project and use a web OAuth client authorized for this Studio origin. Save its public client ID here, then select photos from Album intake.',
      steps:['In Google Takeout, select Google Photos and choose the albums you want. Create a ZIP export and download every ZIP part.','In Album intake, add the ZIPs, select the named albums, then import. You can curate as soon as each album is indexed.'],
      status:()=>native?'Choose source in Android’s picker':clientId()?'Client ID saved · test selection in Album intake':'Files and ZIP ready · Google connection optional',
      form:native?null:()=>`<label>Google OAuth web client ID<input name="client" maxlength="200" value="${esc(clientId())}" placeholder="…apps.googleusercontent.com"></label>`,
      save:({client})=>{
        client=client.trim();
        if(client&&!/^[\w-]+\.apps\.googleusercontent\.com$/.test(client))throw Error('Enter a Google OAuth web client ID ending in .apps.googleusercontent.com.');
        if(client)localStorage.setItem(storageKey,client);else localStorage.removeItem(storageKey);
      },
      actions:[{label:'Import whole albums',tab:'albums',selector:'#takeout-intake'},{label:'Choose individual photos',tab:'albums',selector:'#photo-intake'}],
      lesson:'acquire'
    },
    {
      id:'production', title:'Curation and export settings',
      description:'Set these per album and deliverable. They control how assets are ranked, which source files render the output, its dimensions and crop, and whether a ZIP includes a manifest and preflight report.',
      steps:['Open an album’s Scan & curate panel. Supply the images you intend to work with, then set the brief, templates, and ranking controls.','After choosing your shortlist, open Manufacture selected deliverables and set the format and source quality. Under Deliverable Genome, set dimensions, color, layout, and packaging.','Run Check production quality against your actual selection before exporting.'],
      status:()=>'Configured per album',
      actions:[{label:'Open scan and curation',tab:'albums',selector:'[data-curation] summary'}],
      lesson:'manufacture'
    },
    {
      id:'licensing', title:'Licensing destination',
      description:'The saved HTTPS address is where web-hosted licensing offers open. On Android, the phone-host preference decides whether the app tries the local licensing host first. A saved address by itself does not check that the site is reachable.',
      status:s=>typeof s.usePhoneForOffers==='boolean'
        ?(s.usePhoneForOffers?'Phone preferred':'Web destination preferred')+' · '+(ArchiveLicensing.siteConfigured()?'web address saved':'default web address')
        :ArchiveLicensing.siteConfigured()?'Web address saved':'Default web address',
      form:()=>`<label>XXX!NK licensing site address<input type="url" name="site" required value="${esc(ArchiveLicensing.site())}"></label>`,
      save:({site})=>{
        ArchiveLicensing.configure(site);
        const currentField=document.querySelector('#licensing-site-form [name=site]');
        if(currentField)currentField.value=ArchiveLicensing.site();
      },
      actions:[{label:'Configure phone licensing host',native:'openPhoneHost'}],
      lesson:'offer'
    },
    {
      id:'website', title:'Website files and local hosting',
      description:'Choose the files Digital Foundry edits and the phone serves. The local server is separate from the public address and its tunnel.',
      steps:['Open 777 Website Setup. Use the built-in site or import the Webspace ZIP for the copy you want to edit.','Use Start when you want to preview on this phone at http://127.0.0.1:8087. Open Digital Foundry to work on a private draft.','For public access, open Connect 777 in Website Setup to set up the existing tunnel and verify that the public address reaches this phone. Enable Start tunnel with website in 777 Hosting to pair it with the Home Screen widget and Quick Settings tile.'],
      status:s=>typeof s.siteReady!=='boolean'?'Check in 777 Website Setup':s.localServerRunning?'Local server running · public access unverified':s.siteReady?'Website files ready · server stopped':'Choose website files',
      actions:[{label:'Open 777 Website Setup',native:'open777Setup'}],
      requires:'open777Setup', lesson:'foundry'
    },
    {
      id:'automation', title:'Termux and shared folders',
      description:'Tool packs supply command-line tools for selected workflows. The shared folder gives Foundry and Termux access to the same files when Android grants access and Termux can see the folder.',
      steps:['In Termux Superpowers, check the tools for the workflow you need. Follow its prompts for command permission and install the packs you choose.','Use a dedicated subfolder under internal shared Documents. Run termux-setup-storage in Termux and grant storage access before opening that folder there.','Link the same folder in the shared workspace. Under Processing recipes, choose output quality, text recognition, metadata extraction, and restart behavior. Check queue status before starting automatic processing.'],
      status:s=>typeof s.termuxInstalled!=='boolean'?'Check in Termux Superpowers':
        (!s.termuxInstalled?'Termux missing':s.termuxPermission?'Termux permission granted':'Termux permission needed')+' · '+(s.folderLinked?'folder linked':'folder not linked'),
      actions:[{label:'Open Termux Superpowers',native:'openSuperpowers'},{label:'Link folder and configure processing',native:'openFoundrySharedSetup'}],
      requires:'openSuperpowers', lesson:'automation'
    },
    {
      id:'scout', title:'Lead scouting and notifications',
      description:'Background scouting checks supported public listings. Notifications can tell you when sourced listings arrive. Review their sources and relevance in Workdesk before using them.',
      status:s=>typeof s.scoutEnabled!=='boolean'?'Check Android settings':
        (s.scoutEnabled?'Scouting on':'Scouting off')+' · '+(s.scoutNotifications?'notifications allowed':'notifications blocked'),
      actions:[{label:'Set background scouting',toggleScout:true},{label:'Open Android notification settings',native:'openScoutNotificationSettings'},{label:'Import a lead feed',tab:'systems',selector:'#lead-feed'}],
      requires:'configureBackgroundScout', lesson:'niche'
    },
    {
      id:'affiliate',title:'AffiliateFlow account and creator campaigns',
      description:'Connect the Owner Desk to your AffiliateFlow backend if you use its account tools. For outreach and campaign drafts, add real product URLs and verify the program terms in Affiliates.',
      steps:['In Owner Desk, open Settings, enter your backend’s HTTPS address, and use its connection check. Sign in on the Account screen.','For campaigns, verify the store link, payout terms, and approval status before using the copy or links.'],
      status:()=>supports('openAffiliateDesk')?'Check connection and sign-in in Owner Desk':'Campaign workspace available',
      actions:[{label:'Open Owner Desk',native:'openAffiliateDesk'},{label:'Open campaign settings',tab:'affiliates'}],
      lesson:'merch'
    },
    {
      id:'cards', title:'Camera permissions and scanner calibration',
      description:'The Capture HUD uses two reference readings to measure white and black levels for condition scans. Configure these with your actual capture lighting.',
      steps:['Open Capture HUD and grant camera access if Android asks.','Choose Calibrate. Fill the guide with blank white paper for the white reading, then cover the lens as instructed for black. Review the reference status in the HUD.'],
      status:()=>'Check references in Capture HUD',
      actions:[{label:'Open Capture HUD',native:'openCardCamera',args:['','']},{label:'Open Trading cards',tab:'cards'}],
      requires:'openCardCamera', lesson:'cards'
    },
    {
      id:'tips',title:'Idle tips',
      description:'Choose whether to show the idle mentor after 3 minutes and 33 seconds of inactivity. Dismissing its quote can refresh eligible public leads when you’re online.',
      status:()=>window.IdleMonster?.enabled()===false?'Idle tips off':'Idle tips on',
      actions:[{label:'Open idle tip settings',tab:'systems',selector:'[data-monster-toggle]'}]
    },
    {
      id:'backup',title:'Backups and reminders',
      description:'Export workspace settings, leads, and notes to a JSON backup. Store originals and website files separately. The follow-up calendar exports reminders for your calendar app.',
      status:()=>'Export when ready',
      actions:[{label:'Open backup and reminders',tab:'systems',selector:'[data-backup]'}],
      lesson:'backups'
    }
  ].filter(task=>!task.requires||supports(task.requires));

  function snapshot(){
    try{return JSON.parse(native?.foundrySetupStatus?.()||'{}')||{};}
    catch{return {};}
  }
  function refresh(){
    const device=snapshot();
    for(const task of tasks){
      const result=document.getElementById('setup-state-'+task.id);
      if(!result)continue;
      try{result.textContent=task.status(device);}
      catch{result.textContent='Could not read settings';}
      const toggle=result.closest('details').querySelector('[data-scout-toggle]');
      if(toggle)toggle.textContent=device.scoutEnabled?'Turn scouting off':'Turn scouting on';
    }
  }
  function renderSetup(leave,reference,id){
    const expanded=new Set([...container.querySelectorAll('details[open]')].map(row=>row.dataset.setupId));
    container.replaceChildren(...tasks.map(task=>{
      const details=document.createElement('details');
      details.dataset.setupId=task.id;
      details.open=id?task.id===id:expanded.size?expanded.has(task.id):task.defaultOpen===true;
      details.innerHTML=`<summary><span>${task.title}</span><small id="setup-state-${task.id}"></small></summary>
        <p>${task.description}</p>${task.steps?.length?'<ol>'+task.steps.map(step=>'<li>'+step+'</li>').join('')+'</ol>':''}
        <div class="setup-actions"></div><p class="setup-feedback" role="status" hidden></p>`;
      const buttons=details.querySelector('.setup-actions');
      const feedback=details.querySelector('.setup-feedback');
      function say(text){feedback.textContent=text;feedback.hidden=false;}
      if(task.form){
        const form=document.createElement('form');
        form.className='setup-form';
        form.innerHTML=task.form()+'<button type="submit" class="quiet">Save settings</button>';
        form.onsubmit=event=>{
          event.preventDefault();
          try{
            task.save(Object.fromEntries(new FormData(form)));
            refresh();
            say('Settings saved.');
          }catch(error){say(error.message||'Could not save these settings.');}
        };
        buttons.before(form);
      }
      for(const action of task.actions||[]){
        if(action.native&&!supports(action.native))continue;
        const button=document.createElement('button');
        button.className='quiet';button.type='button';button.textContent=action.label;
        if(action.toggleScout)button.dataset.scoutToggle='';
        button.onclick=()=>{
          try{
            if(action.toggleScout){native.configureBackgroundScout(!snapshot().scoutEnabled);return;}
            if(action.takeoutSearch){
              if(TakeoutIntake.folderName()){leave(task.id);openWorkspaceSetting('albums','#takeout-intake');}
              TakeoutIntake.searchFolder();return;
            }
            if(action.takeoutOpen){leave(task.id);TakeoutIntake.openTakeout();return;}
            if(action.native){native[action.native](...(action.args||[]));leave(task.id);}
            else{leave(task.id);openWorkspaceSetting(action.tab,action.selector);}
          }catch(error){say(error.message||'Could not open these settings.');}
        };
        buttons.append(button);
      }
      if(task.lesson){
        const button=document.createElement('button');
        button.type='button';button.className='quiet';button.textContent='How it works';
        button.onclick=()=>reference(task.lesson);
        buttons.append(button);
      }
      return details;
    }));
    refresh();
  }
  return {render:renderSetup,refresh};
})();
