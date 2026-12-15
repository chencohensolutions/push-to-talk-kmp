"""LiteRT CPU pipeline on p1..p4 vs today's slim int8 results and the ONNX build: raw 512 image pixel diff, per-part time.
Face-sim is added by sims.py (needs the torch/MediaPipe venv). Usage: venv-litert/bin/python verify_litert.py [threads] [tag unet.tflite image_encoder.tflite]"""
import sys, os, json, time
import numpy as np
from PIL import Image
H = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, H)
from litert_pipeline import Pipeline
OUT = os.path.expanduser("~/Developer/face-sd-test/batch/out"); O = os.path.expanduser("~/Developer/face-sd-test/onnx/work")
th = int(sys.argv[1]) if len(sys.argv) > 1 else 0
tag = sys.argv[2] if len(sys.argv) > 2 else "litert"
kw = dict(unet=sys.argv[3], image_encoder=sys.argv[4]) if len(sys.argv) > 4 else {}
t = time.time(); pl = Pipeline(H, th, **kw); load = time.time() - t
R = {"load_s": round(load, 1), "threads": th or os.cpu_count()}
for n in (1, 2, 3, 4):
    pl.times = {}; t = time.time()
    img = pl.generate(Image.open(f"{OUT}/passport_in_p{n}.png").convert("RGB"),
                      Image.open(f"{OUT}/neck_gen_k25_p{n}_ref.png").convert("RGB"), "person")
    el = time.time() - t; img.save(f"{H}/work/{tag}_p{n}.png")
    A = np.asarray(img, np.float32)
    d_today = float(np.abs(A - np.asarray(Image.open(f"{OUT}/slim/int8_nocn_p{n}.png").convert("RGB"), np.float32)).mean())
    d_onnx = float(np.abs(A - np.asarray(Image.open(f"{O}/wo8_p{n}.png").convert("RGB"), np.float32)).mean())
    al = pl.modnet(img); t2 = time.time(); al = pl.modnet(img); tm = time.time() - t2
    np.save(f"{H}/work/{tag}_alpha_p{n}.npy", al)
    R[n] = dict(diff_vs_today=round(d_today, 2), diff_vs_onnx=round(d_onnx, 2), time=round(el, 1),
                parts={k: round(v, 2) for k, v in pl.times.items()}, modnet_s=round(tm, 2))
    print(n, R[n], flush=True)
json.dump(R, open(f"{H}/work/verify_{tag}.json", "w"), indent=1)
