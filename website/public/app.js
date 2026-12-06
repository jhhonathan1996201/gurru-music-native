(() => {
  // 1. Menú móvil
  const menuToggle = document.getElementById('menuToggle');
  const mobileMenu = document.getElementById('mobileMenu');
  if (menuToggle && mobileMenu) {
    menuToggle.addEventListener('click', () => {
      const isHidden = mobileMenu.hasAttribute('hidden');
      if (isHidden) {
        mobileMenu.removeAttribute('hidden');
        menuToggle.setAttribute('aria-expanded', 'true');
      } else {
        mobileMenu.setAttribute('hidden', '');
        menuToggle.setAttribute('aria-expanded', 'false');
      }
    });

    mobileMenu.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', () => {
        mobileMenu.setAttribute('hidden', '');
        menuToggle.setAttribute('aria-expanded', 'false');
      });
    });
  }

  // 2. Selector interactivo de temas de color
  const swatches = document.querySelectorAll('.swatch');
  const root = document.documentElement;
  swatches.forEach((btn) => {
    btn.addEventListener('click', () => {
      const accent = btn.getAttribute('data-accent');
      const soft = btn.getAttribute('data-soft');
      const glow = btn.getAttribute('data-glow');
      if (accent) root.style.setProperty('--accent', accent);
      if (soft) root.style.setProperty('--accent-soft', soft);
      if (glow) root.style.setProperty('--glow', glow);

      swatches.forEach((s) => s.classList.remove('active'));
      btn.classList.add('active');
    });
  });

  // 3. Acordeón de preguntas frecuentes
  const faqItems = document.querySelectorAll('.faq-item');
  faqItems.forEach((item) => {
    const question = item.querySelector('.faq-question');
    const answer = item.querySelector('.faq-answer');
    if (!question || !answer) return;

    question.addEventListener('click', () => {
      const wasOpen = item.classList.contains('open');
      faqItems.forEach((other) => {
        other.classList.remove('open');
        const oBtn = other.querySelector('.faq-question');
        const oAns = other.querySelector('.faq-answer');
        if (oBtn) oBtn.setAttribute('aria-expanded', 'false');
        if (oAns) oAns.setAttribute('hidden', '');
      });

      if (!wasOpen) {
        item.classList.add('open');
        question.setAttribute('aria-expanded', 'true');
        answer.removeAttribute('hidden');
      }
    });
  });

  // 4. Sincronización en vivo con el último Release en GitHub (si hay conexión)
  const RELEASE_API = 'https://api.github.com/repos/jhhonathan1996201/gurru-music-native/releases/latest';
  fetch(RELEASE_API, { headers: { Accept: 'application/vnd.github+json' } })
    .then((res) => (res.ok ? res.json() : null))
    .then((release) => {
      if (!release || !release.tag_name) return;
      const apkAsset = Array.isArray(release.assets)
        ? release.assets.find((a) => typeof a.name === 'string' && a.name.endsWith('.apk'))
        : null;

      const versionTag = release.tag_name;
      if (apkAsset && apkAsset.browser_download_url) {
        document.querySelectorAll('.apk-download-link').forEach((el) => {
          el.setAttribute('href', apkAsset.browser_download_url);
        });
        const sizeMb = (apkAsset.size / (1024 * 1024)).toFixed(1);
        const sizeEl = document.getElementById('apkSize');
        if (sizeEl) sizeEl.textContent = `${sizeMb} MB`;
      }

      const verEl = document.getElementById('apkVersion');
      if (verEl) verEl.textContent = versionTag;
      document.querySelectorAll('.apk-version-inline').forEach((el) => {
        el.textContent = versionTag;
      });
      const badgeEl = document.getElementById('releaseBadgeText');
      if (badgeEl) badgeEl.textContent = `${versionTag} · Android 7.0+ · Gratis y sin anuncios`;
      const titleEl = document.getElementById('releaseTitle');
      if (titleEl) titleEl.textContent = `Gurru Music ${versionTag}`;
    })
    .catch(() => {
      // Mantiene los valores estáticos verificados si GitHub API no responde
    });
})();
