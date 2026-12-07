#!/usr/bin/env python3
"""ARCH-SDR PNC380 gateway.

Controls a local OpenWebRX+ instance and exposes a small HTTP control API plus
a continuous AAC audio stream for the non-touch PNC380 app.
"""

import asyncio
import json
import logging
import math
import os
import signal
import struct
import time
from array import array
from collections import deque
from pathlib import Path

from aiohttp import ClientSession, WSMsgType, web

from tone_decoder import ToneDecoder

ROOT = Path(__file__).resolve().parent
PRESETS_FILE = Path(os.environ.get("ARCH_SDR_PRESETS", str(ROOT / "presets.json")))
STATE_DIR = Path(os.environ.get("ARCH_SDR_STATE_DIR", "/var/lib/arch-sdr-gateway"))
STATE_FILE = STATE_DIR / "current-preset.json"
OWRX_WS = os.environ.get("ARCH_OWRX_WS", "ws://127.0.0.1:8075/ws/")
LISTEN_HOST = os.environ.get("ARCH_SDR_BIND", "127.0.0.1")
LISTEN_PORT = int(os.environ.get("ARCH_SDR_PORT", "8099"))
AUDIO_RATE = 48000
AUDIO_FRAME_SAMPLES = 960
AUDIO_FRAME_BYTES = AUDIO_FRAME_SAMPLES * 2
PCM_RATE = 48000
PCM_CHANNELS = 1
PCM_SAMPLE_BYTES = 2
PCM_PREBUFFER_BYTES = PCM_RATE * PCM_CHANNELS * PCM_SAMPLE_BYTES // 10
MAX_MSG_SIZE = 8 * 1024 * 1024
OWRX_SQUELCH_DISABLED_DB = -150

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s: %(message)s",
)
LOG = logging.getLogger("arch-sdr-gateway")

def load_saved_preset():
    try:
        with STATE_FILE.open("r", encoding="utf-8") as handle:
            value = json.load(handle)
        return value if isinstance(value, dict) and value.get("id") else None
    except Exception:
        return None


def save_saved_preset(preset):
    try:
        STATE_DIR.mkdir(parents=True, exist_ok=True)
        tmp = STATE_FILE.with_suffix(".tmp")
        with tmp.open("w", encoding="utf-8") as handle:
            json.dump(preset, handle, ensure_ascii=False, separators=(",", ":"))
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(tmp, STATE_FILE)
    except Exception as exc:
        LOG.warning("could not persist current preset: %s", exc)


IMA_INDEX_TABLE = [-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8]
IMA_STEP_TABLE = [
    7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
    34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
    130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371,
    408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060,
    1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749,
    3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132,
    7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818,
    18500, 20350, 22385, 24623, 27086, 29794, 32767,
]
SYNC = b"SYNC"


class AdpcmDecoder:
    def __init__(self):
        self.reset()

    def reset(self):
        self.step_index = 0
        self.predictor = 0
        self.step = 0
        self.synchronized = 0
        self.phase = 0
        self.sync_buffer = bytearray(4)
        self.sync_buffer_index = 0
        self.sync_counter = 0

    def _decode_nibble(self, nibble):
        self.step_index += IMA_INDEX_TABLE[nibble]
        self.step_index = max(0, min(88, self.step_index))
        diff = self.step >> 3
        if nibble & 1:
            diff += self.step >> 2
        if nibble & 2:
            diff += self.step >> 1
        if nibble & 4:
            diff += self.step
        if nibble & 8:
            diff = -diff
        self.predictor += diff
        self.predictor = max(-32768, min(32767, self.predictor))
        self.step = IMA_STEP_TABLE[self.step_index]
        return self.predictor

    def decode_with_sync(self, data):
        out = array("h")
        for value in data:
            if self.phase == 0:
                if value != SYNC[self.synchronized]:
                    self.synchronized = 0
                else:
                    self.synchronized += 1
                if self.synchronized == 4:
                    self.sync_buffer_index = 0
                    self.phase = 1
            elif self.phase == 1:
                self.sync_buffer[self.sync_buffer_index] = value
                self.sync_buffer_index += 1
                if self.sync_buffer_index == 4:
                    self.step_index = int.from_bytes(self.sync_buffer[0:2], "little", signed=True)
                    self.predictor = int.from_bytes(self.sync_buffer[2:4], "little", signed=True)
                    self.sync_counter = 1000
                    self.phase = 2
            elif self.phase == 2:
                out.append(self._decode_nibble(value & 0x0F))
                out.append(self._decode_nibble((value >> 4) & 0x0F))
                if self.sync_counter == 0:
                    self.synchronized = 0
                    self.phase = 0
                else:
                    self.sync_counter -= 1
        return out


class LinearResampler:
    def __init__(self):
        self.last = None
        self.pos = 0.0

    def reset(self):
        self.last = None
        self.pos = 0.0

    def process(self, pcm, input_rate, output_rate):
        if not pcm or input_rate == output_rate:
            return pcm
        samples = list(pcm)
        if self.last is None:
            samples.insert(0, samples[0])
            self.last = samples[0]
        else:
            samples.insert(0, self.last)
        step = float(input_rate) / float(output_rate)
        out = array("h")
        pos = self.pos
        limit = len(samples) - 1
        while pos < limit:
            index = int(pos)
            frac = pos - index
            value = samples[index] * (1.0 - frac) + samples[index + 1] * frac
            out.append(max(-32768, min(32767, int(round(value)))))
            pos += step
        self.pos = max(0.0, pos - limit)
        self.last = samples[-1]
        return out


class SquelchGate:
    """Adaptive squelch based only on valid S-meter samples.

    OpenWebRX can emit null/zero S-meter values while a profile restarts. Those
    samples must not be mistaken for a -150 dB noise floor, otherwise the
    gateway threshold can remain locked at its minimum for the whole session.
    """

    def __init__(self):
        self.offset_db = 0.0
        self.reset()

    def set_offset(self, offset_db):
        self.offset_db = max(-12.0, min(30.0, float(offset_db)))

    def reset(self):
        self.open = False
        self.noise_db = None
        self.noise_samples = deque(maxlen=24)
        self.last_signal_at = 0.0
        self.last_debug_at = 0.0

    def update(self, preset, rf_power=None):
        mode = str(preset.get("squelchMode", "off")).lower()
        if mode != "auto":
            self.reset()
            return True
        try:
            power = float(rf_power) if rf_power is not None else 0.0
        except (TypeError, ValueError):
            power = 0.0
        if power <= 0.0:
            return self.open
        rf_db = 10.0 * math.log10(power)
        if not self.open:
            # Only noise samples update the floor. Once a signal opens the
            # gate, freezing the floor prevents a long transmission from
            # raising the threshold and shortening the next signal.
            self.noise_samples.append(rf_db)
            self.noise_db = min(self.noise_samples)
        if self.noise_db is None:
            return self.open
        open_threshold = max(-90.0, min(-20.0, self.noise_db + 7.0 + self.offset_db))
        close_threshold = open_threshold - 2.0
        now = time.monotonic()
        if rf_db >= open_threshold:
            self.open = True
            self.last_signal_at = now
        elif self.open and rf_db < close_threshold and now - self.last_signal_at > 0.35:
            self.open = False
        if now - self.last_debug_at >= 5.0:
            LOG.info("squelch noise=%.1f rf=%.1f threshold=%.1f open=%s",
                     self.noise_db, rf_db, open_threshold, self.open)
            self.last_debug_at = now
        return self.open

    def apply(self, pcm, preset, rf_power=None):
        if not pcm:
            return pcm
        if self.update(preset, rf_power):
            return pcm
        return array("h", [0]) * len(pcm)


