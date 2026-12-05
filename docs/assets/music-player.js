(() => {
  "use strict";

  const audioPath = "assets/audio/music_theme_erikraft_multi-tool.mp3";
  const preferenceKey = "erikraft-theme-music-enabled";
  const audio = new Audio();
  audio.loop = true;
  audio.preload = "none";
  audio.volume = 0.32;
  audio.playsInline = true;

  const getLabels = () => document.documentElement.lang.toLowerCase().startsWith("en")
    ? { enable: "Play theme music", disable: "Turn music off", resume: "Resume theme music", missing: "Music file not found" }
    : { enable: "Tocar música tema", disable: "Desativar música", resume: "Retomar música tema", missing: "Arquivo de música não encontrado" };

  let optedIn = false;
  try {
    optedIn = window.localStorage.getItem(preferenceKey) === "true";
  } catch {
    optedIn = false;
  }

  const button = document.createElement("button");
  button.type = "button";
  button.className = "music-theme-toggle";
  button.setAttribute("aria-pressed", "false");
  button.setAttribute("aria-label", getLabels().enable);
  button.innerHTML = '<span class="material-symbols-rounded" aria-hidden="true">music_note</span><span data-music-label></span>';
  document.body.append(button);

  const label = button.querySelector("[data-music-label]");
  const update = () => {
    const labels = getLabels();
    const playing = !audio.paused && !audio.ended;
    const waiting = optedIn && audio.paused;
    button.dataset.state = audio.error ? "missing" : playing ? "playing" : waiting ? "waiting" : "off";
    button.setAttribute("aria-pressed", String(playing));
    button.setAttribute("aria-label", audio.error ? labels.missing : playing ? labels.disable : waiting ? labels.resume : labels.enable);
    label.textContent = audio.error ? labels.missing : playing ? labels.disable : waiting ? labels.resume : labels.enable;
  };

  const setOptIn = (enabled) => {
    optedIn = enabled;
    try {
      window.localStorage.setItem(preferenceKey, String(enabled));
    } catch {
      // The current page still works when storage is unavailable.
    }
  };

  const startPlayback = async () => {
    if (audio.error) {
      audio.removeAttribute("src");
      audio.load();
    }
    if (!audio.src) {
      audio.src = new URL(audioPath, document.baseURI).toString();
      audio.load();
    }
    try {
      await audio.play();
    } catch (error) {
      if (error && error.name !== "NotAllowedError") {
        console.warn("ErikrafT theme music could not be played.", error);
      }
    }
    update();
  };

  button.addEventListener("click", async () => {
    if (optedIn && (!audio.paused || audio.error)) {
      setOptIn(false);
      audio.pause();
      audio.currentTime = 0;
      update();
      return;
    }
    setOptIn(true);
    await startPlayback();
  });

  audio.addEventListener("play", update);
  audio.addEventListener("pause", update);
  audio.addEventListener("ended", update);
  audio.addEventListener("error", update);
  update();

  // Resume only after the visitor has explicitly opted in on an earlier visit.
  if (optedIn) {
    audio.src = new URL(audioPath, document.baseURI).toString();
    audio.play().catch(() => update());
  }
})();
