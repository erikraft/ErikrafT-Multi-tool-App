import { encodeSstvSamples } from "./src/sstv/encoder.js";
import { readImageDimensions } from "./src/image-validation.js";

const $ = (id) => document.getElementById(id);
const MAX_AUDIO_BYTES = 50 * 1024 * 1024;
const MAX_IMAGE_BYTES = 15 * 1024 * 1024;
const MAX_AUDIO_SECONDS = 600;
const MAX_AUDIO_SAMPLES = 30_000_000;
let sourceImageReady = false;
let decodeWorker = null;
let recorder = null;
let recordingStream = null;
let recordTimer = null;
let recordStartedAt = 0;
let recordChunks = [];
let decodeCanvasContext = $("decodedCanvas").getContext("2d", { alpha: false });

for (const button of document.querySelectorAll("[data-tab]")) {
  button.addEventListener("click", () => {
    document.querySelectorAll("[data-tab]").forEach((item) => item.classList.toggle("active", item === button));
    document.querySelectorAll(".panel").forEach((panel) => panel.classList.toggle("active", panel.id === button.dataset.tab));
  });
}

function setDecodeStatus(message, progress = null) {
  $("decodeStatus").textContent = message;
  if (progress !== null) $("decodeProgress").style.width = Math.max(0, Math.min(100, progress)) + "%";
}

function stopWorker() {
  decodeWorker?.terminate();
  decodeWorker = null;
}

async function decodeAudioFile(file) {
  if (!(file instanceof File) || file.size <= 0 || file.size > MAX_AUDIO_BYTES) {
    throw new RangeError("O áudio deve ter até 50 MB.");
  }
  setDecodeStatus("Lendo e decodificando o arquivo de áudio…", 1);
  const bytes = await file.arrayBuffer();
  const audioContext = new AudioContext();
  let audioBuffer;
  try {
    audioBuffer = await audioContext.decodeAudioData(bytes.slice(0));
  } finally {
    await audioContext.close();
  }
  const sampleRate = audioBuffer.sampleRate;
  const length = audioBuffer.length;
  if (audioBuffer.duration > MAX_AUDIO_SECONDS || length > MAX_AUDIO_SAMPLES) {
    throw new RangeError("O áudio ultrapassa o limite de 10 minutos ou 30 milhões de amostras.");
  }
  if (sampleRate < 8000 || sampleRate > 192000) {
    throw new RangeError("Taxa de amostragem não suportada.");
  }
  const samples = new Float32Array(length);
  const channelCount = audioBuffer.numberOfChannels;
  for (let channel = 0; channel < channelCount; channel++) {
    const channelData = audioBuffer.getChannelData(channel);
    for (let index = 0; index < length; index++) samples[index] += channelData[index] / channelCount;
  }
  runDecoder(samples, sampleRate);
}

function runDecoder(samples, sampleRate) {
  stopWorker();
  $("saveDecoded").disabled = true;
  $("decodedMode").textContent = "Modo detectado: procurando cabeçalho VIS…";
  decodeCanvasContext.clearRect(0, 0, 320, 256);
  decodeWorker = new Worker(new URL("./src/worker/decoder.js", import.meta.url), { type: "module" });
  decodeWorker.onmessage = ({ data }) => {
    if (data.type === "progress") setDecodeStatus("Decodificando…", data.progress);
    if (data.type === "start") {
      $("decodedCanvas").width = data.width;
      $("decodedCanvas").height = data.height;
      $("decodedMode").textContent = "Modo detectado: " + data.mode;
      decodeCanvasContext = $("decodedCanvas").getContext("2d", { alpha: false });
      setDecodeStatus("Reconstruindo imagem linha por linha…", 10);
    }
    if (data.type === "line") {
      const pixels = new Uint8ClampedArray(data.pixels);
      const image = new ImageData(pixels, data.width, 1);
      decodeCanvasContext.putImageData(image, 0, data.line);
    }
    if (data.type === "complete") {
      const pixels = new Uint8ClampedArray(data.imageData);
      const image = new ImageData(pixels, data.width, data.height);
      decodeCanvasContext.putImageData(image, 0, 0);
      $("saveDecoded").disabled = false;
      setDecodeStatus("Decodificação concluída.", 100);
      stopWorker();
    }
    if (data.type === "error") {
      setDecodeStatus(data.error?.message || "Falha ao decodificar.");
      stopWorker();
    }
  };
  decodeWorker.onerror = (event) => {
    setDecodeStatus(event.message || "O worker de decodificação falhou.");
    stopWorker();
  };
  decodeWorker.postMessage({ samples, sampleRate, fftSize: 512 }, [samples.buffer]);
}