class AudioEncoder:
    def __init__(self):
        self.proc = None
        self.clients = set()
        self.stdin_queue = asyncio.Queue(maxsize=120)
        self.reader_task = None
        self.writer_task = None
        self.stderr_task = None
        self.running = False
        self.preroll = bytearray()

    async def start(self):
        self.proc = await asyncio.create_subprocess_exec(
            "ffmpeg", "-hide_banner", "-loglevel", "warning", "-nostdin",
            "-f", "s16le", "-ar", str(AUDIO_RATE), "-ac", "1", "-i", "pipe:0",
            "-c:a", "libmp3lame", "-b:a", "64k",
            "-minrate", "64k", "-maxrate", "64k", "-bufsize", "64k",
            "-ar", "48000", "-ac", "1", "-flush_packets", "1",
            "-id3v2_version", "3",
            "-f", "mp3", "pipe:1",
            stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
        )
        self.running = True
        self.reader_task = asyncio.create_task(self._read_output(), name="aac-reader")
        self.writer_task = asyncio.create_task(self._write_input(), name="pcm-writer")
        self.stderr_task = asyncio.create_task(self._read_stderr(), name="ffmpeg-stderr")

    async def stop(self):
        self.running = False
        for task in (self.reader_task, self.writer_task, self.stderr_task):
            if task:
                task.cancel()
        if self.proc and self.proc.returncode is None:
            try:
                if self.proc.stdin:
                    self.proc.stdin.close()
                self.proc.terminate()
                await asyncio.wait_for(self.proc.wait(), 2.0)
            except Exception:
                try:
                    self.proc.kill()
                except Exception:
                    pass

    def add_client(self):
        queue = asyncio.Queue(maxsize=180)
        self.clients.add(queue)
        # A late HTTP client must receive the MP3 stream header and a few
        # complete frames first. Android 7 Stagefright otherwise stays in
        # buffering when it joins in the middle of a live MP3 stream.
        if self.preroll:
            try:
                queue.put_nowait(bytes(self.preroll))
            except Exception:
                pass
        return queue

    def remove_client(self, queue):
        self.clients.discard(queue)

    async def feed_pcm(self, pcm):
        if not pcm:
            return
        raw = pcm.tobytes()
        offset = 0
        while offset < len(raw):
            frame = raw[offset:offset + AUDIO_FRAME_BYTES]
            offset += AUDIO_FRAME_BYTES
            try:
                self.stdin_queue.put_nowait(frame)
            except asyncio.QueueFull:
                try:
                    self.stdin_queue.get_nowait()
                except Exception:
                    pass
                try:
                    self.stdin_queue.put_nowait(frame)
                except Exception:
                    pass

    async def _write_input(self):
        silence = b"\0" * AUDIO_FRAME_BYTES
        frame_period = AUDIO_FRAME_SAMPLES / float(AUDIO_RATE)
        next_deadline = time.monotonic()
        last_real_frame = time.monotonic()
        while self.running and self.proc and self.proc.stdin:
            now = time.monotonic()
            timeout = max(0.0, min(frame_period, next_deadline - now))
            frame = None
            try:
                frame = await asyncio.wait_for(self.stdin_queue.get(), timeout=timeout)
            except asyncio.TimeoutError:
                pass

            now = time.monotonic()
            if frame is None:
                if now - last_real_frame < 0.06:
                    continue
                frame = silence
            else:
                last_real_frame = now

            delay = next_deadline - now
            if delay > 0:
                await asyncio.sleep(delay)
            elif delay < -0.25:
                # If the system was stalled, do not burst-catch-up. Reset the
                # clock and drop stale frames to keep live latency bounded.
                while not self.stdin_queue.empty():
                    try:
                        self.stdin_queue.get_nowait()
                    except Exception:
                        break
                next_deadline = time.monotonic()

            try:
                self.proc.stdin.write(frame)
                await self.proc.stdin.drain()
            except Exception as exc:
                LOG.warning("ffmpeg stdin failed: %s", exc)
                await asyncio.sleep(0.2)
                next_deadline = time.monotonic()
                continue
            next_deadline += frame_period
            now = time.monotonic()
            if next_deadline < now - 0.25:
                next_deadline = now + frame_period

    async def _read_output(self):
        while self.running and self.proc and self.proc.stdout:
            try:
                chunk = await self.proc.stdout.read(4096)
            except Exception:
                break
            if not chunk:
                break
            if len(self.preroll) < 16384:
                need = 16384 - len(self.preroll)
                self.preroll.extend(chunk[:need])
            for queue in list(self.clients):
                try:
                    queue.put_nowait(chunk)
                except asyncio.QueueFull:
                    try:
                        queue.get_nowait()
                    except Exception:
                        pass
                    try:
                        queue.put_nowait(chunk)
                    except Exception:
                        pass

    async def _read_stderr(self):
        while self.running and self.proc and self.proc.stderr:
            try:
                line = await self.proc.stderr.readline()
            except Exception:
                break
            if not line:
                break
            LOG.info("ffmpeg: %s", line.decode("utf-8", "replace").strip())




