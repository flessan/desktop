/* ==========================================================================
   Flessan/Desktop landing page — interactions
   ========================================================================== */

(async () => {
  /* ---- Utility & prefs (do NOTHING async here) ---- */
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const $  = (selector, context = document) => context.querySelector(selector);
  const $$ = (selector, context = document) => [...context.querySelectorAll(selector)];

  /* ====================================================================== *
   * 1. THEME  (runs immediately — does not wait for anime.js)
   * ====================================================================== */
  try {
    const THEME_KEY = 'fd-theme';
    const rootEl    = document.documentElement;
    const themeToggle = $('#theme-toggle');
    const darkQuery   = window.matchMedia('(prefers-color-scheme: dark)');
    const themeMeta   = $('meta[name="theme-color"]');

    const readStoredTheme = () => {
      try { return localStorage.getItem(THEME_KEY); } catch { return null; }
    };
    const storeTheme = (value) => {
      try {
        if (value) localStorage.setItem(THEME_KEY, value);
        else localStorage.removeItem(THEME_KEY);
      } catch {}
    };
    const resolvedTheme = () => {
      const stored = readStoredTheme();
      if (stored === 'light' || stored === 'dark') return stored;
      return darkQuery.matches ? 'dark' : 'light';
    };
    const applyTheme = (theme, persist = false) => {
      rootEl.dataset.theme = theme;
      if (persist) storeTheme(theme);
      if (themeToggle) {
        const isDark = theme === 'dark';
        themeToggle.setAttribute('aria-pressed', String(isDark));
        themeToggle.setAttribute('aria-label', isDark ? 'Switch to light mode' : 'Switch to dark mode');
      }
      if (themeMeta) {
        themeMeta.setAttribute('content', theme === 'dark' ? '#15110e' : '#f66315');
      }
    };

    applyTheme(resolvedTheme());

    if (themeToggle) {
      themeToggle.addEventListener('click', () => {
        const next = rootEl.dataset.theme === 'dark' ? 'light' : 'dark';
        applyTheme(next, true);
      });
    }

    const onSchemeChange = (event) => {
      if (!readStoredTheme()) applyTheme(event.matches ? 'dark' : 'light');
    };
    if (typeof darkQuery.addEventListener === 'function') {
      darkQuery.addEventListener('change', onSchemeChange);
    } else if (typeof darkQuery.addListener === 'function') {
      darkQuery.addListener(onSchemeChange); // Safari < 14
    }
  } catch (err) {
    console.error('[FD] Theme setup failed:', err);
  }

  /* ====================================================================== *
   * 2. NAVIGATION  (mobile menu)
   * ====================================================================== */
  try {
    const menuButton = $('.menu-toggle');
    const nav = $('#site-nav');
    if (menuButton && nav) {
      const setMenu = (open) => {
        menuButton.setAttribute('aria-expanded', String(open));
        menuButton.setAttribute('aria-label', open ? 'Close navigation' : 'Open navigation');
        nav.classList.toggle('is-open', open);
      };
      menuButton.addEventListener('click', () => {
        setMenu(menuButton.getAttribute('aria-expanded') !== 'true');
      });
      nav.addEventListener('click', (event) => {
        if (event.target.closest('a')) setMenu(false);
      });
      document.addEventListener('keydown', (event) => {
        if (event.key === 'Escape') setMenu(false);
      });
      const mobileQuery = window.matchMedia('(max-width: 680px)');
      if (typeof mobileQuery.addEventListener === 'function') {
        mobileQuery.addEventListener('change', (e) => { if (!e.matches) setMenu(false); });
      }
    }
  } catch (err) {
    console.error('[FD] Nav setup failed:', err);
  }

  /* ====================================================================== *
   * 3. SCROLL PROGRESS BAR
   * ====================================================================== */
  try {
    (function scrollProgress() {
      const setProgress = () => {
        const max = document.documentElement.scrollHeight - window.innerHeight;
        const pct = max > 0 ? (window.scrollY / max) * 100 : 0;
        document.documentElement.style.setProperty('--scroll-progress', pct.toFixed(2) + '%');
      };
      let ticking = false;
      const onScroll = () => {
        if (ticking) return;
        ticking = true;
        requestAnimationFrame(() => { setProgress(); ticking = false; });
      };
      setProgress();
      window.addEventListener('scroll', onScroll, { passive: true });
      window.addEventListener('resize', onScroll, { passive: true });
    })();
  } catch (err) {
    console.error('[FD] Scroll progress failed:', err);
  }

  /* ====================================================================== *
   * 4. APP MOCK — diff preview + tabs
   * ====================================================================== */
  const diffData = {
    'src/lib.rs': {
      title: 'src/lib.rs',
      path: 'apps/desktop/src/lib.rs',
      add: '+18',
      del: '−4',
      lines: [
        ['hunk', '@@', 'fn repository_view(state: &AppState) -> Element {'],
        ['ctx', '126', '    let theme = state.theme();'],
        ['del', '127', '-   let content = render_old_layout(state);'],
        ['add', '127', '+   let content = render_repository_layout(state, &theme);'],
        ['ctx', '128', '    root().child(content)'],
        ['add', '129', '+       .with_accessible_focus(true)'],
        ['ctx', '130', '}']
      ]
    },
    'src/state.rs': {
      title: 'src/state.rs',
      path: 'apps/desktop/src/state.rs',
      add: '+12',
      del: '−2',
      lines: [
        ['hunk', '@@', 'pub struct AppState {'],
        ['ctx', '40', '    pub repository: Repository,'],
        ['del', '41', '-   pub panel: Panel,'],
        ['add', '41', '+   pub panel: Panel,'],
        ['add', '42', '+   pub focus_ring: bool,'],
        ['ctx', '43', '}']
      ]
    },
    'README.md': {
      title: 'README.md',
      path: 'README.md',
      add: '+8',
      del: '',
      lines: [
        ['hunk', '@@', '## Build from source'],
        ['ctx', '12', 'Clone the repository:'],
        ['add', '13', '+ git clone https://github.com/flessan/desktop.git'],
        ['add', '14', '+ cd desktop && cargo run --release'],
        ['ctx', '15', '']
      ]
    },
    'build.yml': {
      title: 'build.yml',
      path: '.github/workflows/build.yml',
      add: '+5',
      del: '−1',
      lines: [
        ['hunk', '@@', 'jobs:'],
        ['ctx', '8', '  build-desktop:'],
        ['del', '9', '-   runs-on: ubuntu-20.04'],
        ['add', '9', '+   runs-on: ubuntu-24.04'],
        ['ctx', '10', '    steps:'],
        ['add', '11', '+     - uses: actions/upload-pages-artifact@v3']
      ]
    }
  };

  try {
    const diffCode  = $('.diff-code');
    const diffTitle = $('[data-diff-title]');
    const diffPath  = $('.diff-title small');
    const diffAdd   = $('[data-diff-add]');
    const diffDel   = $('[data-diff-del]');

    const renderDiff = (file) => {
      const data = diffData[file];
      if (!data || !diffCode) return;
      if (diffTitle) diffTitle.textContent = data.title;
      if (diffPath)  diffPath.textContent  = data.path;
      if (diffAdd)   diffAdd.textContent   = data.add;
      if (diffDel)   { diffDel.textContent = data.del; diffDel.hidden = !data.del; }

      diffCode.replaceChildren(
        ...data.lines.map(([type, number, code]) => {
          const row = document.createElement('div');
          row.className = `diff-line ${type}`;
          const n = document.createElement('span');
          n.textContent = number;
          const c = document.createElement('code');
          c.textContent = code;
          row.append(n, c);
          return row;
        })
      );
    };

    $$('.change-row').forEach((row) => {
      row.addEventListener('click', () => {
        $$('.change-row').forEach((item) => item.classList.toggle('is-selected', item === row));
        renderDiff(row.dataset.file);
      });
    });

    const appTabs   = $$('[data-app-tab]');
    const appPanels = $$('[data-app-content]');

    const activateTab = (button, focus = false) => {
      const tab = button.dataset.appTab;
      appTabs.forEach((item) => {
        const active = item === button;
        item.classList.toggle('is-active', active);
        item.setAttribute('aria-selected', String(active));
        item.tabIndex = active ? 0 : -1;
      });
      appPanels.forEach((panel) => {
        panel.hidden = panel.dataset.appContent !== tab;
      });
      if (focus) button.focus();
    };

    appTabs.forEach((button, index) => {
      button.addEventListener('click', () => activateTab(button));
      button.addEventListener('keydown', (event) => {
        if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
        event.preventDefault();
        const step = event.key === 'ArrowRight' ? 1 : -1;
        const next = appTabs[(index + step + appTabs.length) % appTabs.length];
        activateTab(next, true);
      });
    });
  } catch (err) {
    console.error('[FD] App mock setup failed:', err);
  }

  /* ====================================================================== *
   * 5. DRAG-AND-DROP COMMIT REORDER  (no preventDefault on pointerdown!)
   * ====================================================================== */
  try {
    const commitList = $('#commit-list');
    const demoNote   = $('#demo-note');

    if (commitList) {
      const ORDINALS = ['1st', '2nd', '3rd', '4th', '5th', '6th', '7th', '8th'];
      const commitRows = () => $$('[data-commit]', commitList);

      const refreshOrder = () => {
        const rows = commitRows();
        rows.forEach((row, index) => {
          const badge = $('.commit-badge', row);
          if (badge) badge.textContent = ORDINALS[index] || `${index + 1}th`;
        });
        if (demoNote) {
          const labels = rows.map((row) => {
            const title = $('.commit-text b', row);
            return title ? title.textContent.trim() : '';
          });
          demoNote.textContent = 'Order: ' + labels.filter(Boolean).join(' → ');
        }
      };

      let drag = null;

      commitList.addEventListener('pointerdown', (event) => {
        const row = event.target.closest('[data-commit]');
        if (!row) return;
        if (event.pointerType === 'mouse' && event.button !== 0) return;
        // NOTE: no event.preventDefault() here — lets click/focus still work.
        drag = { row, pointerId: event.pointerId, moved: false };
        row.classList.add('dragging');
        row.setPointerCapture?.(event.pointerId);
      });

      document.addEventListener('pointermove', (event) => {
        if (!drag || event.pointerId !== drag.pointerId) return;
        drag.moved = true;

        const y = event.clientY;
        const siblings = commitRows().filter((row) => row !== drag.row);

        let target = null;
        for (const row of siblings) {
          const rect = row.getBoundingClientRect();
          if (y < rect.top + rect.height / 2) { target = row; break; }
        }

        if (target) {
          if (drag.row.nextElementSibling !== target) commitList.insertBefore(drag.row, target);
        } else {
          const rows = commitRows();
          const last = rows[rows.length - 1];
          if (last !== drag.row) commitList.appendChild(drag.row);
        }
      }, { passive: true });

      const endDrag = (event) => {
        if (!drag || event.pointerId !== drag.pointerId) return;
        drag.row.classList.remove('dragging');
        drag = null;
        refreshOrder();
      };

      document.addEventListener('pointerup', endDrag);
      document.addEventListener('pointercancel', endDrag);

      commitList.addEventListener('keydown', (event) => {
        const row = event.target.closest('[data-commit]');
        if (!row) return;
        if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
        event.preventDefault();

        if (event.key === 'ArrowUp' && row.previousElementSibling) {
          commitList.insertBefore(row, row.previousElementSibling);
        } else if (event.key === 'ArrowDown' && row.nextElementSibling) {
          commitList.insertBefore(row.nextElementSibling, row);
        } else {
          return;
        }
        row.focus();
        refreshOrder();
      });

      refreshOrder();
    }
  } catch (err) {
    console.error('[FD] Commit drag setup failed:', err);
  }

  /* ====================================================================== *
   * 6. LATEST RELEASE
   * ====================================================================== */
  try {
    const RELEASE_API = 'https://api.github.com/repos/flessan/desktop/releases/latest';
    const versionEl = $('#latest-version');
    const tagEl     = $('#release-tag');
    const dateEl    = $('#release-date');

    const ASSET_MATCHERS = {
      'windows-msi':    /\.msi$/i,
      'windows-zip':    /windows.*\.(zip|exe)$/i,
      'linux-x64':      /(linux|appimage).*(x86[_-]?64|amd64)/i,
      'linux-arm64':    /(linux|appimage).*(arm64|aarch64)/i,
      'android-arm64':  /\.apk$/i,
      'android-x86_64': /\.apk$/i
    };

    const pickAsset = (assets, platform) => {
      const matcher = ASSET_MATCHERS[platform];
      if (!matcher) return null;
      const matches = assets.filter((asset) => matcher.test(asset.name));
      if (matches.length === 0) return null;
      if (platform.startsWith('android')) {
        const arch = platform.endsWith('arm64') ? /(arm64|aarch64|v8a)/i : /(x86[_-]?64|amd64)/i;
        return matches.find((asset) => arch.test(asset.name)) || null;
      }
      return matches[0];
    };

    (async () => {
      try {
        const response = await fetch(RELEASE_API, {
          headers: { Accept: 'application/vnd.github+json' }
        });
        if (!response.ok) throw new Error(`GitHub API ${response.status}`);
        const release = await response.json();
        const tag     = release.tag_name || '';
        const assets  = Array.isArray(release.assets) ? release.assets : [];

        if (versionEl && tag) versionEl.textContent = `v${tag.replace(/^v/, '')}`;
        if (tagEl && tag)     tagEl.textContent     = `Release ${tag.replace(/^v/, 'v')}`;
        if (dateEl && release.published_at) {
          const published = new Date(release.published_at);
          if (!Number.isNaN(published.getTime())) {
            dateEl.textContent = published.toLocaleDateString(undefined, {
              year: 'numeric', month: 'short', day: 'numeric'
            });
          }
        }
        $$('.download-card').forEach((card) => {
          const platform = card.dataset.platform;
          const asset = pickAsset(assets, platform);
          if (asset && asset.browser_download_url) {
            card.href = asset.browser_download_url;
            card.setAttribute('target', '_blank');
            card.setAttribute('rel', 'noopener noreferrer');
          }
        });
      } catch (error) {
        console.warn('[FD] Latest release could not be loaded; using static links.', error);
      }
    })();
  } catch (err) {
    console.error('[FD] Release fetch setup failed:', err);
  }

  /* ====================================================================== *
   * 7. ANIME.JS ENHANCEMENTS — loaded ASYNCHRONOUSLY, after all critical
   *    handlers are wired up. If it fails, nothing above is affected.
   * ====================================================================== */
  let anime = {};
  try {
    anime = await import('./vendor/animejs/anime.esm.min.js');
  } catch (error) {
    console.warn('[FD] Anime.js not available; animation extras skipped.', error);
  }

  const { animate, random } = anime;
  const motion = Boolean(animate) && !reduceMotion;
  if (motion) document.documentElement.classList.add('motion-ok');

  /* Confetti (only enhancement that needs anime) */
  try {
    const celebrateBtn = $('#celebrate-btn');
    const involvedSection = $('.involved');

    const spawnConfetti = (host) => {
      if (!host || !motion || !animate || typeof random !== 'function') return;
      const palette = ['#B5440E', '#E8863F', '#F0A268', '#1E6B3A', '#1F5FA8'];
      const count = 26;
      for (let i = 0; i < count; i += 1) {
        const piece = document.createElement('i');
        piece.className = 'confetti-piece';
        const size = 6 + Math.round(random(0, 6));
        piece.style.width = `${size}px`;
        piece.style.height = `${size * (0.6 + random(0, 0.6))}px`;
        piece.style.background = palette[Math.floor(random(0, palette.length - 0.001))];
        piece.style.left = `${random(4, 96)}%`;
        piece.style.opacity = '0';
        host.appendChild(piece);

        const drift = random(-60, 60);
        const fall = host.clientHeight + 120;

        animate(piece, {
          translateY: [0, fall],
          translateX: [0, drift],
          rotate: [0, random(-360, 360)],
          opacity: [
            { to: 1, duration: 180 },
            { to: 1, duration: 700 },
            { to: 0, duration: 700 }
          ],
          ease: 'outQuad',
          duration: 1700 + random(0, 600),
          onComplete: () => piece.remove()
        });
      }
    };

    if (celebrateBtn && involvedSection) {
      celebrateBtn.addEventListener('click', () => spawnConfetti(involvedSection));
    }
  } catch (err) {
    console.error('[FD] Confetti setup failed:', err);
  }

  /* ====================================================================== *
   * 8. DIAGNOSTIC — log any covered interactive buttons
   * ====================================================================== */
  setTimeout(() => {
    try {
      const tests = [
        ['theme-toggle', '#theme-toggle'],
        ['tab-history',  '#tab-history'],
        ['commit-row',   '[data-commit]'],
        ['celebrate',    '#celebrate-btn']
      ];
      tests.forEach(([name, sel]) => {
        const el = document.querySelector(sel);
        if (!el) return;
        const r = el.getBoundingClientRect();
        if (r.width === 0 || r.height === 0) return;
        const x = r.left + r.width / 2;
        const y = r.top + r.height / 2;
        if (y < 0 || y > window.innerHeight) return; // off-screen
        const top = document.elementFromPoint(x, y);
        if (top && top !== el && !el.contains(top) && !top.contains(el)) {
          console.warn(`[FD] "${name}" is covered by:`, top);
        }
      });
      console.log('[FD] Interactive controls ready.');
    } catch {}
  }, 800);
})();

