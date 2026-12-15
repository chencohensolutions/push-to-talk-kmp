"""Calibration lists for the QNN w8a16 builds (compile_face.sh CALIB=...): raw float32 files, ONNX layout (NCHW; the
converter is run with --preserve_io layout), one line per sample with the graph's inputs in ONNX input order.
 unet          : 32 of the 144 captured UNet calls (12 runs x 6 steps x cond/uncond), spread over steps and runs
 image_encoder : the 16 calibration images
 vae_encoder   : the 4 passport canvases + 8 calibration-run canvases' variants (mirrored)
 vae_decoder   : final latents of the 12 calibration runs are not stored, so: the 4 VAE-encoded canvases' latents
                 (scaled) and the reference runs' last-step inputs
 modnet        : the 12 generated portraits (raw 512 images)
Usage: python make_calib.py"""
import os, sys, glob
import numpy as np
from PIL import Image, ImageOps
H = os.path.dirname(os.path.abspath(__file__)); O = os.path.expanduser("~/Developer/face-sd-test/onnx"); C = H + "/calib"
sys.path.insert(0, O)
import onnxruntime as ort
from ort_pipeline import Pipeline


def write(graph, rows, names):
    d = f"{C}/{graph}"; os.makedirs(d, exist_ok=True); lines = []
    for i, r in enumerate(rows):
        fs = []
        for n, a in zip(names, r):
            f = f"{graph}/{i:03d}_{n}.raw"; np.ascontiguousarray(a, np.float32).tofile(f"{C}/{f}"); fs.append(f)
        lines.append(" ".join(fs))
    open(f"{C}/{graph}.txt", "w").write("\n".join(lines) + "\n"); print(graph, len(rows))


u = np.load(O + "/work/calib_unet.npz")
idx = np.linspace(0, len(u["sample"]) - 1, 32).round().astype(int)
write("unet", [[u[k][i] for k in ("sample", "timestep", "text_embeds", "ip_tokens")] for i in idx],
      ["sample", "timestep", "text_embeds", "ip_tokens"])
e = np.load(O + "/work/calib_enc.npz")["pixel_values"]
write("image_encoder", [[x] for x in e], ["pixel_values"])
OUT = os.path.expanduser("~/Developer/face-sd-test/batch/out")
canv = [Image.open(f"{OUT}/passport_in_p{n}.png").convert("RGB") for n in (1, 2, 3, 4)]
canv += [ImageOps.mirror(c) for c in canv]
write("vae_encoder", [[Pipeline.vae_pixels(c)] for c in canv], ["image"])
venc = ort.InferenceSession(O + "/vae/vae_encoder.onnx", providers=["CPUExecutionProvider"])
lat = []
for c in canv:
    m, s = venc.run(None, {"image": Pipeline.vae_pixels(c)}); lat.append(0.18215 * m)
gens = sorted(glob.glob(O + "/work/calib_c*.png")) + [f"{O}/work/ref_p{n}.png" for n in (1, 2, 3, 4)]
for g in gens[:8]:
    m, s = venc.run(None, {"image": Pipeline.vae_pixels(Image.open(g).convert("RGB"))}); lat.append(0.18215 * m)
write("vae_decoder", [[x] for x in lat], ["latents"])
write("modnet", [[(np.asarray(Image.open(g).convert("RGB").resize((512, 512)), np.float32) / 127.5 - 1).transpose(2, 0, 1)[None]]
                 for g in gens], ["input"])
