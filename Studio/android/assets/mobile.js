(() => {
  'use strict';

  const params = new URLSearchParams(location.search);
  const search = document.querySelector('[data-collection-search]');
  if (search && !search.form) {
    const items = [...document.querySelectorAll('[data-filter]')];
    const status = document.querySelector('[data-search-status]');
    search.value = params.get('q') || '';
    const filter = () => {
      const term = search.value.trim().toLocaleLowerCase();
      let count = 0;
      for (const item of items) {
        item.hidden = !item.textContent.toLocaleLowerCase().includes(term);
        if (!item.hidden) count++;
      }
      if (status) status.textContent = count ? count + (count === 1 ? ' match' : ' matches') : 'No matches';
      if (term) params.set('q', search.value.trim());
      else params.delete('q');
      const query = params.toString();
      history.replaceState(null, '', location.pathname + (query ? '?' + query : '') + location.hash);
    };
    search.addEventListener('input', filter);
    filter();
  }

  const reader = document.querySelector('[data-reader]');
  if (reader) {
    const showReader = active => {
      document.body.classList.toggle('readable', active);
      reader.setAttribute('aria-pressed', String(active));
    };
    try { showReader(localStorage.getItem('xxxink-reader') === 'true'); } catch {}
    reader.addEventListener('click', () => {
      const active = reader.getAttribute('aria-pressed') !== 'true';
      showReader(active);
      try { localStorage.setItem('xxxink-reader', String(active)); } catch {}
    });
  }

  const share = document.querySelector('[data-share]');
  if (share) share.addEventListener('click', async () => {
    try {
      if (navigator.share) {
        await navigator.share({title: document.title, url: location.href});
        return;
      }
      await navigator.clipboard.writeText(location.href);
      share.textContent = 'Link copied';
    } catch (error) {
      if (error.name === 'AbortError') return;
      const link = document.querySelector('[data-share-link]');
      if (link) {
        link.hidden = false;
        link.value = location.href;
        link.focus();
        link.select();
      }
    }
  });

  const animation = document.querySelector('[data-header-animation]');
  const motion = document.querySelector('[data-header-motion]');
  if (animation && motion) {
    const preference = matchMedia('(prefers-reduced-motion: reduce)');
    const setMotion = active => {
      animation.hidden = !active;
      motion.setAttribute('aria-pressed', String(active));
      motion.textContent = active ? 'Pause animation' : 'Play animation';
      if (active) {
        if (!animation.hasAttribute('src')) animation.src = animation.dataset.src;
        animation.play().catch(() => {});
      } else animation.pause();
    };
    motion.addEventListener('click', () => setMotion(animation.hidden));
    preference.addEventListener('change', event => setMotion(!event.matches));
    motion.hidden = false;
    setMotion(!preference.matches);
  }

  const activeMedia = new Set();
  for (const media of document.querySelectorAll('video[controls],audio[controls]')) {
    const key = 'xxxink:media:' + location.pathname + new URL(media.getAttribute('src'), location.href).href;
    const save = () => {
      if (!Number.isFinite(media.duration) || media.currentTime < 5) return;
      try {
        if (media.duration - media.currentTime < 5) localStorage.removeItem(key);
        else localStorage.setItem(key, String(media.currentTime));
      } catch {}
    };
    media.addEventListener('loadedmetadata', () => {
      try {
        const time = Number(localStorage.getItem(key));
        if (time >= 5 && time < media.duration - 5) media.currentTime = time;
      } catch {}
    }, {once: true});
    media.addEventListener('play', () => {
      for (const other of activeMedia) if (other !== media) other.pause();
      activeMedia.add(media);
    });
    media.addEventListener('pause', () => { save(); activeMedia.delete(media); });
    media.addEventListener('ended', () => { save(); activeMedia.delete(media); });
    window.addEventListener('pagehide', save);
  }
})();
