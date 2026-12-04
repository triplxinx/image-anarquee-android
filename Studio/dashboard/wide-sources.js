'use strict';

window.WideSources = (() => {
  const maxBytes = 3 * 1024 * 1024;
  const cooldowns = new Map();
  let catalog;
  function config() {
    if (!catalog) catalog = fetch('./wide-net-feeds.json').then(response => {
      if (!response.ok) throw Error('Feed catalog unavailable');
      return response.json();
    }).catch(error => {catalog = null; throw error;});
    return catalog;
  }
  async function read(response, limit = maxBytes) {
    if (!response.ok) {
      const error=Error(response.status===429?'Rate limited':'HTTP '+response.status);
      error.status=response.status;
      throw error;
    }
    if (Number(response.headers.get('Content-Length')) > limit) throw Error('Response too large');
    if (!response.body?.getReader) {
      const body = await response.text();
      if (body.length > limit) throw Error('Response too large');
      return body;
    }
    const reader = response.body.getReader(), decoder = new TextDecoder();
    let bytes = 0, text = '';
    try {
      while (true) {
        const {value,done} = await reader.read();
        if (done) return text + decoder.decode();
        bytes += value.length;
        if (bytes > limit) throw Error('Response too large');
        text += decoder.decode(value,{stream:true});
      }
    } finally { await reader.cancel().catch(()=>{}); }
  }
  async function raw(source, feed, cursor = '', until = '') {
    if (feed.subscribed) return publicText(feed.url,1024*1024);
    const proxy = new URL('../wide-feed.php',location.href);
    proxy.search = new URLSearchParams({source,cursor,until}).toString();
    try {
      return await read(await fetch(proxy,{credentials:'omit',signal:AbortSignal.timeout(8500)}));
    } catch (error) {
      if (window.ArchiveNative || (error.status && error.status!==404 && error.status!==405)) throw error;
      const url = new URL(feed.url);
      if (cursor) {
        url.searchParams.set('cursor',cursor);
        url.searchParams.set('updatedTo',until);
      }
      return read(await fetch(url,{credentials:'omit',signal:AbortSignal.timeout(7000)}));
    }
  }
  const short = (value, limit) => String(value ?? '').trim().slice(0,limit);
  const dateOnly = value => /^\d{4}-\d{2}-\d{2}/.test(value || '') ? value.slice(0,10) : '';
  const creative = /\b(photograph\w*|documentar\w*|film|illustrat\w*|video|graphic design|visual arts?|content production|motion graphics|creative (services|industries)|editorial|web design|zine|arts?)\b/i;
  const maxSubscriptions = 48;
  const maxCatalogs = 6;
  function sourceUrl(value, base) {
    try {
      if (typeof value !== 'string' || !value.trim() || value.length>600) return '';
      const url = new URL(value,base);
      if (url.protocol!=='https:' || url.port || url.username || url.password ||
          !/^[a-z0-9.-]+\.[a-z][a-z0-9-]*$/i.test(url.hostname)) return '';
      url.hash='';
      return url.href;
    } catch {return '';}
  }
  function parseCatalog(text) {
    if (text.length>256*1024) throw Error('Source list exceeds 256 KB');
    let list;
    if (text.trimStart().startsWith('{')) {
      list=JSON.parse(text).feeds;
    } else {
      const xml=parseXml(text);
      if (xml.documentElement.localName!=='opml') throw Error('Select an OPML or Wide Net JSON source list');
      list=[...xml.querySelectorAll('outline[xmlUrl]')].map(node=>({
        url:node.getAttribute('xmlUrl'), name:node.getAttribute('title')||node.getAttribute('text'),
        language:node.getAttribute('language'), region:node.getAttribute('region')
      }));
    }
    if (!Array.isArray(list)) throw Error('The source list needs a feeds array');
    const found=new Map();
    for (const item of list) {
      const url=sourceUrl(item?.url);
      if (!url || found.has(url)) continue;
      found.set(url,{url,name:short(item.name,120)||new URL(url).hostname,
        region:short(item.region,12)||'global',language:short(item.language,12),format:'rss'});
      if (found.size>=maxSubscriptions) break;
    }
    return [...found.values()];
  }
  async function publicText(url, limit) {
    const endpoint=window.ArchiveNative ? '../wide-feed.php?'+new URLSearchParams({source:'subscribed',url}) : url;
    return read(await fetch(endpoint,{credentials:'omit',redirect:'error',referrerPolicy:'no-referrer',
      signal:AbortSignal.timeout(9000)}),limit);
  }
  async function loadCatalog(url) {
    return parseCatalog(await publicText(url,256*1024));
  }
  async function discover(url) {
    const text=await publicText(url,1024*1024);
    try {
      const feed=feedDocument(text);
      const channel=feed.documentElement.localName==='rss'?feed.querySelector('channel'):feed.documentElement;
      return [{url,name:short(channel?.querySelector('title')?.textContent,120)||new URL(url).hostname,format:'rss'}];
    } catch {
      const template=document.createElement('template');
      template.innerHTML=text;
      const title=short(template.content.querySelector('title')?.textContent,100)||new URL(url).hostname;
      const sameOrigin=new URL(url).origin;
      const found=[...new Set([...template.content.querySelectorAll('link[rel~="alternate"][href]')]
        .filter(node=>/^(application\/(rss|atom)\+xml)$/i.test(node.getAttribute('type')||''))
        .map(node=>sourceUrl(node.getAttribute('href'),url))
        .filter(address=>address && new URL(address).origin===sameOrigin))].slice(0,4);
      const checked=await Promise.allSettled(found.map(async address=>{
        feedDocument(await publicText(address,1024*1024));
        return {url:address,name:title,format:'rss'};
      }));
      const feeds=checked.filter(job=>job.status==='fulfilled').map(job=>job.value);
      if (!feeds.length) throw Error('No reachable RSS or Atom feed found. Try the publisher’s feed URL.');
      return feeds;
    }
  }
  async function bounded(list, parallel, worker) {
    const output=new Array(list.length);
    let next=0;
    await Promise.all(Array.from({length:Math.min(parallel,list.length)},async()=>{
      while(next<list.length) {
        const index=next++;
        output[index]=await worker(list[index]);
      }
    }));
    return output;
  }
  function procurement(json, now) {
    if (!Array.isArray(json.releases)) throw Error('Unexpected tender package');
    const rows = [];
    for (const release of json.releases) {
      const tender = release?.tender;
      const title = short(tender?.title,180);
      const closing = dateOnly(tender?.tenderPeriod?.endDate);
      const id = /^\d{4}\/S \d{3}-\d{6}$/.test(release?.id) ? release.id.slice(-6)+'-'+release.id.slice(0,4)
        : /^(\d{6}-\d{4})(?:\b|_)/.exec(release?.id || '')?.[1];
      const existingNotice = (Array.isArray(tender?.documents) ? tender.documents : []).find(doc=>doc?.documentType==='tenderNotice' &&
        /^https:\/\/www\.find-tender\.service\.gov\.uk\/Notice\/\d{6}-\d{4}(?:[/?#]|$)/.test(doc.url||''))?.url;
      const url = existingNotice || (id ? 'https://www.find-tender.service.gov.uk/Notice/'+id : '');
      if (!url || !title) continue;
      const description = short(tender.description,1200);
      if (!creative.test(title+' '+description) &&
          !(Array.isArray(tender.items) && tender.items.some(item=>/^(9211|7996|798225|724130)/.test(item?.classification?.id)))) continue;
      rows.push({url, official:url, title, description, kind:'commission', closing,
        organizer:short(release.buyer?.name,180), providerKey:short(release.ocid,160),
        providerState:tender.status==='active'&&closing&&closing>=now?'open':
          (['cancelled','unsuccessful','complete','withdrawn'].includes(tender.status)?'closed':'unknown'),
        providerTime:short(release.date,40)});
    }
    return rows;
  }
  function parseXml(text) {
    if (/<!DOCTYPE|<!ENTITY/i.test(text)) throw Error('Unsupported XML declaration');
    const parsed=new DOMParser().parseFromString(text.trim(),'application/xml');
    if (parsed.documentElement.localName==='parsererror' || parsed.querySelector('parsererror')) throw Error('Invalid XML document');
    return parsed;
  }
  function feedDocument(text) {
    const parsed=parseXml(text);
    if (!['rss','feed'].includes(parsed.documentElement.localName)) throw Error('Expected RSS or Atom');
    return parsed;
  }
  function rss(text, today, feed) {
    const parsed=feedDocument(text), root=parsed.documentElement;
    const atom=root.localName==='feed';
    const items=atom?[...root.children].filter(item=>item.localName==='entry'):[...parsed.querySelectorAll('channel > item')];
    const cutoff=Date.parse(today+'T00:00:00Z')-45*86400000;
    const opportunity=/open calls?|calls? for |submission|opportunit|accep\w* pitches|grants?|freelanc|commission|tender|residen|funding|appel|candidature|bourse|concours|convocatoria|postulaci[oó]n|financiaci[oó]n|coproducci[oó]n|licitaci[oó]n|edital|chamada aberta|inscri[cç][õo]es|Ausschreibung|公募|募集|دعوة مفتوحة/i;
    const rows=[];
    for (const item of items.slice(0,60)) {
      const field=(...names)=>names.map(name=>[...item.children].find(node=>node.localName===name)?.textContent).find(Boolean);
      const title=short(field('title'),180);
      const atomLink=[...item.children].find(node=>node.localName==='link' && ['', 'alternate'].includes(node.getAttribute('rel')||''));
      const url=sourceUrl(atom?atomLink?.getAttribute('href'):field('link'),feed.url);
      const published=Date.parse(field('pubDate','published','updated','date'));
      if (!title || !url || !Number.isFinite(published) || published<cutoff || published>=Date.parse(today+'T00:00:00Z')+86400000) continue;
      const fragment=document.createElement('template');
      fragment.innerHTML=short(field('description','summary','content'),8000);
      const description=short(fragment.content.textContent.replace(/\s+/g,' '),900);
      // General news feeds can mention grants in passing. Require a call signal in the title.
      if (!opportunity.test(title) && !(feed.name==='Arts Jobs (Arts Council England)' && creative.test(title+' '+description))) continue;
      const isRoundup=/^\d+\s|roundup|round-up/i.test(title);
      rows.push({title,url,kind:!isRoundup&&/pitch|submissions/i.test(title)?'intake':'open',
        description:description||'Published '+new Date(published).toISOString().slice(0,10)+'.',
        providerTime:new Date(published).toISOString(),providerState:'unknown'});
    }
    return rows;
  }
  function directory(text,feed) {
    const layouts={
      '4culture':{cards:'.grant-card',anchor:'h3 a',date:'.application-deadline-date',body:'.grant-card__body',firstParty:true},
      artquest:{cards:'.pt-opportunity',anchor:'.lp-copy h5 a',date:'.deadline',body:'.lp-copy p:not(.deadline):not(.website)',official:'.website a'},
      culture360:{cards:'.c360-card-opportunity',anchor:'.card-title a',date:'.card-header p.mb-0',body:'.item-footer-category'}
    };
    const layout=layouts[feed.format];
    const fragment=document.createElement('template');
    fragment.innerHTML=text;
    const cards=fragment.content.querySelectorAll(layout.cards);
    if(!cards.length)throw Error('Directory unavailable or layout changed');
    const rows=[];
    for(const card of [...cards].slice(0,50)) {
      const anchor=card.querySelector(layout.anchor);
      const raw=anchor?.getAttribute('href');
      if(!raw)continue;
      const url=new URL(raw,feed.url);
      const title=short(anchor.textContent,180);
      if(url.origin!==new URL(feed.url).origin || url.href.length>600 || !title)continue;
      const value=card.querySelector(layout.date)?.textContent.trim().replace(/^deadline:\s*/i,'')||'';
      const british=/^(\d{2})\/(\d{2})\/(\d{4})$/.exec(value);
      const english=/^(?:[A-Za-z]{3} \d{1,2}, \d{4}|\d{1,2} [A-Za-z]{3} \d{4})$/.test(value)
        ? Date.parse(value+' GMT'):NaN;
      const closing=british?british[3]+'-'+british[2]+'-'+british[1]:
        Number.isFinite(english)?new Date(english).toISOString().slice(0,10):'';
      const description=short(card.querySelector(layout.body)?.textContent.replace(/\s+/g,' '),900);
      rows.push({url:url.href,title,description,closing,kind:/grants?|funding|residen/i.test(title+' '+description)?'grant':'open',
        official:layout.firstParty?url.href:layout.official?card.querySelector(layout.official)?.getAttribute('href'):'',
        organizer:layout.firstParty?feed.name:'',providerState:'unknown'});
    }
    return rows;
  }
  async function collect(key, feed, today, identify) {
    const now = Date.now(), cached = cooldowns.get(key);
    if (cached && cached.until > now) return {...cached.result,cached:true};
    let rows = [], pages = 0, error = '', limited = false;
    try {
      const first = await raw(key,feed);
      pages = 1;
      if (feed.format === 'rss') rows = rss(first,today,feed);
      else if(feed.format==='ocds') {
        const json = JSON.parse(first);
        rows = procurement(json,today);
        if (typeof json.links?.next === 'string') {
          const next = new URL(json.links.next,feed.url);
          const cursor = next.searchParams.get('cursor');
          const until = next.searchParams.get('updatedTo');
          if (next.origin===new URL(feed.url).origin && cursor && /^[A-Za-z0-9_+.=/\-]{1,300}$/.test(cursor) &&
              /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$/.test(until||'')) {
            try {
              rows.push(...procurement(JSON.parse(await raw(key,feed,cursor,until)),today));
              pages++;
            } catch (failure) { limited=failure.status===429;error = limited?'Page 2 rate limited':'Page 2 unavailable'; }
          } else error='Continuation metadata unavailable';
        }
      } else rows=directory(first,feed);
    } catch (failure) { limited=failure.status===429;error = failure.message || 'Source unavailable'; }
    rows = rows.map(row=>({...row,source:feed.name,region:feed.region,language:feed.language,
      lane:identify(row.title+' '+row.description),seenAt:pages?today:''}));
    const result = {name:feed.name,pages,count:rows.length,error,rows};
    cooldowns.set(key,{until:now+(limited?900000:pages?600000:120000),result});
    return result;
  }
  async function sweep(today, identify, subscriptions = [], catalogs = []) {
    const feeds=await config();
    const catalogResults=await bounded(catalogs,3,async catalog=>{
      try {
        const entries=await loadCatalog(catalog.url);
        return {catalog:{...catalog,entries},health:{name:catalog.url,pages:1,count:entries.length,error:'',rows:[],isCatalog:true}};
      } catch (error) {
        return {catalog,health:{name:catalog.url,pages:0,count:0,error:'Refresh failed · retained prior sources',rows:[],isCatalog:true}};
      }
    });
    const subscribed=new Map();
    const known=new Set(Object.values(feeds).map(feed=>sourceUrl(feed.url)));
    for (const feed of [...subscriptions,...catalogResults.flatMap(item=>item.catalog.entries||[])]) {
      if (subscribed.size>=maxSubscriptions) break;
      const url=sourceUrl(feed.url);
      if (url && !known.has(url) && !subscribed.has(url)) subscribed.set(url,{...feed,url,format:'rss',subscribed:true});
    }
    const results=await bounded([...Object.entries(feeds),...subscribed],8,([key,feed])=>collect(key,feed,today,identify));
    return {results:[...results,...catalogResults.map(item=>item.health)],catalogs:catalogResults.map(item=>item.catalog)};
  }
  async function interest(article,language, day = new Date()) {
    const topic = short(article,100).replace(/\s+/g,'_');
    if (!topic || !['en','es','fr','pt','de','ar','ja'].includes(language)) throw Error('Enter a Wikipedia article title and language.');
    const stamp = offset => new Date(day.getTime()-offset*86400000).toISOString().slice(0,10).replaceAll('-','')+'00';
    const start = stamp(29), end = stamp(2);
    const query = 'https://wikimedia.org/api/rest_v1/metrics/pageviews/per-article/'+language+'.wikipedia/all-access/user/'+
      encodeURIComponent(topic)+'/daily/'+start+'/'+end;
    const proxy = new URL('../wide-feed.php',location.href);
    proxy.search = new URLSearchParams({source:'wiki',language,topic,start,end}).toString();
    let raw;
    try {raw = await read(await fetch(proxy,{credentials:'omit',signal:AbortSignal.timeout(8500)}));}
    catch (error) {
      if (window.ArchiveNative || (error.status && error.status!==404 && error.status!==405)) throw error;
      raw = await read(await fetch(query,{credentials:'omit',signal:AbortSignal.timeout(9000)}));
    }
    const body = JSON.parse(raw);
    const counts = new Map();
    for (const item of body.items ?? []) {
      if (typeof item.timestamp === 'string' && /^\d{10}$/.test(item.timestamp) && item.timestamp>=start &&
          item.timestamp<=end && Number.isSafeInteger(item.views) && item.views>=0) counts.set(item.timestamp,item.views);
    }
    if (counts.size < 21) throw Error('Too few published days for this article.');
    return {topic,language,kind:'interest',value:[...counts.values()].reduce((a,b)=>a+b,0),
      start:start.slice(0,8),end:end.slice(0,8),days:counts.size,url:query,observed:day.toISOString().slice(0,10)};
  }
  return {sweep,interest,sourceUrl,parseCatalog,loadCatalog,discover,maxSubscriptions,maxCatalogs};
})();