class PcmEncoder:
    """Paces decoded 48 kHz PCM into a continuous low-latency HTTP stream."""

    def __init__(self):
        self.clients = set()
        self.stdin_queue = asyncio.Queue(maxsize=120)
        self.writer_task = None
        self.running = False
        self.preroll = bytearray()
        self.real_frames = 0
        self.silence_frames = 0
        self.output_bytes = 0
        self.last_real_at = 0.0
        self.report_started = time.monotonic()

    async def start(self):
        self.running = True
        self.report_started = time.monotonic()
        self.writer_task = asyncio.create_task(self._broadcast_loop(), name="pcm-broadcast")

    async def stop(self):
        self.running = False
        if self.writer_task:
            self.writer_task.cancel()
            try:
                await self.writer_task
            except asyncio.CancelledError:
                pass
            self.writer_task = None

    def add_client(self):
        queue = asyncio.Queue(maxsize=48)
        self.clients.add(queue)
        if self.preroll:
            try:
                queue.put_nowait(bytes(self.preroll))
            except Exception:
                pass
        return queue

    def remove_client(self, queue):
        self.clients.discard(queue)

    async def feed_pcm(self, pcm):
        if not pcm:
            return
        raw = pcm.tobytes()
        offset = 0
        while offset < len(raw):
            frame = raw[offset:offset + AUDIO_FRAME_BYTES]
            offset += AUDIO_FRAME_BYTES
            try:
                self.stdin_queue.put_nowait(frame)
            except asyncio.QueueFull:
                try:
                    self.stdin_queue.get_nowait()
                except Exception:
                    pass
                try:
                    self.stdin_queue.put_nowait(frame)
                except Exception:
                    pass

    def flush(self):
        """Drop stale live audio when the radio preset changes."""
        self.preroll.clear()
        while not self.stdin_queue.empty():
            try:
                self.stdin_queue.get_nowait()
            except Exception:
                break
        for queue in list(self.clients):
            while not queue.empty():
                try:
                    queue.get_nowait()
                except Exception:
                    break

    async def _broadcast_loop(self):
        silence = b"\0" * AUDIO_FRAME_BYTES
        frame_period = AUDIO_FRAME_SAMPLES / float(AUDIO_RATE)
        next_deadline = time.monotonic()
        last_real_frame = time.monotonic()
        while self.running:
            now = time.monotonic()
            timeout = max(0.0, min(frame_period, next_deadline - now))
            frame = None
            try:
                frame = await asyncio.wait_for(self.stdin_queue.get(), timeout=timeout)
            except asyncio.TimeoutError:
                pass

            now = time.monotonic()
            if frame is None:
                if now - last_real_frame < 0.06:
                    continue
                frame = silence
                self.silence_frames += 1
            else:
                last_real_frame = now
                self.real_frames += 1
                self.last_real_at = now

            delay = next_deadline - now
            if delay > 0:
                await asyncio.sleep(delay)
            elif delay < -0.20:
                while not self.stdin_queue.empty():
                    try:
                        self.stdin_queue.get_nowait()
                    except Exception:
                        break
                next_deadline = time.monotonic()

            self.preroll.extend(frame)
            if len(self.preroll) > PCM_PREBUFFER_BYTES:
                del self.preroll[:-PCM_PREBUFFER_BYTES]
            self.output_bytes += len(frame)
            for queue in list(self.clients):
                try:
                    queue.put_nowait(frame)
                except asyncio.QueueFull:
                    try:
                        queue.get_nowait()
                    except Exception:
                        pass
                    try:
                        queue.put_nowait(frame)
                    except Exception:
                        pass

            next_deadline += frame_period
            now = time.monotonic()
            if now - self.report_started >= 10.0:
                wall = now - self.report_started
                frames = self.real_frames + self.silence_frames
                LOG.info("PCM live: wall=%.2fs audio=%.2fs real=%s silence=%s",
                         wall, frames * frame_period, self.real_frames, self.silence_frames)
                self.report_started = now
            if next_deadline < now - 0.20:
                next_deadline = now + frame_period





class AdpcmBroadcaster:
    """Forwards audio only while the squelch is open; sends no audio when muted."""

    def __init__(self):
        self.clients = set()
        self.preroll = bytearray()
        self.max_preroll = 4800
        self.running = False

    async def start(self):
        self.running = True

    async def stop(self):
        self.running = False

    def add_client(self):
        queue = asyncio.Queue(maxsize=96)
        self.clients.add(queue)
        if self.preroll:
            try:
                queue.put_nowait(bytes(self.preroll))
            except Exception:
                pass
        return queue

    def remove_client(self, queue):
        self.clients.discard(queue)

    def feed(self, data, audible=True):
        if not data or not audible:
            return
        self.preroll.extend(data)
        if len(self.preroll) > self.max_preroll:
            del self.preroll[:-self.max_preroll]
        for queue in list(self.clients):
            try:
                queue.put_nowait(bytes(data))
            except asyncio.QueueFull:
                try:
                    queue.get_nowait()
                except Exception:
                    pass
                try:
                    queue.put_nowait(bytes(data))
                except Exception:
                    pass

    def flush(self):
        self.preroll.clear()
        for queue in list(self.clients):
            while not queue.empty():
                try:
                    queue.get_nowait()
                except Exception:
                    break


