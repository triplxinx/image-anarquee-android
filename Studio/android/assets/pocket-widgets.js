(()=>{"use strict";
const el=(tag,text,parent)=>{const n=document.createElement(tag);if(text!=null)n.textContent=text;if(parent)parent.append(n);return n};
const safe=u=>{try{const x=new URL(u,location.href);return x.origin===location.origin?x.href:null}catch{return null}};
async function boot(){if(document.getElementById("pocket-widgets"))return;const config=await fetch("/_pocket/widgets.json",{cache:"no-store"}).then(r=>r.json());const assets=await fetch("/_pocket/assets.json",{cache:"no-store"}).then(r=>r.json()).catch(()=>[]);const root=el("section",null,document.body);root.id="pocket-widgets";root.style.cssText="padding:1rem;display:grid;gap:1rem;max-width:1200px;margin:auto";const images=assets.filter(a=>/\.(jpg|jpeg|png|webp|gif|avif)$/i.test(a.name));const docs=assets.filter(a=>/\.pdf$/i.test(a.name));const texts=assets.filter(a=>/\.txt$/i.test(a.name));const media=assets.filter(a=>/\.(mp4|webm|mp3|wav)$/i.test(a.name));const pick=(a,n)=>a.slice().sort(()=>Math.random()-.5).slice(0,n);
function link(a,p){const u=safe(a.url);if(!u)return;const l=el("a",a.name,p);l.href=u;l.style.display="block"}
function gallery(a,p){const g=el("div",null,p);g.style.cssText="display:grid;grid-template-columns:repeat(auto-fit,minmax(120px,1fr));gap:8px";a.forEach(x=>{const u=safe(x.url);if(!u)return;const l=el("a",null,g);l.href=u;const i=el("img",null,l);i.src=u;i.alt=x.name;i.loading="lazy";i.style.cssText="width:100%;height:140px;object-fit:cover"})}
function action(p,label,fn){const b=el("button",label,p);b.type="button";b.onclick=fn}
function list(a,p){a.forEach(x=>link(x,p));if(!a.length)el("p","No published items yet.",p)}
function brief(p,kind){const form=el("form",null,p);const fields=["Name","Email","Project or asset","Usage / requirements","Budget"];const inputs=fields.map(f=>{const label=el("label",f,form);label.style.display="block";const i=el("input",null,label);i.required=true;i.style.display="block";return i});const b=el("button","Download "+kind,form);b.type="submit";form.onsubmit=e=>{e.preventDefault();const blob=new Blob([fields.map((f,i)=>f+": "+inputs[i].value).join("\n")],{type:"text/plain"});const a=el("a",null);a.href=URL.createObjectURL(blob);a.download=kind+".txt";a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000)};el("small","Local draft only; not sent to the owner.",p)}
for(const w of config.filter(x=>x.enabled)){const p=el("article",null,root);p.style.cssText="border:1px solid currentColor;border-radius:8px;padding:12px;overflow-wrap:anywhere";el("h2",w.name,p);const body=el("div",null,p);switch(w.id){
case "living":case "psy":case "wall":{const refresh=()=>{body.replaceChildren();gallery(pick(images,12),body)};refresh();action(p,"Recompose",refresh);break}
case "rabbit":case "dice":{const refresh=()=>{body.replaceChildren();list(pick(assets,5),body)};refresh();action(p,"Explore another connection",refresh);break}
case "time":list(assets.slice().sort((a,b)=>b.modified-a.modified),body);break;
case "curator":{const selected=new Set();images.slice(0,100).forEach(x=>{const l=el("label",x.name,body);l.style.display="block";const c=el("input",null,l);c.type="checkbox";c.onchange=()=>c.checked?selected.add(x):selected.delete(x)});action(p,"Preview exhibition",()=>{let g=p.querySelector(".exhibition");if(!g){g=el("div",null,p);g.className="exhibition"}g.replaceChildren();gallery([...selected],g)});break}
case "license":brief(body,"licensing-request");break;
case "commission":brief(body,"commission-brief");break;
case "vault":case "pitch":el("p","Private access service is not configured. No private assets are exposed.",body);break;
case "zine":gallery(images.slice(0,6),body);list([...docs,...texts].slice(0,8),body);break;
case "text":for(const t of texts.slice(0,30)){el("h3",t.name,body);const pre=el("pre","Loading…",body);pre.style.whiteSpace="pre-wrap";fetch(safe(t.url)).then(r=>r.text()).then(s=>pre.textContent=s.slice(0,100000)).catch(()=>pre.textContent="Unavailable")}break;
case "pdf":list(docs,body);break;
case "radio":list(media,body);break;
case "status":el("p","This server responded successfully.",body);break;
case "compare":gallery(images.slice(0,2),body);break;
default:el("p","Optional module awaiting configuration.",body);
}}}
if(document.readyState==="loading")document.addEventListener("DOMContentLoaded",()=>boot().catch(console.error));else boot().catch(console.error);
})();