'use strict';
window.CurationGenome=(()=>{
 const axes={
  theme:["Urban archaeology","Mutual aid","Industrial entropy","Ecological repair","Counterculture","Displacement and belonging","Labor and infrastructure","Memory and loss","Ritual and myth","Surveillance and autonomy","Everyday surrealism","Material culture","Public space","Night economies","Speculative futures","Typography in the wild"],
  aesthetic:["Noir","Psychedelic","Brutalist","Analog grain","High contrast","Muted documentary","Neon","Minimalist","Collage","Glitch","Street stencil","Photomontage","Soft abstraction","Chromatic tension","Geometric","Organic"],
  audience:["Independent musicians","Small publishers","Museum educators","Community archives","Independent clothing labels","Game developers","Theater companies","Architecture studios","Poetry journals","Documentary filmmakers","Nonprofit campaigns","Independent galleries"],
  format:["Diptych","Triptych","Photo essay","Zine","Album cover","Poster series","Textile pattern","Editorial contact sheet","Website exhibition","Motion storyboard","Reference atlas","Licensing collection"],
  relation:["Visual rhyme","Oppositional contrast","Chromatic progression","Recurring motif","Fragment and whole","Scale inversion","Temporal sequence","Material analogy","Foreground and background","Unexpected juxtaposition"],
  concept:["Counter-map","Invisible infrastructure","Future archaeological record","Ordinary object as monument","Counterfactual archive","City as organism","Archive of contradictions","Mythology of discarded things","Anti-advertisement","Imaginary record label","Visual lexicon","Material autobiography"]
 };
 const presets=[
 ["After Hours","Night economies","Noir","Independent musicians","Album cover","Chromatic progression","Invisible infrastructure","cool",.65,.35],
 ["Municipal Palimpsest","Public space","Street stencil","Small publishers","Zine","Fragment and whole","Counter-map","any",.8,.8],
 ["Discarded Futures","Industrial entropy","Brutalist","Game developers","Reference atlas","Material analogy","Future archaeological record","neutral",.7,.8],
 ["Commons in Color","Mutual aid","Muted documentary","Community archives","Photo essay","Temporal sequence","Archive of contradictions","any",.8,.6],
 ["Dream Infrastructure","Everyday surrealism","Psychedelic","Independent galleries","Website exhibition","Unexpected juxtaposition","City as organism","any",.4,1],
 ["Signal / Noise","Surveillance and autonomy","Glitch","Independent musicians","Poster series","Oppositional contrast","Anti-advertisement","cool",.5,.9],
 ["Textile Countermaps","Material culture","Geometric","Independent clothing labels","Textile pattern","Recurring motif","Visual lexicon","any",.8,.4],
 ["Quiet Relics","Memory and loss","Soft abstraction","Poetry journals","Diptych","Visual rhyme","Material autobiography","warm",.4,.3],
 ["Earth Reclaims","Ecological repair","Organic","Museum educators","Photo essay","Scale inversion","Mythology of discarded things","any",.7,.7],
 ["Unwritten Stage","Ritual and myth","Collage","Theater companies","Motion storyboard","Unexpected juxtaposition","Ordinary object as monument","any",.4,.9]
 ];
 const keys=Object.keys(axes);
 const words=s=>new Set(String(s||'').toLowerCase().match(/[\p{L}\p{N}]{3,}/gu)||[]);
 function defaults(){return {theme:"",aesthetic:"",audience:"",format:"Website exhibition",relation:"Visual rhyme",concept:"",palette:"any",contrast:.5,diversity:.65,quality:.6,relevance:.8,market:.3,experiment:.2,seed:1,include:"",exclude:"",custom:""};}
 function preset(i){const p=presets[i];return {...defaults(),...Object.fromEntries(keys.map((k,j)=>[k,p[j+1]])),palette:p[7],contrast:p[8],diversity:p[9]};}
 function random(seed){let x=Number(seed)>>>0;return ()=>{x=(Math.imul(x,1664525)+1013904223)>>>0;return x/4294967296;};}
 function mutate(g,seed,locked=[]){const rng=random(seed),next={...g,seed};for(const k of keys)if(!locked.includes(k))next[k]=axes[k][Math.floor(rng()*axes[k].length)];return next;}
 function rank(rows,brief,titles,limit,g={}){
  g={...defaults(),...g};const wanted=words([brief,g.theme,g.aesthetic,g.concept,g.custom,g.include].join(" ")),market=words(titles.join(" ")),excluded=words(g.exclude),rng=random(g.seed);
  const pool=rows.map(row=>{
   const tags=words([row.name,row.subjects,row.styles,row.tags,row.palette].join(" "));
   if([...excluded].some(t=>tags.has(t)))return null;
   const hits=[...wanted].filter(t=>tags.has(t)),demand=[...market].filter(t=>tags.has(t));
   const c=Number(row.contrast)||0,q=Math.min(1,Math.log2(1+(row.width||0)*(row.height||0)/1e6)/4);
   const palette=g.palette==="any"?0:row.palette===g.palette?1:-1;
   const visual=1-Math.abs(Math.min(1,c*3)-g.contrast);
   const score=3*g.quality*q+2*visual+2*palette+g.relevance*3*hits.length+g.market*2*demand.length+g.experiment*rng()*3;
   return {row,score,chosen:true,reason:[row.palette+" palette",row.width+"×"+row.height,"contrast "+c.toFixed(2),...hits.map(t=>"tag: "+t),...demand.map(t=>"lead keyword: "+t)].join(" · ")};
  }).filter(Boolean);
  const result=[],groups=new Map();
  while(pool.length&&result.length<limit){let best=0,val=-Infinity;for(let i=0;i<pool.length;i++){const p=pool[i],v=p.score-g.diversity*(groups.get(p.row.group)||0)*2;if(v>val){val=v;best=i;}}const p=pool.splice(best,1)[0];groups.set(p.row.group,(groups.get(p.row.group)||0)+1);result.push(p);}
  return result;
 }
 function describe(g){return [g.concept,g.theme,g.aesthetic].filter(Boolean).join(" / ")+" — "+[g.format,g.audience,g.relation].filter(Boolean).join(" · ")+". "+(g.custom||"")+" | Concept hypothesis: verify audience demand, rights, feasibility and visual fit before offering.";}
 return {axes,presets,defaults,preset,mutate,rank,describe};
})();