class OwrxController:
    def __init__(self, encoder, pcm_encoder, adpcm_encoder):
        self.encoder = encoder
        self.pcm_encoder = pcm_encoder
        self.adpcm_encoder = adpcm_encoder
        self.decoder = AdpcmDecoder()
        self.hd_decoder = AdpcmDecoder()
        self.hd_resampler = LinearResampler()
        self.gate = SquelchGate()
        self.connected = False
        self.dsp_started = False
        self.current_profile = None
        self.current_center_frequency = None
        self.current_preset = load_saved_preset()
        self.config = {}
        self.profiles = []
        self.modes = []
        self.smeter = None
        self.dmr_meta = {}
        self.dmr_meta_at = 0.0
        self.dmr_slots = {0: {}, 1: {}}
        self.dmr_slot_at = {0: 0.0, 1: 0.0}
        self.active_decoder = None
        self.decoder_messages = deque(maxlen=200)
        self.pre_dmr_preset = None
        self.nr_level = 0
        self.squelch_offset_db = 0.0
        self.tone_decode_enabled = False
        self.tone_decoder = ToneDecoder(AUDIO_RATE)
        self.last_error = ""
        self.config_event = asyncio.Event()
        self.profile_config_event = asyncio.Event()
        self.reapply_after_connect = False
        self.restore_task = None
        self.select_lock = asyncio.Lock()
        self.ws = None
        self.spectrum_data = None
        self.spectrum_at = 0.0
        self.spectrum_clients = set()
        self.spectrum_broadcast_at = 0.0

    async def run(self):
        while True:
            try:
                await self._run_once()
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                self.last_error = str(exc)
                LOG.warning("OpenWebRX connection failed: %s", exc)
            self.connected = False
            self.dsp_started = False
            self.current_profile = None
            self.current_center_frequency = None
            self.decoder.reset()
            self.hd_decoder.reset()
            self.hd_resampler.reset()
            await asyncio.sleep(2.0)

    async def _run_once(self):
        LOG.info("connecting OpenWebRX %s", OWRX_WS)
        async with ClientSession() as session:
            async with session.ws_connect(OWRX_WS, heartbeat=20, max_msg_size=MAX_MSG_SIZE) as ws:
                self.ws = ws
                try:
                    await ws.send_str("SERVER DE CLIENT client=openwebrx-client type=receiver")
                    async for msg in ws:
                        if msg.type == WSMsgType.TEXT:
                            await self._handle_text(ws, msg.data)
                        elif msg.type == WSMsgType.BINARY:
                            await self._handle_binary(msg.data)
                        elif msg.type in (WSMsgType.CLOSE, WSMsgType.CLOSED, WSMsgType.ERROR):
                            break
                finally:
                    self.ws = None

    async def _handle_text(self, ws, text):
        if not self.connected:
            if text.startswith("CLIENT DE SERVER"):
                self.connected = True
                self.last_error = ""
                self.reapply_after_connect = self.current_preset is not None
                self.smeter = None
                self.gate.reset()
                self.adpcm_encoder.flush()
                LOG.info("OpenWebRX handshake: %s", text)
                await self._send_json(ws, {
                    "type": "connectionproperties",
                    "params": {"output_rate": AUDIO_RATE, "hd_output_rate": AUDIO_RATE},
                })
            return
        try:
            message = json.loads(text)
        except Exception:
            return
        kind = message.get("type")
        value = message.get("value")
        if kind == "config" and isinstance(value, dict):
            self.config.update({k: v for k, v in value.items() if v is not None})
            self.config_event.set()
            self.profile_config_event.set()
            if (self.reapply_after_connect and self.current_preset is not None
                    and not self.dsp_started):
                self.reapply_after_connect = False
                self.restore_task = asyncio.create_task(
                    self._restore_after_connect(), name="owrx-restore-preset")
        elif kind == "profiles" and isinstance(value, list):
            self.profiles = value
        elif kind == "modes" and isinstance(value, list):
            self.modes = value
        elif kind == "smeter":
            self.smeter = value
        elif kind == "secondary_demod":
            self.decoder_messages.append({
                "at": time.time(),
                "value": value,
            })
        elif kind == "metadata" and isinstance(value, dict):
            now = time.monotonic()
            self.dmr_meta = value
            self.dmr_meta_at = now
            try:
                slot = int(value.get("slot"))
            except (TypeError, ValueError):
                slot = -1
            if slot in (0, 1):
                self.dmr_slots[slot] = value
                self.dmr_slot_at[slot] = now
        elif kind in ("sdr_error", "demodulator_error", "backoff"):
            self.last_error = str(value)
            LOG.warning("OpenWebRX %s: %s", kind, value)

    async def _handle_binary(self, data):
        if not data:
            return
        opcode = data[0]
        payload = data[1:]
        if opcode == 1:
            self.spectrum_data = bytes(payload)
            self.spectrum_at = time.monotonic()
            now = self.spectrum_at
            if now - self.spectrum_broadcast_at >= 0.18:
                self.spectrum_broadcast_at = now
                meta = self.spectrum_snapshot(include_data=False)
                if meta:
                    for queue in list(self.spectrum_clients):
                        try:
                            queue.put_nowait((meta, self.spectrum_data))
                        except asyncio.QueueFull:
                            try: queue.get_nowait()
                            except Exception: pass
                            try: queue.put_nowait((meta, self.spectrum_data))
                            except Exception: pass
            return
        if opcode == 2:
            pcm = self.decoder.decode_with_sync(payload)
            input_rate = AUDIO_RATE
        elif opcode == 4:
            pcm = self.hd_decoder.decode_with_sync(payload)
            input_rate = AUDIO_RATE
        else:
            return
        if not pcm:
            return
        if input_rate != AUDIO_RATE:
            pcm = self.hd_resampler.process(pcm, input_rate, AUDIO_RATE)
        if not pcm:
            return
        audible = True
        if self.current_preset and str(self.current_preset.get("mode", "")).lower() == "nfm":
            frequency = int(self.current_preset.get("freq", 0))
            tone_available = (136000000 <= frequency <= 174000000) or (400000000 <= frequency <= 520000000)
            if self.tone_decode_enabled:
                self.tone_decoder.process(pcm, tone_available)
        if self.current_preset:
            squelch_mode = str(self.current_preset.get("squelchMode", "off")).lower()
            if squelch_mode == "auto":
                audible = self.gate.update(self.current_preset, self.smeter)
                if not audible:
                    pcm = array("h", [0]) * len(pcm)
            else:
                audible = True
        if payload:
            self.adpcm_encoder.feed(payload, audible=audible)
        await self.encoder.feed_pcm(pcm)
        await self.pcm_encoder.feed_pcm(pcm)

    async def _send_json(self, ws, payload):
        await ws.send_str(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))

    async def _restore_after_connect(self):
        try:
            await asyncio.sleep(0.05)
            preset = self.current_preset
            if preset is None or not self.connected:
                return
            LOG.info("restoring preset after reconnect: %s", preset.get("id"))
            self.current_profile = None
            await self.select_preset(dict(preset))
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            self.last_error = "恢复原频点失败: %s" % exc
            LOG.warning("restore preset failed: %s", exc)

    async def select_preset(self, preset):
        async with self.select_lock:
            if not self.connected:
                raise RuntimeError("OpenWebRX 尚未连接")
            self.smeter = None
            self.gate.reset()
            self.adpcm_encoder.flush()
            requested_decoder = str(preset.get("decoder", "") or "").lower()
            self.active_decoder = requested_decoder if requested_decoder in ("ft8", "ft4", "jt65", "jt9", "wspr", "packet", "cwdecoder") else None
            if self.active_decoder:
                self.decoder_messages.clear()
            profile = str(preset.get("profile", ""))
            if not profile:
                raise RuntimeError("预设缺少 profile")
            if str(preset.get("mode", "")).lower() != "dmr":
                self.dmr_slots = {0: {}, 1: {}}
                self.dmr_slot_at = {0: 0.0, 1: 0.0}
                self.dmr_meta = {}
            profile_changed = profile != self.current_profile
            if profile_changed:
                self.decoder.reset()
                self.hd_decoder.reset()
                self.hd_resampler.reset()
                self.dsp_started = False
                self.pcm_encoder.flush()
                self.adpcm_encoder.flush()
                self.profile_config_event.clear()
                LOG.info("select profile %s", profile)
                await self._send_command({
                    "type": "selectprofile",
                    "params": {"profile": profile},
                })
                try:
                    await asyncio.wait_for(self.profile_config_event.wait(), timeout=0.9)
                    await asyncio.sleep(0.08)
                except asyncio.TimeoutError:
                    await asyncio.sleep(0.22)
                self.current_profile = profile
                self.current_center_frequency = int(self.config.get("center_freq") or 0)

            frequency = int(preset.get("freq") or 0)
            dynamic_center = bool(preset.get("dynamicCenter", False))
            center = frequency if dynamic_center else int(
                preset.get("centerFreq") or self.config.get("center_freq") or 0)
            if dynamic_center and (profile_changed or self.current_center_frequency != frequency):
                self.decoder.reset()
                self.hd_decoder.reset()
                self.hd_resampler.reset()
                self.dsp_started = False
                self.pcm_encoder.flush()
                self.adpcm_encoder.flush()
                await self._send_command({
                    "type": "setfrequency",
                    "params": {"frequency": frequency},
                })
                await asyncio.sleep(0.22)
                self.current_center_frequency = frequency
            elif not self.dsp_started:
                self.pcm_encoder.flush()
            offset = 0 if dynamic_center else (frequency - center if center else 0)
            params = {
                "offset_freq": offset,
                "mod": str(preset.get("mode", "usb")),
                "low_cut": int(preset.get("lowCut", 150)),
                "high_cut": int(preset.get("highCut", 2750)),
                "squelch_level": OWRX_SQUELCH_DISABLED_DB,
                "nr_enabled": self.nr_level > 0,
                "nr_threshold": [-12, -8, -4, 0, 4, 8, 12][self.nr_level - 1] if self.nr_level else 0,
                "dmr_filter": 3,
                "secondary_mod": False,
                "secondary_offset_freq": 0,
            }
            if self.active_decoder in ("ft8", "ft4", "jt65", "jt9", "wspr"):
                params.update({"mod": "usb", "low_cut": 0, "high_cut": 3000,
                               "squelch_level": OWRX_SQUELCH_DISABLED_DB,
                               "secondary_mod": self.active_decoder,
                               "secondary_offset_freq": 0})
            elif self.active_decoder == "cwdecoder":
                params.update({"mod": "usb", "low_cut": 700, "high_cut": 900,
                               "squelch_level": OWRX_SQUELCH_DISABLED_DB,
                               "secondary_mod": "cwdecoder",
                               "secondary_offset_freq": 800})
            elif self.active_decoder == "packet":
                params.update({"mod": "nfm", "low_cut": -6250, "high_cut": 6250,
                               "squelch_level": OWRX_SQUELCH_DISABLED_DB,
                               "secondary_mod": "packet",
                               "secondary_offset_freq": 0})
            await self._send_command({"type": "dspcontrol", "params": params})
            if not self.dsp_started:
                await self._send_command({"type": "dspcontrol", "action": "start"})
                self.dsp_started = True
            self.gate.reset()
            self.adpcm_encoder.flush()
            self.current_preset = dict(preset)
            save_saved_preset(self.current_preset)
            LOG.info("selected %s: profile=%s freq=%s mode=%s sql=%s",
                     preset.get("name"), profile, frequency, params["mod"], params["squelch_level"])
            await asyncio.sleep(0.04)

    @staticmethod
    def _default_squelch_db(frequency, mode):
        if 430000000 <= frequency <= 470000000:
            return -38.0
        if 136000000 <= frequency <= 174000000:
            return -45.0
        return -50.0

    @staticmethod
    def _resolve_profile(frequency, mode):
        if mode == "wfm" or (mode == "fm" and 87500000 <= frequency <= 108000000):
            if frequency < 95500000:
                return "rsp1|fm_low", 91500000
            if frequency < 101500000:
                return "rsp1|fm_bc", 98000000
            return "rsp1|fm_high", 104500000
        if 118000000 <= frequency < 123000000:
            return "rsp1|air", 120500000
        if 127000000 <= frequency < 135000000:
            return "rsp1|air_high", 131000000
        if 135000000 <= frequency < 141000000:
            return "rsp1|air_top", 136000000
        if 141000000 <= frequency < 150000000:
            return "rsp1|2m", 145100000
        if 155000000 <= frequency < 164000000:
            return "rsp1|marine", 159500000
        if 360000000 <= frequency < 367000000:
            return "rsp1|pdt", 363000000
        if 388000000 <= frequency < 397000000:
            return "rsp1|tetra392", 392500000
        if 400000000 <= frequency < 407000000:
            return "rsp1|sonde403", 403000000
        if 417600000 <= frequency < 419600000:
            return "rsp1|uhf418", 418600000
        if 421000000 <= frequency < 424000000:
            return "rsp1|uhf421wide", 421500000
        if 426000000 <= frequency < 428000000:
            return "rsp1|uhf427", 427000000
        if 428000000 <= frequency < 430000000:
            return "rsp1|uhf429", 429100000
        if 436000000 <= frequency < 441000000:
            return "rsp1|uhf_am5m", 438500000
        if 430000000 <= frequency < 436000000:
            return "rsp1|uhf433", 433920000
        if 441000000 <= frequency < 452000000:
            return "rsp1|uhf446", 446100000
        if 462000000 <= frequency < 471000000:
            return "rsp1|uhf466", 466000000
        if 1800000 <= frequency < 4400000:
            return "rsp1|am80", 3600000
        if 4400000 <= frequency < 5550000:
            return "rsp1|hf4", 4209000
        if 5550000 <= frequency < 6550000:
            return "rsp1|bc49m", 6050000
        if 6550000 <= frequency < 7550000:
            return "rsp1|40m", 7050000
        if 7550000 <= frequency < 8900000:
            return "rsp1|wfax79", 7900000
        if 8900000 <= frequency < 9920000:
            return "rsp1|hfdl89", 8900000
        if 9920000 <= frequency < 10350000:
            return "rsp1|bc31m", 9650000
        if 10350000 <= frequency < 13000000:
            return "rsp1|bc25m", 11850000
        if 13000000 <= frequency < 14770000:
            return "rsp1|20m", 14270000
        if 14770000 <= frequency < 16500000:
            return "rsp1|bc19m", 15400000
        if 16500000 <= frequency < 18500000:
            return "rsp1|am17", 18100000
        if 18500000 <= frequency < 20850000:
            return "rsp1|bc16m", 17600000
        if 20850000 <= frequency < 21900000:
            return "rsp1|15m", 21350000
        if 24000000 <= frequency < 25800000:
            return "rsp1|am12", 24930000
        if 27000000 <= frequency < 29100000:
            return "rsp1|ten_wide", 28400000
        if 29100000 <= frequency < 30100000:
            return "rsp1|10m", 29600000
        if 50000000 <= frequency < 54000000:
            return "rsp1|6m", 51000000
        return None, None

    async def tune_manual(self, frequency, mode_label, squelch_enabled):
        label = mode_label.upper()
        if label == "DMR" and not (136000000 <= frequency <= 174000000 or 420000000 <= frequency <= 470000000):
            raise ValueError("DMR 仅适用于 VHF/UHF")
        if label == "FM":
            openwebrx_mode = "wfm" if 87500000 <= frequency <= 108000000 else "nfm"
        elif label in ("CW", "LSB", "USB", "AM", "DMR"):
            openwebrx_mode = label.lower()
        else:
            raise ValueError("不支持的模式")
        profile, center = self._resolve_profile(frequency, label.lower())
        if profile is None:
            raise ValueError("该频率没有可用接收 profile")
        if openwebrx_mode == "lsb":
            low_cut, high_cut = -2750, -150
        elif openwebrx_mode == "usb":
            low_cut, high_cut = 150, 2750
        elif openwebrx_mode == "cw":
            low_cut, high_cut = 700, 900
        elif openwebrx_mode == "wfm":
            low_cut, high_cut = -75000, 75000
        else:
            low_cut, high_cut = -4000, 4000
        if openwebrx_mode == "wfm" or openwebrx_mode == "dmr" or not squelch_enabled:
            sql_mode, sql_db = "off", -150.0
        else:
            sql_mode = "auto"
            sql_db = self._default_squelch_db(frequency, openwebrx_mode)
        preset = {
            "id": "manual", "name": f"{frequency / 1000000:.3f} {label}",
            "shortName": f"{frequency / 1000000:.3f} {label}",
            "category": "manual", "categoryName": "手动",
            "description": "手动输入频率", "profile": profile,
            "freq": frequency, "mode": openwebrx_mode,
            "lowCut": low_cut, "highCut": high_cut,
            "squelchMode": sql_mode, "squelchDb": sql_db,
            "centerFreq": center,
        }
        await self.select_preset(preset)

    async def set_squelch(self, enabled):
        if not self.current_preset:
            raise RuntimeError("尚未选择频率")
        preset = dict(self.current_preset)
        if enabled:
            preset["squelchMode"] = "auto"
            preset["squelchDb"] = self._default_squelch_db(
                int(preset.get("freq", 0)), str(preset.get("mode", "")))
        else:
            preset["squelchMode"] = "off"
            preset["squelchDb"] = -150.0
        await self.select_preset(preset)

    async def set_dmr_decode(self, enabled):
        if enabled:
            if not self.current_preset:
                raise RuntimeError("尚未选择频率")
            frequency = int(self.current_preset.get("freq", 0))
            if not (136000000 <= frequency <= 174000000 or 420000000 <= frequency <= 470000000):
                raise ValueError("DMR 仅适用于 VHF/UHF")
            if str(self.current_preset.get("mode", "")).lower() != "dmr":
                self.pre_dmr_preset = dict(self.current_preset)
            preset = dict(self.current_preset)
            preset["mode"] = "dmr"
            preset["name"] = f"{frequency / 1000000:.3f} DMR"
            preset["shortName"] = preset["name"]
            preset["squelchMode"] = "off"
            preset["squelchDb"] = -150.0
            preset["lowCut"] = -4000
            preset["highCut"] = 4000
            self.dmr_slots = {0: {}, 1: {}}
            self.dmr_slot_at = {0: 0.0, 1: 0.0}
            await self.select_preset(preset)
        else:
            preset = self.pre_dmr_preset
            self.pre_dmr_preset = None
            if preset:
                await self.select_preset(dict(preset))
            elif self.current_preset and str(self.current_preset.get("mode", "")).lower() == "dmr":
                # DMR may have been selected directly from a DMR preset, in
                # which case there is no saved pre-DMR preset. Return to NFM
                # on the same frequency so the DMR decoder can be switched off.
                fallback = dict(self.current_preset)
                frequency = int(fallback.get("freq", 0))
                fallback["mode"] = "nfm"
                fallback["name"] = f"{frequency / 1000000:.3f} NFM"
                fallback["shortName"] = f"{frequency / 1000000:.3f}"
                fallback["squelchMode"] = "auto"
                fallback["squelchDb"] = self._default_squelch_db(frequency, "nfm")
                fallback["lowCut"] = -4000
                fallback["highCut"] = 4000
                await self.select_preset(fallback)
            self.dmr_slots = {0: {}, 1: {}}
            self.dmr_slot_at = {0: 0.0, 1: 0.0}
            self.dmr_meta = {}

    async def set_squelch_offset(self, offset_db):
        self.squelch_offset_db = max(-12.0, min(30.0, float(offset_db)))
        self.gate.set_offset(self.squelch_offset_db)

    async def set_nr(self, level):
        self.nr_level = max(0, min(7, int(level)))
        thresholds = [-12, -8, -4, 0, 4, 8, 12]
        await self._send_command({"type": "connectionproperties", "params": {
            "nr_enabled": self.nr_level > 0,
            "nr_threshold": thresholds[self.nr_level - 1] if self.nr_level else 0,
        }})

    async def set_tone_decode(self, enabled):
        self.tone_decode_enabled = bool(enabled)
        self.tone_decoder.reset()

    async def _send_command(self, payload):
        ws = self.ws
        if ws is None or ws.closed:
            raise RuntimeError("OpenWebRX WebSocket 已断开")
        await self._send_json(ws, payload)

    def spectrum_snapshot(self, include_data=True):
        if not self.spectrum_data or time.monotonic() - self.spectrum_at > 5.0:
            return None
        config = self.config or {}
        result = {
            "center": int(config.get("center_freq") or self.current_center_frequency or 0),
            "sampleRate": int(config.get("samp_rate") or 0),
            "fftSize": int(config.get("fft_size") or 16384),
            "compression": str(config.get("fft_compression") or "adpcm"),
        }
        if include_data:
            result["data"] = self.spectrum_data
        return result

    def add_spectrum_client(self):
        queue = asyncio.Queue(maxsize=4)
        self.spectrum_clients.add(queue)
        snapshot = self.spectrum_snapshot()
        if snapshot:
            meta = {k: v for k, v in snapshot.items() if k != "data"}
            try: queue.put_nowait((meta, snapshot["data"]))
            except Exception: pass
        return queue

    def remove_spectrum_client(self, queue):
        self.spectrum_clients.discard(queue)

    def state(self):
        preset = self.current_preset or {}
        return {
            "online": self.connected,
            "restoring": bool(self.current_preset and not self.dsp_started),
            "profile": self.current_profile,
            "presetId": preset.get("id", ""),
            "name": preset.get("name", ""),
            "freq": preset.get("freq"),
            "mode": preset.get("mode", ""),
            "squelchMode": preset.get("squelchMode", "off"),
            "squelchDb": preset.get("squelchDb", -150),
            "squelchOffsetDb": self.squelch_offset_db,
            "squelchOpen": (str(preset.get("squelchMode", "off")).lower() != "auto"
                             or self.gate.open),
            "signal": self.smeter,
            "digipeater": None,
            "lastError": self.last_error,
            "dmr": (self.dmr_meta if self.dmr_meta and time.monotonic() - self.dmr_meta_at <= 8.0 else {}),
            "dmrEnabled": str(preset.get("mode", "")).lower() == "dmr",
            "dmrSlots": {
                "0": self.dmr_slots[0] if time.monotonic() - self.dmr_slot_at[0] <= 8.0 else {},
                "1": self.dmr_slots[1] if time.monotonic() - self.dmr_slot_at[1] <= 8.0 else {},
            },
            "nrLevel": self.nr_level,
            "decoder": self.active_decoder or "",
            "decoderMessages": list(self.decoder_messages)[-80:],
            "tone": self.tone_decoder.snapshot(
                self.tone_decode_enabled,
                bool(self.current_preset
                     and str(self.current_preset.get("mode", "")).lower() == "nfm"
                     and (136000000 <= int(self.current_preset.get("freq", 0)) <= 174000000
                          or 400000000 <= int(self.current_preset.get("freq", 0)) <= 520000000))),
        }

