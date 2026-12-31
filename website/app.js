/* GitHub Desktop landing page — interactions and Anime.js v4 motion.
   This file has no top-level static import, so `node --check` (run in CI) can
   parse it. Anime.js is loaded with a dynamic import() of the vendored ESM
   bundle; if that fails, the page stays fully readable and animations are off. */
(async () => {
  let anime = {};
  try {
    anime = await import('./vendor/animejs/anime.esm.min.js');
  } catch (error) {
    console.warn('Anime.js failed to load; animations are disabled.', error);
  }

  const {
    animate,
    stagger,
    createTimeline,
    createDraggable,
    spring,
    createDrawable,
    splitText,
    onScroll,
    random
  } = anime;

  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const motion = Boolean(animate) && !reduceMotion;
  const $ = (selector, context = document) => context.querySelector(selector);
  const $$ = (selector, context = document) => [...context.querySelectorAll(selector)];

  /* ------------------------------------------------------------------ *
   * Navigation
   * ------------------------------------------------------------------ */
  const menuButton = $('.menu-toggle');
  const nav = $('#site-nav');

  if (menuButton && nav) {
    const setMenu = (open) => {
      menuButton.setAttribute('aria-expanded', String(open));
      menuButton.setAttribute('aria-label', open ? 'Close navigation' : 'Open navigation');
      nav.classList.toggle('is-open', open);
    };
    menuButton.addEventListener('click', () => setMenu(menuButton.getAttribute('aria-expanded') !== 'true'));
    nav.addEventListener('click', (event) => {
      if (event.target.closest('a')) setMenu(false);
    });
    document.addEventListener('keydown', (event) => {
      if (event.key === 'Escape') setMenu(false);
    });
  }

  /* ------------------------------------------------------------------ *
   * Hero intro timeline (splitText + createTimeline)
   * ------------------------------------------------------------------ */
  const heroTitle = $('[data-split="chars"]');
  const heroLede = $('[data-split="words"]');

  if (motion) document.documentElement.classList.add('motion-ok');

  if (motion && heroTitle && heroLede) {
    const titleSplit = splitText(heroTitle, { chars: true, accessible: true });
    const ledeSplit = splitText(heroLede, { words: true, accessible: true });

    const intro = createTimeline({ defaults: { ease: 'outExpo' } });

    intro
      .add('.hero-mark', { scale: [0.6, 1], opacity: [0, 1], duration: 600, ease: 'outBack' }, 0)
      .add(heroTitle, { opacity: [0, 1], translateY: [16, 0], duration: 500 }, 120)
      .add(titleSplit.chars, {
        opacity: [0, 1],
        translateY: [22, 0],
        rotate: ['-8deg', '0deg'],
        delay: stagger(11),
        duration: 620
      }, 200)
      .add(heroLede, { opacity: [0, 1], duration: 300 }, 620)
      .add(ledeSplit.words, {
        opacity: [0, 1],
        translateY: [16, 0],
        delay: stagger(16),
        duration: 520
      }, 660)
      .add('.hero-actions', { opacity: [0, 1], translateY: [18, 0], duration: 500 }, 980)
      .add('.hero-meta', { opacity: [0, 1], duration: 400 }, 1140)
      .add('.app-shot', {
        opacity: [0, 1],
        translateY: [44, 0],
        scale: [0.98, 1],
        duration: 900,
        ease: 'outQuart'
      }, 920);
  }

  /* ------------------------------------------------------------------ *
   * Scroll reveals (onScroll)
   * ------------------------------------------------------------------ */
  if (motion) {
    $$('.reveal').forEach((element) => {
      animate(element, {
        translateY: [32, 0],
        opacity: [0, 1],
        duration: 720,
        ease: 'outExpo',
        autoplay: onScroll({ target: element, enter: 'bottom 86%' })
      });
    });
  }

  /* ------------------------------------------------------------------ *
   * Branch graph line drawing (createDrawable)
   * ------------------------------------------------------------------ */
  const branchPath = $('.branch-path');
  if (motion && branchPath) {
    const drawable = createDrawable(branchPath);
    const circles = $$('.branch-graph circle');

    animate(drawable, {
      draw: ['0 0', '0 1'],
      duration: 1400,
      ease: 'inOutQuad',
      autoplay: onScroll({ target: '.branch-graph', enter: 'bottom 90%' })
    });

    animate(circles, {
      opacity: [0, 1],
      delay: stagger(140, { from: 'center' }),
      duration: 420,
      ease: 'outQuad',
      autoplay: onScroll({ target: '.branch-graph', enter: 'bottom 90%' })
    });
  }

  /* ------------------------------------------------------------------ *
   * App mock — tabs and file diffs
   * ------------------------------------------------------------------ */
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

  const diffCode = $('.diff-code');
  const diffTitle = $('[data-diff-title]');
  const diffPath = $('.diff-title small');
  const diffAdd = $('[data-diff-add]');
  const diffDel = $('[data-diff-del]');

  function renderDiff(file) {
    const data = diffData[file];
    if (!data || !diffCode) return;
    if (diffTitle) diffTitle.textContent = data.title;
    if (diffPath) diffPath.textContent = data.path;
    if (diffAdd) diffAdd.textContent = data.add;
    if (diffDel) {
      diffDel.textContent = data.del;
      diffDel.hidden = !data.del;
    }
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
  }

  $$('.change-row').forEach((row) => {
    row.addEventListener('click', () => {
      $$('.change-row').forEach((item) => item.classList.toggle('is-selected', item === row));
      renderDiff(row.dataset.file);
    });
  });

  $$('[data-app-tab]').forEach((button) => {
    button.addEventListener('click', () => {
      const tab = button.dataset.appTab;
      $$('[data-app-tab]').forEach((item) => {
        const active = item === button;
        item.classList.toggle('is-active', active);
        item.setAttribute('aria-selected', String(active));
      });
      $$('[data-app-content]').forEach((panel) => {
        panel.hidden = panel.dataset.appContent !== tab;
      });
    });
  });

  /* ------------------------------------------------------------------ *
   * Drag-and-drop commit reorder (createDraggable + spring)
   * ------------------------------------------------------------------ */
  const commitList = $('#commit-list');
  const commitNote = $('#demo-note');
  const ordinal = (index) => {
    const n = index + 1;
    const mod100 = n % 100;
    if (mod100 >= 11 && mod100 <= 13) return `${n}th`;
    const suffix = { 1: 'st', 2: 'nd', 3: 'rd' }[n % 10] || 'th';
    return `${n}${suffix}`;
  };

  function commitRows() {
    return commitList ? $$('[data-commit]', commitList) : [];
  }

  function rowStep() {
    const first = commitRows()[0];
    if (!first) return 0;
    return first.getBoundingClientRect().height + 8; // 8px list gap
  }

  function updateCommitOrder() {
    const rows = commitRows();
    rows.forEach((row, index) => {
      const badge = $('.commit-badge', row);
      if (badge) badge.textContent = ordinal(index);
    });
    if (commitNote) {
      const names = rows.map((row) => $('b', row)?.textContent || '').filter(Boolean);
      commitNote.textContent = `Order: ${names.join(' → ')}`;
    }
  }

  if (commitList && createDraggable) {
    commitRows().forEach((row) => {
      createDraggable(row, {
        container: commitList,
        x: false,
        y: true,
        releaseEase: spring({ stiffness: 240, damping: 22, mass: 1 }),
        onDrag: (draggable) => {
          const rows = commitRows();
          const from = rows.indexOf(draggable.$target);
          const step = rowStep();
          const to = Math.max(0, Math.min(rows.length - 1, from + Math.round(draggable.y / step)));
          rows.forEach((other, index) => {
            if (other === draggable.$target) return;
            let offset = 0;
            if (from < to && index > from && index <= to) offset = -step;
            else if (to < from && index >= to && index < from) offset = step;
            if (other.__shift !== offset) {
              other.__shift = offset;
              animate(other, { y: offset, duration: 220, ease: 'outQuad' });
            }
          });
        },
        onRelease: (draggable) => {
          const row = draggable.$target;
          const rows = commitRows();
          const from = rows.indexOf(row);
          const step = rowStep();
          const to = Math.max(0, Math.min(rows.length - 1, from + Math.round(draggable.y / step)));

          if (to !== from) {
            const reference = rows[to];
            commitList.insertBefore(row, to > from ? reference.nextSibling : reference);
          }

          // The release animation has already been created; stop it and snap the
          // transform back to zero now that the DOM order matches the visual one.
          draggable.stop();
          draggable.setY(0, true);

          commitRows().forEach((other) => {
            if (other === row) return;
            if (other.__shift) {
              other.__shift = 0;
              animate(other, { y: 0, duration: 320, ease: 'outQuart' });
            }
          });

          updateCommitOrder();
        }
      });
    });
  }

  /* ------------------------------------------------------------------ *
   * Confetti (restrained DOM particles animated with anime.js)
   * ------------------------------------------------------------------ */
  const involvedSection = $('.involved');
  const confettiColors = ['#08872b', '#0969da', '#1f2328', '#d29922', '#8250df'];
  let confettiLaunched = false;

  function launchConfetti(count = 28) {
    if (!motion || !involvedSection) return;
    const bounds = involvedSection.getBoundingClientRect();

    for (let i = 0; i < count; i += 1) {
      const piece = document.createElement('i');
      piece.className = 'confetti-piece';
      piece.style.left = `${random(2, 98)}%`;
      piece.style.background = confettiColors[Math.floor(random(0, confettiColors.length))];
      piece.style.width = `${random(6, 10)}px`;
      piece.style.height = `${random(8, 14)}px`;
      if (random(0, 1) > 0.6) piece.style.borderRadius = '50%';
      involvedSection.appendChild(piece);

      animate(piece, {
        translateY: [random(-20, 10), bounds.height + random(30, 90)],
        translateX: () => random(-70, 70),
        rotate: () => random(-540, 540),
        scale: [1, random(0.35, 0.7)],
        opacity: [1, 0],
        delay: random(0, 260),
        duration: random(1500, 2500),
        ease: 'inQuad',
        onComplete: () => piece.remove()
      });
    }
  }

  const celebrateButton = $('#celebrate-btn');
  if (celebrateButton) {
    celebrateButton.addEventListener('click', () => launchConfetti(36));
  }

  if (motion && involvedSection) {
    onScroll({
      target: involvedSection,
      enter: 'bottom 70%',
      onEnter: () => {
        if (confettiLaunched) return;
        confettiLaunched = true;
        launchConfetti(24);
      }
    });
  }

  /* ------------------------------------------------------------------ *
   * Latest release + download links
   * ------------------------------------------------------------------ */
  const releaseApi = 'https://api.github.com/repos/flessan/desktop/releases/latest';
  const releasePage = 'https://github.com/flessan/desktop/releases/latest';
  const latestVersion = $('#latest-version');
  const releaseTag = $('#release-tag');
  const releaseDate = $('#release-date');
  const downloadNote = $('#download-note');
  const platforms = [
    { name: 'Windows x64 MSI', label: 'Windows · Installer', pattern: /windows-x64\.msi$/i },
    { name: 'Windows x64 ZIP', label: 'Windows · Portable', pattern: /windows-x64\.zip$/i },
    { name: 'Linux x86_64', label: 'Linux', pattern: /linux-x86_64\.tar\.gz$/i },
    { name: 'Linux ARM64', label: 'Linux ARM', pattern: /linux-arm64\.tar\.gz$/i },
    { name: 'Android ARM64', label: 'Android · Preview', pattern: /android-arm64-v8a\.apk$/i, android: true },
    { name: 'Android x86_64', label: 'Android · Preview', pattern: /android-x86_64\.apk$/i, android: true }
  ];

  function applyRelease(release) {
    const assets = Array.isArray(release?.assets) ? release.assets : [];
    const tag = release?.tag_name || 'Latest release';
    if (latestVersion) latestVersion.textContent = tag.toUpperCase();
    if (releaseTag) releaseTag.textContent = tag;
    if (releaseDate) {
      releaseDate.textContent = release?.published_at
        ? new Intl.DateTimeFormat(undefined, { year: 'numeric', month: 'short', day: 'numeric' }).format(new Date(release.published_at))
        : 'Published on GitHub';
    }

    platforms.forEach((platform) => {
      const asset = assets.find((item) => platform.pattern.test(item.name));
      const card = $$('.download-card').find((element) => element.querySelector('b')?.textContent.trim() === platform.name);
      if (card) {
        if (asset) card.href = asset.browser_download_url;
        const action = card.querySelector('strong');
        if (action) action.textContent = asset ? 'Download build ↗' : 'Browse release ↗';
      }
      if (platform.name === 'Windows x64 MSI' && asset) {
        $$('.download-windows').forEach((link) => { link.href = asset.browser_download_url; });
      }
    });

    if (downloadNote) {
      const androidIncluded = assets.some((item) => /android-arm64-v8a\.apk$/i.test(item.name));
      downloadNote.textContent = androidIncluded
        ? 'Android APKs are experimental preview builds, not Play Store releases.'
        : 'No Android APK is attached to the latest release.';
    }
  }

  async function loadLatestRelease() {
    try {
      const response = await fetch(releaseApi, {
        headers: { Accept: 'application/vnd.github+json' },
        cache: 'no-store'
      });
      if (!response.ok) throw new Error(`GitHub release lookup returned ${response.status}`);
      applyRelease(await response.json());
    } catch (error) {
      // Keep the neutral copy from the markup; the download links already point at GitHub Releases.
      if (releaseTag) releaseTag.textContent = 'Latest release';
      if (releaseDate) releaseDate.textContent = 'See GitHub Releases for files';
      if (downloadNote) downloadNote.textContent = 'Release details could not be loaded here. Each link opens the latest GitHub release page.';
      console.warn('Unable to load the latest flessan/desktop release.', error);
    }
  }

  loadLatestRelease();
})();
