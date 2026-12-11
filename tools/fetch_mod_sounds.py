#!/usr/bin/env python3
"""
Openverse Audio + FFmpeg Sound Production Pipeline for The Secret Fire.

Searches https://api.openverse.org/v1/audio/ for CC0 or CC-BY licensed audio effects
and converts them via FFmpeg into Minecraft-compatible mono 44100 Hz Ogg Vorbis
(.ogg) assets under src/main/resources/assets/secretfire/sounds/.

If an Openverse query is unavailable, throttled, or returns no downloadable stream,
falls back cleanly to layered FFmpeg `lavfi` synthesis so every required mod sound
is guaranteed to be generated cleanly.
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

OPENVERSE_AUDIO_API = "https://api.openverse.org/v1/audio/"
USER_AGENT = "SecretFireMod-SoundPipeline/1.0 (Minecraft 26.1 Fabric)"

REPO_ROOT = Path(__file__).resolve().parent.parent
SOUNDS_DIR = REPO_ROOT / "src" / "main" / "resources" / "assets" / "secretfire" / "sounds"
SOUNDS_JSON_PATH = REPO_ROOT / "src" / "main" / "resources" / "assets" / "secretfire" / "sounds.json"


SOUND_SPECS: list[dict[str, Any]] = [
    {
        "name": "cosmic_hum",
        "skip_openverse": True,
        "loop_duration": 10.0,
        "loop_overlap": 2.0,
        # Seamless 10s crossfade-looped deep interstellar sub-bass harmonic drone (zero silence gaps)
        "lavfi_source": (
            "aevalsrc='0.28*sin(2*PI*55*t)"
            "+0.20*sin(2*PI*82.4*t+0.4*sin(2*PI*0.18*t))"
            "+0.12*sin(2*PI*110*t+0.25*sin(2*PI*0.31*t))"
            "+0.05*sin(2*PI*164.8*t)':s=44100:d=12.0,"
            "lowpass=f=360,highpass=f=34,aecho=0.8:0.75:180:0.45,volume=0.85"
        ),
    },
    {
        "name": "ember_whisper",
        "queries": [
            "hearth ember fire crackle soft",
            "campire embers warm crackle",
        ],
        "max_duration_sec": 4.0,
        "ffmpeg_post": "highpass=f=90,lowpass=f=1800,afade=t=in:st=0:d=0.12,afade=t=out:st=2.2:d=0.6,volume=0.55",
        # Warm glowing coal pulse + soft crystal undertone (zero wing-flap/bell spike)
        "lavfi_filter_complex": (
            "anoisesrc=d=2.4:c=pink:r=44100:a=0.18[n];"
            "aevalsrc='0.14*sin(2*PI*110*t)*exp(-1.1*t)+0.06*sin(2*PI*220*t)*exp(-1.6*t)':s=44100:d=2.4[tone];"
            "[n]highpass=f=180,lowpass=f=1450,tremolo=f=4.2:d=0.35[nc];"
            "[nc][tone]amix=inputs=2:normalize=0,aecho=0.7:0.6:95:0.35,afade=t=in:st=0:d=0.18,afade=t=out:st=1.7:d=0.7,volume=0.80[out]"
        ),
    },
    {
        "name": "tyrant_roar",
        "queries": [
            "volcano seismic rumble deep",
            "earthquake sub rumble growl",
        ],
        "max_duration_sec": 5.0,
        "ffmpeg_post": "lowpass=f=680,afade=t=in:st=0:d=0.08,afade=t=out:st=3.0:d=1.0,volume=0.75",
        # Deep volcanic earthquake rumble + molten basalt roar sweep
        "lavfi_filter_complex": (
            "anoisesrc=d=3.6:c=brown:r=44100:a=0.65[rumble];"
            "aevalsrc='0.34*sin(2*PI*(44-10*t/3.6)*t)*exp(-0.55*t)+0.18*sin(2*PI*66*t)*sin(2*PI*3.5*t)':s=44100:d=3.6[sub];"
            "[rumble]lowpass=f=320,highpass=f=28,afade=t=in:st=0:d=0.12,afade=t=out:st=2.2:d=1.4[rf];"
            "[rf][sub]amix=inputs=2:normalize=0,aecho=0.8:0.7:140:0.42,volume=0.95[out]"
        ),
    },
    {
        "name": "flame_whip",
        "queries": [
            "fire whoosh torch swing",
            "flame whip swoosh crack",
        ],
        "max_duration_sec": 2.0,
        "ffmpeg_post": "highpass=f=140,lowpass=f=4200,afade=t=in:st=0:d=0.02,afade=t=out:st=0.75:d=0.35,volume=0.68",
        # Crisp energetic flame-arc sweep with sharp crack tail (non-looping short impact)
        "lavfi_filter_complex": (
            "anoisesrc=d=1.1:c=pink:r=44100:a=0.55[air];"
            "aevalsrc='0.24*sin(2*PI*(240-130*t)*t)*exp(-3.4*t)':s=44100:d=1.1[snap];"
            "[air]bandpass=f=950:w=700,afade=t=in:st=0:d=0.03,afade=t=out:st=0.22:d=0.75[arc];"
            "[arc][snap]amix=inputs=2:normalize=0,aecho=0.6:0.45:65:0.25,volume=0.90[out]"
        ),
    },
    {
        "name": "ember_whisper_2",
        "skip_openverse": True,
        "lavfi_filter_complex": (
            "anoisesrc=d=2.4:c=pink:r=44100:a=0.16[n];"
            "aevalsrc='0.14*sin(2*PI*98*t)*exp(-1.1*t)+0.06*sin(2*PI*196*t)*exp(-1.5*t)':s=44100:d=2.4[tone];"
            "[n]highpass=f=180,lowpass=f=1320,tremolo=f=3.6:d=0.35[nc];"
            "[nc][tone]amix=inputs=2:normalize=0,aecho=0.7:0.6:105:0.35,afade=t=in:st=0:d=0.18,afade=t=out:st=1.7:d=0.7,volume=0.80[out]"
        ),
    },
    {
        "name": "ember_whisper_3",
        "skip_openverse": True,
        "lavfi_filter_complex": (
            "anoisesrc=d=2.4:c=pink:r=44100:a=0.16[n];"
            "aevalsrc='0.14*sin(2*PI*124*t)*exp(-1.15*t)+0.055*sin(2*PI*248*t)*exp(-1.65*t)':s=44100:d=2.4[tone];"
            "[n]highpass=f=190,lowpass=f=1420,tremolo=f=4.8:d=0.32[nc];"
            "[nc][tone]amix=inputs=2:normalize=0,aecho=0.7:0.6:88:0.35,afade=t=in:st=0:d=0.18,afade=t=out:st=1.7:d=0.7,volume=0.80[out]"
        ),
    },
    {
        "name": "meteor_rumble",
        "skip_openverse": True,
        "loop_duration": 8.0,
        "loop_overlap": 1.6,
        # Seamless 8s crossfade-looped deep seismic sub-bass & molten rock groan (zero wind/flap hiss, zero fade dip)
        "lavfi_source_complex": (
            "anoisesrc=d=9.6:c=brown:r=44100:a=0.52[rumble];"
            "aevalsrc='0.26*sin(2*PI*36*t)+0.18*sin(2*PI*54*t+0.35*sin(2*PI*0.25*t))+0.10*sin(2*PI*72*t)':s=44100:d=9.6[sub];"
            "[rumble]highpass=f=26,lowpass=f=185,tremolo=f=1.5:d=0.25[rf];"
            "[rf][sub]amix=inputs=2:normalize=0,aecho=0.75:0.65:130:0.35,volume=0.86"
        ),
    },
    {
        "name": "sky_tear",
        "skip_openverse": True,
        # Dimensional sky-fracture crack + warm golden celestial swell (zero bells/chimes/wind)
        "lavfi_filter_complex": (
            "anoisesrc=d=4.4:c=brown:r=44100:a=0.60[tear];"
            "aevalsrc='0.30*sin(2*PI*(160-95*min(t,0.8)/0.8)*t)*exp(-1.8*t)"
            "+(0.22*sin(2*PI*110*t)+0.15*sin(2*PI*165*t)+0.10*sin(2*PI*220*t))*min(t/0.45,1.0)*exp(-0.42*max(t-0.6,0))':s=44100:d=4.4[chord];"
            "[tear]highpass=f=45,lowpass=f=540,afade=t=in:st=0:d=0.04,afade=t=out:st=1.4:d=2.8[tf];"
            "[tf][chord]amix=inputs=2:normalize=0,aecho=0.8:0.7:160:0.42,afade=t=out:st=3.4:d=1.0,volume=0.88[out]"
        ),
    },
    {
        "name": "meteor_impact",
        "skip_openverse": True,
        # Heavy subterranean crater shockwave + deep basalt echo tail (zero wind/flap)
        "lavfi_filter_complex": (
            "anoisesrc=d=4.2:c=brown:r=44100:a=0.75[blast];"
            "aevalsrc='0.44*sin(2*PI*(84-58*min(t,0.55)/0.55)*t)*exp(-1.6*t)+0.22*sin(2*PI*38*t)*exp(-0.9*t)':s=44100:d=4.2[thump];"
            "[blast]highpass=f=24,lowpass=f=380,afade=t=in:st=0:d=0.015,afade=t=out:st=1.2:d=2.9[bf];"
            "[bf][thump]amix=inputs=2:normalize=0,aecho=0.85:0.75:190:0.45,afade=t=out:st=3.2:d=1.0,volume=0.92[out]"
        ),
    },
    {
        "name": "sanctuary_pulse",
        "skip_openverse": True,
        # Reverent hearth-awakening warm sub-harmonic swell (zero bells/chimes)
        "lavfi_filter_complex": (
            "anoisesrc=d=3.4:c=pink:r=44100:a=0.14[ember];"
            "aevalsrc='(0.26*sin(2*PI*55*t)+0.18*sin(2*PI*110*t)+0.09*sin(2*PI*164.8*t))*sin(PI*min(t/3.4,1.0))*exp(-0.35*t)':s=44100:d=3.4[swell];"
            "[ember]highpass=f=120,lowpass=f=880,afade=t=in:st=0:d=0.25,afade=t=out:st=2.0:d=1.4[ef];"
            "[ef][swell]amix=inputs=2:normalize=0,aecho=0.75:0.65:145:0.38,volume=0.88[out]"
        ),
    },
    {
        "name": "cosmic_void",
        "skip_openverse": True,
        "loop_duration": 14.0,
        "loop_overlap": 2.0,
        # Seamless 14s primordial void stillness drone (F1 + C2 + soft C3 warmth, zero wind/bells)
        "lavfi_source": (
            "aevalsrc='0.28*sin(2*PI*43.65*t)"
            "+0.20*sin(2*PI*65.41*t+0.35*sin(2*PI*0.09*t))"
            "+0.09*sin(2*PI*130.81*t+0.20*sin(2*PI*0.14*t))':s=44100:d=16.0,"
            "highpass=f=28,lowpass=f=240,aecho=0.8:0.75:210:0.42,volume=0.86"
        ),
    },
    {
        "name": "cosmic_spark",
        "skip_openverse": True,
        # 5.0s First Spark warm harmonic bloom (no bell/chime transients)
        "lavfi_filter_complex": (
            "anoisesrc=d=5.0:c=pink:r=44100:a=0.10[glow];"
            "aevalsrc='(0.24*sin(2*PI*87.31*t)+0.20*sin(2*PI*130.81*t)+0.14*sin(2*PI*174.61*t)"
            "+0.08*sin(2*PI*261.63*t))*min(t/0.65,1.0)*exp(-0.36*max(t-1.1,0))':s=44100:d=5.0[bloom];"
            "[glow]highpass=f=130,lowpass=f=760,afade=t=in:st=0:d=0.4,afade=t=out:st=2.8:d=2.2[gf];"
            "[gf][bloom]amix=inputs=2:normalize=0,aecho=0.8:0.7:170:0.42,afade=t=out:st=3.6:d=1.4,volume=0.90[out]"
        ),
    },
    {
        "name": "cosmic_cosmos",
        "skip_openverse": True,
        "loop_duration": 14.0,
        "loop_overlap": 2.0,
        # Seamless 14s solar-system & Earth-orbit warm chordal pad (A1 + E2 + A2 + E3 + B3)
        "lavfi_source": (
            "aevalsrc='(0.22*sin(2*PI*55.0*t)"
            "+0.18*sin(2*PI*82.41*t+0.25*sin(2*PI*0.11*t))"
            "+0.15*sin(2*PI*110.0*t)"
            "+0.10*sin(2*PI*164.81*t+0.20*sin(2*PI*0.17*t))"
            "+0.05*sin(2*PI*246.94*t))*(0.86+0.14*sin(2*PI*0.11*t))':s=44100:d=16.0,"
            "highpass=f=32,lowpass=f=520,aecho=0.85:0.75:220:0.45,volume=0.88"
        ),
    },
    {
        "name": "cosmic_reentry",
        "skip_openverse": True,
        # 6.2s warm atmospheric descent & hearth-return resolve (zero wind/flap)
        "lavfi_filter_complex": (
            "anoisesrc=d=6.2:c=brown:r=44100:a=0.22[warm];"
            "aevalsrc='(0.26*sin(2*PI*(110.0-55.0*min(t,4.8)/4.8)*t)"
            "+0.16*sin(2*PI*82.41*t)+0.10*sin(2*PI*164.81*t))*min(t/0.45,1.0)*exp(-0.28*max(t-1.6,0))':s=44100:d=6.2[glide];"
            "[warm]highpass=f=90,lowpass=f=640,afade=t=in:st=0:d=0.45,afade=t=out:st=4.2:d=2.0[wf];"
            "[wf][glide]amix=inputs=2:normalize=0,aecho=0.8:0.7:180:0.42,afade=t=out:st=4.4:d=1.8,volume=0.90[out]"
        ),
    },
]


def find_ffmpeg() -> str:
    found = shutil.which("ffmpeg")
    if found:
        return found
    candidate_roots = [
        Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft" / "WinGet" / "Packages",
        Path(os.environ.get("LOCALAPPDATA", "")) / "Microsoft" / "WinGet" / "Links",
        Path("C:/ffmpeg"),
        Path("C:/Program Files/ffmpeg"),
    ]
    for root in candidate_roots:
        if not root.exists():
            continue
        direct = root / "ffmpeg.exe"
        if direct.is_file():
            return str(direct)
        for match in root.rglob("ffmpeg.exe"):
            return str(match)
    raise FileNotFoundError("ffmpeg executable not found in PATH or standard installation paths.")


def openverse_search_and_download(query: str, tmp_dir: Path, idx: int) -> Path | None:
    params = urllib.parse.urlencode({
        "q": query,
        "license": "cc0,by",
        "page_size": "8",
    })
    url = f"{OPENVERSE_AUDIO_API}?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, ValueError) as exc:
        print(f"  [Openverse] API query failed ({exc})")
        return None

    results = data.get("results") or []
    for candidate in results:
        audio_url = candidate.get("url")
        license_code = (candidate.get("license") or "").lower()
        duration_ms = candidate.get("duration") or 0
        if not audio_url or license_code not in {"cc0", "by"}:
            continue
        if duration_ms and (duration_ms < 400 or duration_ms > 25000):
            continue

        ext = Path(urllib.parse.urlparse(audio_url).path).suffix or ".audio"
        dl_path = tmp_dir / f"openverse_{idx}{ext}"
        dl_req = urllib.request.Request(audio_url, headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(dl_req, timeout=15) as aresp:
                raw = aresp.read()
            if len(raw) < 1024:
                continue
            dl_path.write_bytes(raw)
            title = candidate.get("title") or "untitled"
            print(f"  [Openverse] Downloaded '{title}' ({license_code.upper()}, {len(raw)} bytes)")
            return dl_path
        except (urllib.error.URLError, TimeoutError, OSError):
            continue
    return None


def convert_to_minecraft_ogg(ffmpeg_exe: str, src_path: Path, out_path: Path, spec: dict[str, Any]) -> bool:
    max_dur = float(spec.get("max_duration_sec", 6.0))
    post_filter = spec.get("ffmpeg_post")
    cmd = [
        ffmpeg_exe, "-y",
        "-i", str(src_path),
        "-t", f"{max_dur:.2f}",
    ]
    if post_filter:
        cmd.extend(["-af", post_filter])
    cmd.extend([
        "-ac", "1",
        "-ar", "44100",
        "-c:a", "libvorbis",
        "-q:a", "4",
        str(out_path),
    ])
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    return proc.returncode == 0 and out_path.is_file() and out_path.stat().st_size > 1024


def synthesize_lavfi_ogg(ffmpeg_exe: str, out_path: Path, spec: dict[str, Any]) -> None:
    if "loop_duration" in spec:
        dur = float(spec["loop_duration"])
        ov = float(spec.get("loop_overlap", 2.0))
        total = dur + ov
        if "lavfi_source_complex" in spec:
            flt_complex = (
                f"{spec['lavfi_source_complex']}[src];"
                f"[src]asplit=2[a][b];"
                f"[a]atrim=start={ov:.3f}:end={total:.3f},asetpts=PTS-STARTPTS[body];"
                f"[b]atrim=start=0:end={ov:.3f},asetpts=PTS-STARTPTS[head];"
                f"[body][head]acrossfade=d={ov:.3f}:c1=qsin:c2=qsin[out]"
            )
        else:
            flt_complex = (
                f"{spec['lavfi_source']}[src];"
                f"[src]asplit=2[a][b];"
                f"[a]atrim=start={ov:.3f}:end={total:.3f},asetpts=PTS-STARTPTS[body];"
                f"[b]atrim=start=0:end={ov:.3f},asetpts=PTS-STARTPTS[head];"
                f"[body][head]acrossfade=d={ov:.3f}:c1=qsin:c2=qsin[out]"
            )
        cmd = [
            ffmpeg_exe, "-y",
            "-filter_complex", flt_complex,
            "-map", "[out]",
            "-ac", "1",
            "-ar", "44100",
            "-c:a", "libvorbis",
            "-q:a", "4",
            str(out_path),
        ]
    elif "lavfi_filter_complex" in spec:
        cmd = [
            ffmpeg_exe, "-y",
            "-filter_complex", spec["lavfi_filter_complex"],
            "-map", "[out]",
            "-ac", "1",
            "-ar", "44100",
            "-c:a", "libvorbis",
            "-q:a", "4",
            str(out_path),
        ]
    else:
        dur = float(spec.get("lavfi_duration", 6.0))
        expr = spec["lavfi_expr"]
        flt = spec["lavfi_filter"]
        cmd = [
            ffmpeg_exe, "-y",
            "-f", "lavfi",
            "-i", f"aevalsrc={expr}:s=44100:d={dur:.2f}",
            "-af", flt,
            "-ac", "1",
            "-ar", "44100",
            "-c:a", "libvorbis",
            "-q:a", "4",
            str(out_path),
        ]
    proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    if proc.returncode != 0 or not out_path.is_file():
        raise RuntimeError(f"FFmpeg synthesis failed for {out_path.name}:\n{proc.stderr}")


def ensure_sounds_json() -> None:
    payload = {
        "cosmic_hum": {
            "subtitle": "subtitles.secretfire.cosmic_hum",
            "sounds": [{"name": "secretfire:cosmic_hum", "stream": True}],
        },
        "ember_whisper": {
            "subtitle": "subtitles.secretfire.ember_whisper",
            "sounds": [
                {"name": "secretfire:ember_whisper"},
                {"name": "secretfire:ember_whisper_2"},
                {"name": "secretfire:ember_whisper_3"},
            ],
        },
        "tyrant_roar": {
            "subtitle": "subtitles.secretfire.tyrant_roar",
            "sounds": [{"name": "secretfire:tyrant_roar"}],
        },
        "flame_whip": {
            "subtitle": "subtitles.secretfire.flame_whip",
            "sounds": [{"name": "secretfire:flame_whip"}],
        },
        "meteor_rumble": {
            "subtitle": "subtitles.secretfire.meteor_rumble",
            "sounds": [{"name": "secretfire:meteor_rumble", "stream": True}],
        },
        "sky_tear": {
            "subtitle": "subtitles.secretfire.sky_tear",
            "sounds": [{"name": "secretfire:sky_tear"}],
        },
        "meteor_impact": {
            "subtitle": "subtitles.secretfire.meteor_impact",
            "sounds": [{"name": "secretfire:meteor_impact"}],
        },
        "sanctuary_pulse": {
            "subtitle": "subtitles.secretfire.sanctuary_pulse",
            "sounds": [{"name": "secretfire:sanctuary_pulse"}],
        },
        "cosmic_void": {
            "subtitle": "subtitles.secretfire.cosmic_void",
            "sounds": [{"name": "secretfire:cosmic_void", "stream": True}],
        },
        "cosmic_spark": {
            "subtitle": "subtitles.secretfire.cosmic_spark",
            "sounds": [{"name": "secretfire:cosmic_spark"}],
        },
        "cosmic_cosmos": {
            "subtitle": "subtitles.secretfire.cosmic_cosmos",
            "sounds": [{"name": "secretfire:cosmic_cosmos", "stream": True}],
        },
        "cosmic_reentry": {
            "subtitle": "subtitles.secretfire.cosmic_reentry",
            "sounds": [{"name": "secretfire:cosmic_reentry"}],
        },
    }
    SOUNDS_JSON_PATH.parent.mkdir(parents=True, exist_ok=True)
    SOUNDS_JSON_PATH.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description="Produce Secret Fire mod .ogg audio assets.")
    parser.add_argument("--force", action="store_true", help="Regenerate existing .ogg files.")
    args = parser.parse_args()

    ffmpeg_exe = find_ffmpeg()
    print(f"Using FFmpeg: {ffmpeg_exe}")
    SOUNDS_DIR.mkdir(parents=True, exist_ok=True)
    ensure_sounds_json()

    with tempfile.TemporaryDirectory(prefix="secretfire_audio_") as tmp:
        tmp_dir = Path(tmp)
        for i, spec in enumerate(SOUND_SPECS):
            name = spec["name"]
            out_path = SOUNDS_DIR / f"{name}.ogg"
            if out_path.is_file() and out_path.stat().st_size > 1024 and not args.force:
                print(f"[{i + 1}/{len(SOUND_SPECS)}] Keeping existing {name}.ogg ({out_path.stat().st_size} bytes)")
                continue

            print(f"[{i + 1}/{len(SOUND_SPECS)}] Producing {name}.ogg...")
            produced = False
            if not spec.get("skip_openverse", False):
                for q in spec.get("queries", []):
                    downloaded = openverse_search_and_download(q, tmp_dir, i)
                    if downloaded and convert_to_minecraft_ogg(ffmpeg_exe, downloaded, out_path, spec):
                        print(f"  [FFmpeg] Converted Openverse asset -> {out_path}")
                        produced = True
                        break
            if not produced:
                print(f"  [Synth] Synthesizing {name}.ogg locally via FFmpeg lavfi...")
                synthesize_lavfi_ogg(ffmpeg_exe, out_path, spec)
                print(f"  [FFmpeg lavfi] Generated {out_path} ({out_path.stat().st_size} bytes)")

    print("All Secret Fire audio assets generated cleanly.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