def load_catalog():
    with PRESETS_FILE.open("r", encoding="utf-8") as handle:
        data = json.load(handle)
    if not isinstance(data, dict) or not isinstance(data.get("items"), list):
        raise RuntimeError("presets.json 格式不正确")
    return data


async def index(request):
    return web.json_response({
        "service": "arch-sdr-gateway",
        "ok": True,
        "presets": "/arch-sdr/api/presets",
        "state": "/arch-sdr/api/state",
        "adpcmStream": "/arch-sdr/stream.adpcm",
        "pcmStream": "/arch-sdr/stream.pcm",
        "stream": "/arch-sdr/stream.mp3",
    })


async def health(request):
    controller = request.app["controller"]
    state = controller.state()
    return web.json_response({
        "ok": bool(state.get("online")),
        "openwebrx": state.get("online"),
        "preset": state.get("presetId"),
        "error": state.get("lastError"),
    }, status=200 if state.get("online") else 503)


async def audio_health_api(request):
    controller = request.app["controller"]
    pcm = request.app["pcm_encoder"]
    state = controller.state()
    now = time.monotonic()
    last_real_at = float(getattr(pcm, "last_real_at", 0.0) or 0.0)
    last_age = None if last_real_at <= 0 else max(0.0, now - last_real_at)
    return web.json_response({
        "ok": True,
        "online": bool(state.get("online")),
        "presetId": state.get("presetId"),
        "mode": state.get("mode"),
        "squelchMode": state.get("squelchMode"),
        "lastError": state.get("lastError", ""),
        "realFrames": int(getattr(pcm, "real_frames", 0)),
        "silenceFrames": int(getattr(pcm, "silence_frames", 0)),
        "lastAudioAge": last_age,
        "clients": len(getattr(pcm, "clients", ())),
        "dspStarted": bool(getattr(controller, "dsp_started", False)),
        "connected": bool(getattr(controller, "connected", False)),
    })