$("audioFile").addEventListener("change", async (event) => {
  const file = event.target.files?.[0];
  if (!file) return;
  try {
    $("audioPreview").src = URL.createObjectURL(file);
    $("audioPreview").hidden = false;
    await decodeAudioFile(file);
  } catch (error) {
    setDecodeStatus(error instanceof Error ? error.message : "Falha ao abrir áudio.");
  }
});

function stopRecording() {
  if (recorder && recorder.state !== "inactive") recorder.stop();
  clearInterval(recordTimer);
  recordTimer = null;
  $("recordButton").textContent = "● Iniciar gravação";
  $("recordButton").disabled = true;
  recordingStream?.getTracks().forEach((track) => track.stop());
  recordingStream = null;
}

$("recordButton").addEventListener("click", async () => {
  if (recorder && recorder.state === "recording") {
    stopRecording();
    return;
  }
  if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
    setDecodeStatus("Gravação pelo microfone não é suportada neste dispositivo.");
    return;
  }
  try {
    recordingStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: false, noiseSuppression: false, autoGainControl: false }
    });
    const mimeType = ["audio/webm;codecs=opus", "audio/webm", "audio/mp4"].find((type) => MediaRecorder.isTypeSupported(type));
    recorder = new MediaRecorder(recordingStream, mimeType ? { mimeType } : undefined);
    recordChunks = [];
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) recordChunks.push(event.data);
    };
    recorder.onstop = async () => {
      const blob = new Blob(recordChunks, { type: recorder.mimeType || "audio/webm" });
      recordChunks = [];
      recordingStream?.getTracks().forEach((track) => track.stop());
      recordingStream = null;
      $("recordButton").disabled = false;
      if (!blob.size || blob.size > MAX_AUDIO_BYTES) {
        setDecodeStatus("Gravação vazia ou maior que o limite de 50 MB.");
        return;
      }
      const file = new File([blob], "sstv-microphone." + (blob.type.includes("mp4") ? "mp4" : "webm"), { type: blob.type });
      $("audioPreview").src = URL.createObjectURL(blob);
      $("audioPreview").hidden = false;
      try {
        await decodeAudioFile(file);
      } catch (error) {
        setDecodeStatus(error instanceof Error ? error.message : "Não foi possível decodificar a gravação.");
      }
    };
    recorder.start(1000);
    recordStartedAt = Date.now();
    $("recordButton").textContent = "■ Parar e decodificar";
    setDecodeStatus("Gravando áudio. Mantenha o sinal SSTV próximo ao microfone…");
    recordTimer = setInterval(() => {
      const elapsed = Math.floor((Date.now() - recordStartedAt) / 1000);
      $("recordTime").textContent = Math.floor(elapsed / 60) + ":" + String(elapsed % 60).padStart(2, "0") + " / 10:00";
      if (elapsed >= MAX_AUDIO_SECONDS) stopRecording();
    }, 250);
  } catch (error) {
    setDecodeStatus(error instanceof Error ? error.message : "Permissão de microfone negada.");
  }
});

$("saveDecoded").addEventListener("click", () => {
  const canvas = $("decodedCanvas");
  const link = document.createElement("a");
  link.href = canvas.toDataURL("image/png");
  link.download = "erikraft-sstv-decoded.png";
  link.click();
});

