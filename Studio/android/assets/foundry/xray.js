(function(marker) {
  'use strict';
  let selected = null, movement = null, from = null, mode = 'select', overlay;
  const find = target => target instanceof Element ? target.closest('[' + marker + ']') : null;
  const key = node => node ? Number(node.getAttribute(marker)) : -1;
  const outline = () => {
    if (!selected || !overlay) return;
    const r = selected.getBoundingClientRect();
    Object.assign(overlay.style, {left:r.left+'px',top:r.top+'px',width:r.width+'px',height:r.height+'px'});
  };
  const setup = () => {
    if (!document.body) return;
    overlay = document.createElement('div');
    overlay.setAttribute('aria-hidden','true');
    overlay.style.cssText = 'position:fixed;pointer-events:none;box-sizing:border-box;border:2px solid #cbff89;background:#80d44022;z-index:2147483647';
    overlay.style.display='none';
    document.body.appendChild(overlay);
  };
  setup();
  const select = element => {
    if (!element) return;
    selected = element;
    if (overlay) overlay.style.display='block';
    outline();
  };
  addEventListener('click', e => {
    e.preventDefault(); e.stopImmediatePropagation();
    select(find(e.target));
  }, true);
  addEventListener('submit', e => e.preventDefault(), true);
  for (const event of ['scroll','resize']) addEventListener(event,outline,true);
  addEventListener('pointerdown',e=>{
    if(mode==='drag'){
      from=find(e.target);
      e.preventDefault();
    }
  },true);
  addEventListener('pointerup',e=>{
    if(mode!=='drag'||!from)return;
    const to=find(document.elementFromPoint(e.clientX,e.clientY));
    if(to&&from!==to)movement={from:key(from),to:key(to)};
    from=null;
  },true);
  window.foundryMode = value => {
    mode=value==='drag'?'drag':'select';
    from=null;movement=null;
    if(document.body)document.body.style.touchAction=mode==='drag'?'none':'';
  };
  const truncate = (value, max=180) => String(value || '').slice(0,max);
  function record() {
    if (!selected) return {id:-1,viewport:innerWidth};
    const r = selected.getBoundingClientRect(), c = getComputedStyle(selected);
    const attrs = [...selected.attributes].filter(a=>a.name!==marker).slice(0,15)
      .map(a=>a.name+'='+truncate(a.value,100));
    const labels = (selected.getAttribute('aria-labelledby') || '').split(/\s+/).filter(Boolean);
    const labelled = labels.map(id=>document.getElementById(id)?.textContent || '').join(' ').trim();
    const preceding = selected.id ? [...document.querySelectorAll('label')].find(l=>l.htmlFor===selected.id) : null;
    const name = selected.getAttribute('aria-label') || labelled || preceding?.textContent ||
      selected.getAttribute('alt') || selected.getAttribute('title') || selected.textContent;
    const tree = [];
    for(let node=selected;node&&tree.length<8;node=node.parentElement)
      tree.unshift(node.localName+(node.id?'#'+truncate(node.id,30):''));
    return {id:key(selected),tag:truncate(selected.localName),text:truncate(selected.textContent,12000),
      name:truncate(name),role:truncate(selected.getAttribute('role')),tree,
      bounds:[r.x,r.y,r.width,r.height].map(n=>Math.round(n)),viewport:innerWidth,attrs,
      styles:[c.display,c.position,c.fontSize,c.color,c.backgroundColor,c.margin,c.padding,c.gap,c.width,c.height],
      contrast:([c.color,c.backgroundColor]).map(value=>truncate(value)),move:movement};
  }
  window.foundryRead = () => {const result=record();movement=null;return JSON.stringify(result);};
})(__FOUNDARY_MARKER__);
