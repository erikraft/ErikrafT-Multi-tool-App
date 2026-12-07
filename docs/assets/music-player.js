(() => {
  "use strict";

  const tracks = {
    main: {
      src: "assets/audio/music_theme_main_erikraft_multi-tool.mp3"
    },
    classic: {
      src: "assets/audio/music_theme_erikraft_multi-tool.mp3"
    }
  };
  const enabledKey = "erikraft-theme-music-enabled";
  const trackKey = "erikraft-theme-music-track";
  const audio = new Audio();
  audio.loop = true;
  audio.preload = "metadata";
  audio.volume = 0.32;
  audio.playsInline = true;

  const getLabels = () => document.documentElement.lang.toLowerCase().startsWith("en")
    ? {
        enable: "Play theme music",
        disable: "Turn music off",
        resume: "Resume theme music",
        missing: "Music file not found",
        selectTrack: "Choose theme music",
        mainTrack: "Main theme",
        classicTrack: "Classic theme"
      }
    : {
        enable: "Tocar música tema",
        disable: "Desativar música",
        resume: "Retomar música tema",
        missing: "Arquivo de música não encontrado",
        selectTrack: "Escolher música tema",
        mainTrack: "Tema principal",
        classicTrack: "Tema clássico"
      };

  let optedIn = true;
  let selectedTrack = "main";
  try {
    optedIn = window.localStorage.getItem(enabledKey) !== "false";
    const savedTrack = window.localStorage.getItem(trackKey);
    if (savedTrack && Object.prototype.hasOwnProperty.call(tracks, savedTrack)) {
      selectedTrack = savedTrack;
    }
  } catch {
    optedIn = true;
    selectedTrack = "main";
  }

  const controls = document.createElement("div");
  controls.className = "music-theme-controls";

  const trackSelector = document.createElement("select");
  trackSelector.className = "music-theme-track";
  trackSelector.setAttribute("aria-label", getLabels().selectTrack);
  trackSelector.innerHTML = '<option value="main"></option><option value="classic"></option>';
  trackSelector.value = selectedTrack;

  const button = document.createElement("button");
  button.type = "button";
  button.className = "music-theme-toggle";
  button.setAttribute("aria-pressed", "false");
  button.setAttribute("aria-label", getLabels().enable);
  button.innerHTML = '<span class="material-symbols-rounded" aria-hidden="true">music_note</span><span data-music-label></span>';

  controls.append(trackSelector, button);
  document.body.append(controls);

  const label = button.querySelector("[data-music-label]");
  const update = () => {
    const labels = getLabels();
    const playing = !audio.paused && !audio.ended;
    const waiting = optedIn && audio.paused;
    button.dataset.state = audio.error ? "missing" : playing ? "playing" : waiting ? "waiting" : "off";
    button.setAttribute("aria-pressed", String(playing));
    button.setAttribute("aria-label", audio.error ? labels.missing : playing ? labels.disable : waiting ? labels.resume : labels.enable);
    label.textContent = audio.error ? labels.missing : playing ? labels.disable : waiting ? labels.resume : labels.enable;
    trackSelector.setAttribute("aria-label", labels.selectTrack);
    trackSelector.options[0].textContent = labels.mainTrack;
    trackSelector.options[1].textContent = labels.classicTrack;
  };

  const setOptIn = (enabled) => {
    optedIn = enabled;
    try {
      window.localStorage.setItem(enabledKey, String(enabled));
    } catch {
      // Playback still works for the current page when storage is unavailable.
    }
  };

  const startPlayback = async () => {
    if (audio.error) {
      audio.removeAttribute("src");
      audio.load();
    }
    const source = new URL(tracks[selectedTrack].src, document.baseURI).toString();
    if (audio.getAttribute("src") !== source) {
      audio.src = source;
      audio.load();
    }
    try {
      await audio.play();
    } catch (error) {
      // Browsers can block audible autoplay until the visitor interacts with the page.
      if (error && error.name !== "NotAllowedError") {
        console.warn("ErikrafT theme music could not be played.", error);
      }
    }
    update();
  };

  button.addEventListener("click", async () => {
    if (optedIn && !audio.paused && !audio.error) {
      setOptIn(false);
      audio.pause();
      audio.currentTime = 0;
      update();
      return;
    }
    setOptIn(true);
    await startPlayback();
  });

  trackSelector.addEventListener("change", async () => {
    selectedTrack = Object.prototype.hasOwnProperty.call(tracks, trackSelector.value)
      ? trackSelector.value
      : "main";
    try {
      window.localStorage.setItem(trackKey, selectedTrack);
    } catch {
      // Keep the selection for the current page when storage is unavailable.
    }
    audio.pause();
    audio.currentTime = 0;
    audio.removeAttribute("src");
    audio.load();
    if (optedIn) await startPlayback();
    update();
  });

  audio.addEventListener("play", update);
  audio.addEventListener("pause", update);
  audio.addEventListener("ended", update);
  audio.addEventListener("error", update);
  update();

  // The main theme is enabled by default. A visitor can turn it off at any time.
  // Audible autoplay may still require a click depending on browser policy.
  if (optedIn) {
    startPlayback();
  }

  new MutationObserver(update).observe(document.documentElement, {
    attributes: true,
    attributeFilter: ["lang"]
  });
})();