$("imageFile").addEventListener("change", async (event) => {
  const file = event.target.files?.[0];
  sourceImageReady = false;
  $("encodeButton").disabled = true;
  if (!file) return;
  try {
    if (file.size <= 0 || file.size > MAX_IMAGE_BYTES) throw new RangeError("A imagem deve ter até 15 MB.");
    const validatedDimensions = await readImageDimensions(file);
    const bitmap = await createImageBitmap(file);
    if (
      bitmap.width !== validatedDimensions.width ||
      bitmap.height !== validatedDimensions.height ||
      bitmap.width > 8192 || bitmap.height > 8192 ||
      bitmap.width * bitmap.height > 16_000_000
    ) {
      bitmap.close();
      throw new RangeError("A imagem ultrapassa 8192 px ou 16 megapixels.");
    }
    const canvas = $("sourceCanvas");
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    const scale = Math.max(320 / bitmap.width, 256 / bitmap.height);
    const width = bitmap.width * scale;
    const height = bitmap.height * scale;
    ctx.fillStyle = "#000";
    ctx.fillRect(0, 0, 320, 256);
    ctx.drawImage(bitmap, (320 - width) / 2, (256 - height) / 2, width, height);
    bitmap.close();
    sourceImageReady = true;
    $("encodeButton").disabled = false;
    $("encodeStatus").textContent = "Imagem pronta para transmissão.";
  } catch (error) {
    $("encodeStatus").textContent = error instanceof Error ? error.message : "Não foi possível abrir a imagem.";
  }
});

function makeWav(samples, sampleRate) {
  const bytesPerSample = 2;
  const dataBytes = samples.length * bytesPerSample;
  const buffer = new ArrayBuffer(44 + dataBytes);
  const view = new DataView(buffer);
  const writeString = (offset, text) => { for (let i = 0; i < text.length; i++) view.setUint8(offset + i, text.charCodeAt(i)); };
  writeString(0, "RIFF");
  view.setUint32(4, 36 + dataBytes, true);
  writeString(8, "WAVE");
  writeString(12, "fmt ");
  view.setUint32(16, 16, true);
  view.setUint16(20, 1, true);
  view.setUint16(22, 1, true);
  view.setUint32(24, sampleRate, true);
  view.setUint32(28, sampleRate * bytesPerSample, true);
  view.setUint16(32, bytesPerSample, true);
  view.setUint16(34, 16, true);
  writeString(36, "data");
  view.setUint32(40, dataBytes, true);
  for (let i = 0; i < samples.length; i++) {
    const value = Math.max(-1, Math.min(1, samples[i]));
    view.setInt16(44 + i * 2, value < 0 ? value * 32768 : value * 32767, true);
  }
  return new Blob([buffer], { type: "audio/wav" });
}

$("encodeButton").addEventListener("click", () => {
  if (!sourceImageReady) return;
  $("encodeButton").disabled = true;
  $("encodeStatus").textContent = "Gerando tons SSTV…";
  try {
    const imageData = $("sourceCanvas").getContext("2d", { willReadFrequently: true }).getImageData(0, 0, 320, 256);
    const sampleRate = Number($("sampleRate").value);
    const samples = encodeSstvSamples(imageData, Number($("encodeMode").value), sampleRate);
    const wav = makeWav(samples, sampleRate);
    const url = URL.createObjectURL(wav);
    $("encodedAudio").src = url;
    $("downloadWav").href = url;
    $("encodedCard").hidden = false;
    $("encodeStatus").textContent = "WAV gerado (" + Math.round(wav.size / 1024) + " KB).";
  } catch (error) {
    $("encodeStatus").textContent = error instanceof Error ? error.message : "Falha ao codificar a imagem.";
  } finally {
    $("encodeButton").disabled = false;
  }
});

window.addEventListener("pagehide", () => {
  stopWorker();
  if (recorder && recorder.state === "recording") recorder.stop();
  recordingStream?.getTracks().forEach((track) => track.stop());
  clearInterval(recordTimer);
});