async def presets_api(request):
    try:
        data = load_catalog()
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=500)
    data["adpcmStreamUrl"] = "/arch-sdr/stream.adpcm"
    data["pcmStreamUrl"] = "/arch-sdr/stream.pcm"
    data["streamUrl"] = "/arch-sdr/stream.mp3"
    data["ok"] = True
    return web.json_response(data, dumps=lambda obj: json.dumps(obj, ensure_ascii=False))


async def spectrum_api(request):
    snapshot = request.app["controller"].spectrum_snapshot()
    if snapshot is None:
        return web.Response(status=204)
    return web.Response(
        body=snapshot["data"],
        content_type="application/octet-stream",
        headers={
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "X-Center-Freq": str(snapshot["center"]),
            "X-Sample-Rate": str(snapshot["sampleRate"]),
            "X-FFT-Size": str(snapshot["fftSize"]),
            "X-FFT-Compression": snapshot["compression"],
        },
    )

async def spectrum_stream(request):
    controller = request.app["controller"]
    queue = controller.add_spectrum_client()
    response = web.StreamResponse(
        status=200,
        reason="OK",
        headers={
            "Content-Type": "application/octet-stream",
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "X-Accel-Buffering": "no",
        },
    )
    await response.prepare(request)
    try:
        while True:
            meta, data = await queue.get()
            header = json.dumps(meta, separators=(",", ":")).encode("utf-8")
            await response.write(struct.pack(">I", len(header)))
            await response.write(header)
            await response.write(struct.pack(">I", len(data)))
            await response.write(data)
    except (asyncio.CancelledError, ConnectionResetError, RuntimeError):
        pass
    finally:
        controller.remove_spectrum_client(queue)
    return response