/* ==========================================================================
   Giant snake zigzag — offside bleed + dynamic angle + eased scroll draw
   ========================================================================== */
(function () {
  const svg  = document.querySelector('.page-backdrop .snake-svg');
  const path = document.querySelector('.page-backdrop .snake-path');
  if (!svg || !path) return;

  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  /* ---- Tuning ----------------------------------------------------------
     Semua satuan waktu = detik (aman di 60/120/144 Hz).
     Karena zigzag sekarang full-width + bleed, jumlah belokan diatur lewat angleDeg:
       angleDeg kecil  -> lebih landai, lebih banyak belokan
       angleDeg besar  -> lebih tegak, lebih sedikit belokan
  ----------------------------------------------------------------------- */
  const CONFIG = {
    angleDeg:       38,    // sudut terhadap horizontal (coba 30–45)
    bleedPx:        140,   // px melewati tepi kiri/kanan supaya vertex & cap tak terlihat
    responsiveness: 9,     // 1/s — kecil = lebih lambat menyusul scroll
    maxSpeed:       1.1,   // progress/detik — cap kecepatan saat scroll cepat
    settleEps:      0.0006
  };
  /* ---------------------------------------------------------------------- */

  let W = 0, H = 0;

  const build = () => {
    const rect = svg.getBoundingClientRect();
    W = Math.max(1, Math.round(rect.width));
    H = Math.max(1, Math.round(rect.height));

    const strokeW  = parseFloat(getComputedStyle(path).strokeWidth) || 56;
    // bleed cukup untuk setengah stroke + miter join di sudut
    const bleedX   = Math.max(CONFIG.bleedPx, strokeW * 2.5);

    // Kedua vertex sengaja di luar viewport: kiri = -bleedX, kanan = W + bleedX
    const x0 = -bleedX;
    const x1 = W + bleedX;
    const swing = x1 - x0; // = W + 2*bleedX

    const tanA  = Math.tan((CONFIG.angleDeg * Math.PI) / 180);
    const segH  = Math.max(80, swing * tanA);
    const N     = Math.max(2, Math.round(H / segH));
    const stepY = H / N;

    let d = `M ${x0.toFixed(1)} 0`;
    for (let i = 1; i <= N; i++) {
      const x = (i % 2 === 1) ? x1 : x0;
      d += ` L ${x.toFixed(1)} ${(i * stepY).toFixed(1)}`;
    }

    svg.setAttribute('viewBox', `0 0 ${W} ${H}`);
    path.setAttribute('d', d);
  };

  build();

  if (reduceMotion) {
    path.style.strokeDashoffset = '0';
    return;
  }

  const readTarget = () => {
    const docH  = document.documentElement.scrollHeight;
    const viewH = window.innerHeight;
    const max   = Math.max(1, docH - viewH);
    const y     = window.scrollY || window.pageYOffset || 0;
    return Math.min(1, Math.max(0, y / max));
  };

  let target = readTarget();
  let drawn  = target;
  let lastT  = 0;
  let raf    = 0;

  const apply = () => {
    path.style.strokeDashoffset = (1 - drawn).toFixed(4);
  };
  apply();

  const tick = (now) => {
    raf = 0;
    const dt = lastT ? Math.min(0.05, (now - lastT) / 1000) : 1 / 60;
    lastT = now;

    const diff = target - drawn;
    if (Math.abs(diff) < CONFIG.settleEps) {
      if (drawn !== target) { drawn = target; apply(); }
      lastT = 0;
      return;
    }

    const ease = 1 - Math.exp(-CONFIG.responsiveness * dt);
    let step = diff * ease;

    const maxStep = CONFIG.maxSpeed * dt;
    if (Math.abs(step) > maxStep) step = Math.sign(step) * maxStep;
    if (Math.abs(step) > Math.abs(diff)) step = diff;

    drawn = Math.min(1, Math.max(0, drawn + step));
    apply();
    raf = requestAnimationFrame(tick);
  };

  const schedule = () => {
    if (!raf) raf = requestAnimationFrame(tick);
  };

  window.addEventListener('scroll', () => {
    target = readTarget();
    schedule();
  }, { passive: true });

  let rebuildQueued = false;
  const scheduleRebuild = () => {
    if (rebuildQueued) return;
    rebuildQueued = true;
    requestAnimationFrame(() => {
      rebuildQueued = false;
      const rect = svg.getBoundingClientRect();
      const w = Math.round(rect.width);
      const h = Math.round(rect.height);
      if (w === W && h === H) return;
      build();
      target = readTarget();
      apply();
    });
  };

  window.addEventListener('resize', scheduleRebuild, { passive: true });
  if ('ResizeObserver' in window) {
    new ResizeObserver(scheduleRebuild).observe(document.documentElement);
  }
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(scheduleRebuild);
  }
})();