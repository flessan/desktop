(() => {
  const menuButton = document.querySelector(".menu-toggle");
  const nav = document.querySelector("#site-nav");

  if (menuButton && nav) {
    menuButton.addEventListener("click", () => {
      const open = menuButton.getAttribute("aria-expanded") === "true";
      menuButton.setAttribute("aria-expanded", String(!open));
      menuButton.setAttribute("aria-label", open ? "Open navigation" : "Close navigation");
      nav.classList.toggle("is-open", !open);
    });
    nav.addEventListener("click", (event) => {
      if (event.target.closest("a")) {
        menuButton.setAttribute("aria-expanded", "false");
        menuButton.setAttribute("aria-label", "Open navigation");
        nav.classList.remove("is-open");
      }
    });
  }

  const stage = document.querySelector(".preview-stage");
  const deviceButtons = [...document.querySelectorAll("[data-device]")].filter((element) => element.classList.contains("device-button"));
  const previewSize = document.querySelector("[data-preview-size]");
  let userSelectedDevice = false;

  function setDevice(device, userInitiated = false) {
    if (!stage || !["desktop", "android"].includes(device)) return;
    if (userInitiated) userSelectedDevice = true;
    stage.dataset.device = device;
    document.querySelectorAll("[data-preview-panel]").forEach((panel) => {
      panel.hidden = panel.dataset.previewPanel !== device;
    });
    deviceButtons.forEach((button) => {
      const active = button.dataset.device === device;
      button.classList.toggle("is-active", active);
      button.setAttribute("aria-pressed", String(active));
    });
    if (previewSize) previewSize.textContent = device === "desktop" ? "DESKTOP · 1280 × 820" : "ANDROID · COMPACT WIDTH";
  }

  deviceButtons.forEach((button) => {
    button.addEventListener("click", () => setDevice(button.dataset.device, true));
  });

  const mobileQuery = window.matchMedia("(max-width: 680px)");
  const syncDefaultDevice = () => {
    if (!userSelectedDevice) setDevice(mobileQuery.matches ? "android" : "desktop");
  };
  syncDefaultDevice();
  mobileQuery.addEventListener?.("change", syncDefaultDevice);

  const themeButton = document.querySelector("[data-theme-toggle]");
  const themeLabel = document.querySelector("[data-theme-label]");
  function setTheme(theme) {
    if (!stage) return;
    stage.dataset.theme = theme;
    if (themeLabel) themeLabel.textContent = theme === "dark" ? "Dark appearance" : "Light appearance";
    if (themeButton) themeButton.setAttribute("aria-label", theme === "dark" ? "Switch preview to light theme" : "Switch preview to dark theme");
  }
  themeButton?.addEventListener("click", () => setTheme(stage?.dataset.theme === "dark" ? "light" : "dark"));

  const desktopFiles = {
    "src/lib.rs": { title: "src/lib.rs", additions: "+18", deletions: "−4" },
    "src/state.rs": { title: "src/state.rs", additions: "+12", deletions: "−2" },
    "README.md": { title: "README.md", additions: "+8", deletions: "" },
    "build.yml": { title: "build.yml", additions: "+5", deletions: "−1" }
  };
  const fileTitle = document.querySelector("[data-desktop-file-title]");
  const addCount = document.querySelector("[data-desktop-additions]");
  const delCount = document.querySelector("[data-desktop-deletions]");
  document.querySelectorAll(".change-row").forEach((row) => {
    row.addEventListener("click", () => {
      document.querySelectorAll(".change-row").forEach((item) => item.classList.toggle("is-selected", item === row));
      const file = desktopFiles[row.dataset.file];
      if (!file) return;
      if (fileTitle) fileTitle.textContent = file.title;
      if (addCount) addCount.textContent = file.additions;
      if (delCount) delCount.textContent = file.deletions;
    });
  });

  document.querySelectorAll("[data-desktop-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      const tab = button.dataset.desktopTab;
      document.querySelectorAll("[data-desktop-tab]").forEach((item) => {
        const active = item === button;
        item.classList.toggle("is-active", active);
        item.setAttribute("aria-selected", String(active));
      });
      document.querySelectorAll("[data-desktop-content]").forEach((panel) => {
        panel.hidden = panel.dataset.desktopContent !== tab;
      });
    });
  });

  document.querySelectorAll("[data-android-tab]").forEach((button) => {
    button.addEventListener("click", () => {
      const tab = button.dataset.androidTab;
      document.querySelectorAll("[data-android-tab]").forEach((item) => {
        const active = item === button;
        item.classList.toggle("is-active", active);
        item.setAttribute("aria-selected", String(active));
      });
      document.querySelectorAll("[data-android-content]").forEach((panel) => {
        panel.hidden = panel.dataset.androidContent !== tab;
      });
    });
  });

  document.querySelectorAll("[data-android-file]").forEach((card) => {
    card.addEventListener("click", (event) => {
      if (event.target.closest("button")) return;
      document.querySelectorAll("[data-android-file]").forEach((item) => item.classList.toggle("is-selected", item === card));
    });
  });

  document.querySelectorAll("[data-android-nav]").forEach((button) => {
    button.addEventListener("click", () => {
      document.querySelectorAll("[data-android-nav]").forEach((item) => item.classList.toggle("is-active", item === button));
    });
  });

  const releaseApi = "https://api.github.com/repos/flessan/desktop/releases/latest";
  const releasePage = "https://github.com/flessan/desktop/releases/latest";
  const grid = document.querySelector("#download-grid");
  const latestVersion = document.querySelector("#latest-version");
  const releaseTag = document.querySelector("#release-tag");
  const releaseDate = document.querySelector("#release-date");
  const downloadNote = document.querySelector("#download-note");
  const platforms = [
    { name: "Windows x64 MSI", detail: "Installer · Program Files and Start Menu", label: "Windows · Installer", pattern: /windows-x64\.msi$/i },
    { name: "Windows x64 ZIP", detail: "Portable · Extract and run", label: "Windows · Portable", pattern: /windows-x64\.zip$/i },
    { name: "Linux x86_64", detail: "TAR.GZ package", label: "Linux", pattern: /linux-x86_64\.tar\.gz$/i },
    { name: "Linux ARM64", detail: "TAR.GZ package", label: "Linux ARM", pattern: /linux-arm64\.tar\.gz$/i },
    { name: "Android ARM64", detail: "APK · Most Android phones", label: "Android · Preview", pattern: /android-arm64-v8a\.apk$/i, android: true },
    { name: "Android x86_64", detail: "APK · Emulator builds", label: "Android · Preview", pattern: /android-x86_64\.apk$/i, android: true },
    { name: "macOS Apple silicon", detail: "ZIP package", label: "macOS", pattern: /macos-arm64\.zip$/i }
  ];

  function createDownloadCard(platform, asset) {
    const link = document.createElement("a");
    link.className = "download-card" + (platform.android ? " android-card" : "");
    link.href = asset ? asset.browser_download_url : releasePage;
    link.target = "_blank";
    link.rel = "noreferrer";
    const small = document.createElement("small");
    small.textContent = platform.label;
    const title = document.createElement("b");
    title.textContent = platform.name;
    const detail = document.createElement("span");
    detail.textContent = platform.detail;
    const action = document.createElement("strong");
    action.textContent = asset ? "Download build ↗" : "Browse release ↗";
    link.append(small, title, detail, action);
    return link;
  }

  async function loadLatestRelease() {
    try {
      const response = await fetch(releaseApi, {
        headers: { Accept: "application/vnd.github+json" },
        cache: "no-store"
      });
      if (!response.ok) throw new Error("GitHub release lookup returned " + response.status);
      const release = await response.json();
      const assets = Array.isArray(release.assets) ? release.assets : [];
      const tag = release.tag_name || "Latest release";
      if (latestVersion) latestVersion.textContent = tag.toUpperCase();
      if (releaseTag) releaseTag.textContent = tag;
      if (releaseDate) {
        releaseDate.textContent = release.published_at
          ? new Intl.DateTimeFormat(undefined, { year: "numeric", month: "short", day: "numeric" }).format(new Date(release.published_at))
          : "Published on GitHub";
      }
      if (grid) {
        grid.replaceChildren();
        platforms.forEach((platform) => {
          const asset = assets.find((item) => platform.pattern.test(item.name));
          if (!asset && platform.name.startsWith("macOS")) return;
          grid.append(createDownloadCard(platform, asset));
        });
      }
      if (downloadNote) {
        const macIncluded = assets.some((item) => /macos-arm64\.zip$/i.test(item.name));
        const androidIncluded = assets.some((item) => /android-arm64-v8a\.apk$/i.test(item.name));
        downloadNote.textContent = [
          androidIncluded ? "Android APKs are experimental preview builds, not Play Store releases." : "No Android APK is attached to the latest release.",
          macIncluded ? "macOS is included in this release." : "macOS is not included in the latest release."
        ].join(" ");
      }
    } catch (error) {
      if (latestVersion) latestVersion.textContent = "GITHUB RELEASES";
      if (releaseTag) releaseTag.textContent = "Release lookup unavailable";
      if (releaseDate) releaseDate.textContent = "Open GitHub Releases for current files";
      if (grid) {
        grid.replaceChildren();
        platforms.filter((platform) => !platform.name.startsWith("macOS")).forEach((platform) => grid.append(createDownloadCard(platform, null)));
      }
      if (downloadNote) downloadNote.textContent = "The release service could not be reached. Platform links open GitHub Releases, where available assets are listed.";
      console.warn("Unable to load the latest flessan/desktop release.", error);
    }
  }

  loadLatestRelease();
})();