async def decoder_api(request):
    if request.method == "POST":
        body = await request.json()
        enabled = bool(body.get("enabled", True))
        decoder = str(body.get("decoder", "") or "").lower()
        controller = request.app["controller"]
        controller.active_decoder = decoder if enabled and decoder else None
        controller.decoder_messages.clear()
        if controller.current_preset:
            await controller.select_preset(dict(controller.current_preset))
    return web.json_response(request.app["controller"].state())

async def state_api(request):
    controller = request.app["controller"]
    state = controller.state()
    if request.query.get("wait") == "1":
        initial_open = bool(state.get("squelchOpen", True))
        deadline = time.monotonic() + 8.0
        while not initial_open and time.monotonic() < deadline:
            await asyncio.sleep(0.10)
            state = controller.state()
            if state.get("squelchOpen", True):
                break
    return web.json_response({"ok": True, **state})


async def dmr_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    try:
        await request.app["controller"].set_dmr_decode(bool(body.get("enabled", False)))
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=400)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def nr_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    try:
        await request.app["controller"].set_nr(int(body.get("level", 0)))
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=503)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def tone_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    try:
        await request.app["controller"].set_tone_decode(bool(body.get("enabled", False)))
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=503)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def tune_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    try:
        frequency = int(body.get("freq", 0))
        mode = str(body.get("mode", "USB")).upper()
        squelch = bool(body.get("squelch", False))
        if frequency < 100000 or frequency > 2000000000:
            raise ValueError("频率超出范围")
        await request.app["controller"].tune_manual(frequency, mode, squelch)
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=400)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def squelch_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    try:
        if "enabled" in body:
            await request.app["controller"].set_squelch(bool(body.get("enabled", True)))
        if "offsetDb" in body:
            await request.app["controller"].set_squelch_offset(float(body.get("offsetDb", 0)))
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=503)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def select_api(request):
    try:
        body = await request.json()
    except Exception:
        return web.json_response({"ok": False, "error": "JSON 请求格式错误"}, status=400)
    preset_id = str(body.get("id", "")).strip()
    if not preset_id:
        return web.json_response({"ok": False, "error": "缺少预设 id"}, status=400)
    try:
        catalog = load_catalog()
    except Exception as exc:
        return web.json_response({"ok": False, "error": str(exc)}, status=500)
    preset = next((item for item in catalog.get("items", [])
                   if str(item.get("id", "")) == preset_id), None)
    if preset is None:
        return web.json_response({"ok": False, "error": "预设不存在"}, status=404)
    try:
        await request.app["controller"].select_preset(preset)
    except Exception as exc:
        LOG.warning("select %s failed: %s", preset_id, exc)
        return web.json_response({"ok": False, "error": str(exc)}, status=503)
    return web.json_response({"ok": True, **request.app["controller"].state()})


