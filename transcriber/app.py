"""
ClipStream transcription sidecar.

A tiny FastAPI service wrapping faster-whisper. The Java backend sends a 16 kHz mono WAV
and gets back word-level timestamps, which drive highlight detection and animated captions.

Run:  pip install -r requirements.txt
      uvicorn app:app --port 8001
"""
import os
import tempfile

from fastapi import FastAPI, File, UploadFile
from faster_whisper import WhisperModel

MODEL_SIZE = os.getenv("WHISPER_MODEL", "small")
DEVICE = os.getenv("WHISPER_DEVICE", "auto")          # "cuda" on an NVIDIA GPU, else "cpu"
COMPUTE_TYPE = os.getenv("WHISPER_COMPUTE", "int8")   # int8 quantization: fast on CPU

app = FastAPI(title="ClipStream Transcriber")
model = WhisperModel(MODEL_SIZE, device=DEVICE, compute_type=COMPUTE_TYPE)


@app.get("/health")
def health():
    return {"status": "ok", "model": MODEL_SIZE}


@app.post("/transcribe")
async def transcribe(file: UploadFile = File(...)):
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        tmp.write(await file.read())
        path = tmp.name
    try:
        segments, info = model.transcribe(path, word_timestamps=True, vad_filter=True)
        words = [
            {"start": round(w.start, 3), "end": round(w.end, 3), "text": w.word.strip()}
            for segment in segments
            for w in (segment.words or [])
            if w.word.strip()
        ]
        return {"language": info.language, "words": words}
    finally:
        os.remove(path)
