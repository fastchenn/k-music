#!/usr/bin/env python3
"""Generate deterministic, redistributable PCM probes; encode FLAC with FFmpeg."""
import argparse, hashlib, json, random, subprocess, wave
from pathlib import Path

def generate(output):
    output.mkdir(parents=True, exist_ok=True)
    manifest=[]
    for rate in (44100,48000,96000,192000):
        for bits in (16,24):
            name=f'pcm-{rate}-{bits}'
            rng=random.Random(rate+bits)
            limit=1 << (bits-1)
            # Include full-scale bounds, independent channels, low bits and random values.
            edges=[-limit,-limit+1,-32769,-257,-129,-2,-1,0,1,2,127,255,32767,limit-2,limit-1]
            edges=[v for v in edges if -limit <= v < limit]
            samples=[]
            for frame in range(8192):
                left=edges[frame] if frame < len(edges) else rng.randrange(-limit,limit)
                right=edges[-frame-1] if frame < len(edges) else rng.randrange(-limit,limit)
                samples.extend((left,right))
            raw=b''.join(v.to_bytes(bits//8,'little',signed=True) for v in samples)
            (output/(name+'.raw')).write_bytes(raw)
            with wave.open(str(output/(name+'.wav')),'wb') as w:
                w.setnchannels(2);w.setsampwidth(bits//8);w.setframerate(rate);w.writeframes(raw)
            subprocess.run(['ffmpeg','-v','error','-y','-i',str(output/(name+'.wav')),'-c:a','flac',str(output/(name+'.flac'))],check=True)
            # Independent host reference round-trip; Android JNI is tested separately.
            check=subprocess.check_output(['ffmpeg','-v','error','-i',str(output/(name+'.flac')),'-f',f's{bits}le','-c:a',f'pcm_s{bits}le','-'])
            if check != raw:raise RuntimeError('Reference FLAC round-trip differs: '+name)
            manifest.append(dict(name=name,rate=rate,bits=bits,channels=2,frames=8192,sha256=hashlib.sha256(raw).hexdigest()))
    (output/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
    print(f'{len(manifest)} deterministic WAV/FLAC pairs generated; host round-trips match')

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--output',type=Path,default=Path('app/src/androidTest/assets/pcm'))
    generate(p.parse_args().output)