async def stream_mp3(request):
    encoder = request.app["encoder"]
    queue = encoder.add_client()
    response = web.StreamResponse(
        status=200,
        reason="OK",
        headers={
            "Content-Type": "audio/mpeg",
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "Pragma": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
            "icy-name": "ARCH-SDR",
            "icy-genre": "Scanner",
            "icy-br": "64",
        },
    )
    await response.prepare(request)
    try:
        while True:
            chunk = await queue.get()
            if chunk is None:
                break
            await response.write(chunk)
    except (asyncio.CancelledError, ConnectionResetError, RuntimeError):
        pass
    finally:
        encoder.remove_client(queue)
    return response


async def stream_pcm(request):
    encoder = request.app["pcm_encoder"]
    queue = encoder.add_client()
    response = web.StreamResponse(
        status=200,
        reason="OK",
        headers={
            "Content-Type": "audio/L16; rate=%d; channels=1" % PCM_RATE,
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "Pragma": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
            "X-Audio-Rate": str(PCM_RATE),
            "X-Audio-Channels": str(PCM_CHANNELS),
            "X-Audio-Format": "s16le",
            "icy-name": "ARCH-SDR PCM",
        },
    )
    await response.prepare(request)
    try:
        while True:
            chunk = await queue.get()
            if chunk is None:
                break
            await response.write(chunk)
    except (asyncio.CancelledError, ConnectionResetError, RuntimeError):
        pass
    finally:
        encoder.remove_client(queue)
    return response


async def stream_adpcm(request):
    encoder = request.app["adpcm_encoder"]
    queue = encoder.add_client()
    response = web.StreamResponse(
        status=200,
        reason="OK",
        headers={
            "Content-Type": "audio/adpcm",
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "Pragma": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
            "X-Audio-Rate": str(AUDIO_RATE),
            "X-Audio-Channels": "1",
            "X-Audio-Encoding": "ima-adpcm",
            "X-PCM-Format": "s16le",
            "icy-name": "ARCH-SDR ADPCM",
        },
    )
    await response.prepare(request)
    try:
        while True:
            chunk = await queue.get()
            if chunk is None:
                break
            await response.write(chunk)
    except (asyncio.CancelledError, ConnectionResetError, RuntimeError):
        pass
    finally:
        encoder.remove_client(queue)
    return response


async def on_shutdown(app):
    for key in ("encoder", "pcm_encoder", "adpcm_encoder"):
        encoder = app.get(key)
        if encoder:
            for queue in list(encoder.clients):
                try:
                    queue.put_nowait(None)
                except Exception:
                    pass


async def on_startup(app):
    logging.info("starting ARCH-SDR gateway")
    encoder = AudioEncoder()
    await encoder.start()
    pcm_encoder = PcmEncoder()
    await pcm_encoder.start()
    adpcm_encoder = AdpcmBroadcaster()
    await adpcm_encoder.start()
    controller = OwrxController(encoder, pcm_encoder, adpcm_encoder)
    app["encoder"] = encoder
    app["pcm_encoder"] = pcm_encoder
    app["adpcm_encoder"] = adpcm_encoder
    app["controller"] = controller
    app["controller_task"] = asyncio.create_task(controller.run(), name="owrx-controller")


async def on_cleanup(app):
    task = app.get("controller_task")
    if task:
        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass
    for key in ("encoder", "pcm_encoder", "adpcm_encoder"):
        encoder = app.get(key)
        if encoder:
            await encoder.stop()


def create_app():
    app = web.Application()
    app.router.add_get("/arch-sdr/", index)
    app.router.add_get("/arch-sdr/health", health)
    app.router.add_get("/arch-sdr/api/presets", presets_api)
    app.router.add_get("/arch-sdr/api/state", state_api)
    app.router.add_get("/arch-sdr/api/audio-health", audio_health_api)
    app.router.add_get("/arch-sdr/api/decoder", decoder_api)
    app.router.add_post("/arch-sdr/api/decoder", decoder_api)
    app.router.add_get("/arch-sdr/api/spectrum", spectrum_api)
    app.router.add_get("/arch-sdr/api/spectrum.stream", spectrum_stream)
    app.router.add_post("/arch-sdr/api/select", select_api)
    app.router.add_post("/arch-sdr/api/tune", tune_api)
    app.router.add_post("/arch-sdr/api/squelch", squelch_api)
    app.router.add_post("/arch-sdr/api/nr", nr_api)
    app.router.add_post("/arch-sdr/api/tone", tone_api)
    app.router.add_post("/arch-sdr/api/dmr", dmr_api)
    app.router.add_get("/arch-sdr/stream.adpcm", stream_adpcm)
    app.router.add_get("/arch-sdr/stream.pcm", stream_pcm)
    app.router.add_get("/arch-sdr/stream.mp3", stream_mp3)
    app.on_startup.append(on_startup)
    app.on_shutdown.append(on_shutdown)
    app.on_cleanup.append(on_cleanup)
    return app


def main():
    logging.info("presets=%s owrx=%s listen=%s:%s", PRESETS_FILE, OWRX_WS, LISTEN_HOST, LISTEN_PORT)
    web.run_app(create_app(), host=LISTEN_HOST, port=LISTEN_PORT, access_log=LOG)


if __name__ == "__main__":
    main()





