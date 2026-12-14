"""Reference implementation of the phone face pipeline with LiteRT (numpy + PIL + ai_edge_litert Interpreter, XNNPACK CPU),
written so the Kotlin port can follow it line by line. All tensors are float32 NCHW, batch 1, unless noted. Each model's
inputs are given by position (index order of get_input_details, = the order listed in manifest.json). Files are relative
to --root (default: this folder). See manifest.json for shapes/dtypes and README.md for the walkthrough.

Inputs (both produced by existing app steps from the person's cut-out photo):
  canvas : 512x512 RGB "passport canvas" - the head cut-out on plain grey (222,223,226) with a simple neck and t-shirt
           (batch/passport.py canvas()).
  ref    : the tight face reference crop used for identity (batch/neck_gen.py ..._ref.png), any size, RGB.
Output: <out>_raw.png (512 RGB generation) and, unless --no-post, <out>.png (512 RGBA, transparent background, passport framing).

Usage: python litert_pipeline.py --canvas C.png --ref R.png --prompt woman --out result [--unet models/unet_dyn_int8.tflite] [--threads 4]
"""
import os, sys, json, time, argparse
import numpy as np
from ai_edge_litert.interpreter import Interpreter
from PIL import Image

ROOT = os.path.dirname(os.path.abspath(__file__))
CLIP_MEAN = np.array([0.48145466, 0.4578275, 0.40821073], np.float32)
CLIP_STD = np.array([0.26862954, 0.26130258, 0.27577711], np.float32)
DEFAULTS = dict(unet="models/unet_dyn_int8.tflite", image_encoder="models/image_encoder_dyn_int8.tflite",
                vae_encoder="models/vae_encoder.tflite", vae_decoder="models/vae_decoder.tflite", modnet="models/modnet.tflite")


class Model:
    """one LiteRT model; run(*inputs) takes/returns float32 arrays in the model's input/output index order"""
    def __init__(self, path, threads):
        self.it = Interpreter(model_path=path, num_threads=threads or os.cpu_count()); self.it.allocate_tensors()
        self.ins = sorted(self.it.get_input_details(), key=lambda d: d["index"])
        self.outs = self.it.get_output_details()

    def run(self, *xs):
        for d, x in zip(self.ins, xs): self.it.set_tensor(d["index"], np.ascontiguousarray(x, np.float32))
        self.it.invoke()
        return [self.it.get_tensor(d["index"]).copy() for d in self.outs]


def f16(root, rel, shape):
    """little-endian float16 file -> float32 array"""
    return np.fromfile(os.path.join(root, rel), dtype="<f2").astype(np.float32).reshape(shape)


class Pipeline:
    def __init__(self, root=ROOT, threads=0, **paths):
        self.root = root
        p = {**DEFAULTS, **{k: v for k, v in paths.items() if v}}
        mk = lambda k: Model(os.path.join(root, p[k]), threads)
        self.unet, self.enc, self.vae_e, self.vae_d = mk("unet"), mk("image_encoder"), mk("vae_encoder"), mk("vae_decoder")
        self.modnet_path = os.path.join(root, p["modnet"]); self.threads = threads
        self.sch = json.load(open(os.path.join(root, "assets/scheduler.json")))
        self.noise = {n: f16(root, f"assets/noise/{n}.f16", (1, 4, 64, 64))
                      for n in ["vae_eps", "init_noise"] + [f"step_noise_{i}" for i in range(1, 6)]}
        self.ip_uncond = f16(root, "assets/ip_uncond.f16", (1, 257, 768))
        self.times = {}

    # ---------- pre-processing ----------
    @staticmethod
    def clip_pixels(ref):
        """CLIPImageProcessor: shortest side -> 224 (bicubic), centre crop 224, /255, (x-mean)/std, HWC->CHW"""
        w, h = ref.size; s = 224 / min(w, h)
        im = ref.resize((max(224, round(w * s)), max(224, round(h * s))), Image.BICUBIC)
        l, t = (im.width - 224) // 2, (im.height - 224) // 2
        x = np.asarray(im.crop((l, t, l + 224, t + 224)), np.float32) / 255
        return ((x - CLIP_MEAN) / CLIP_STD).transpose(2, 0, 1)[None].astype(np.float32)

    @staticmethod
    def vae_pixels(canvas):
        """512x512 RGB -> [-1,1], HWC->CHW"""
        return (np.asarray(canvas.convert("RGB").resize((512, 512)), np.float32) / 127.5 - 1).transpose(2, 0, 1)[None]

    def _t(self, k, t0): self.times[k] = self.times.get(k, 0) + time.time() - t0

    # ---------- generation ----------
    def generate(self, canvas, ref, prompt="person"):
        S = self.sch; g = S["guidance_scale"]
        cond = f16(self.root, f"assets/prompts/{prompt}_cond.f16", (1, 77, 768))
        uncond = f16(self.root, f"assets/prompts/{prompt}_uncond.f16", (1, 77, 768))
        t0 = time.time(); ip = self.enc.run(self.clip_pixels(ref))[0]; self._t("image_encoder", t0)
        t0 = time.time(); mean, std = self.vae_e.run(self.vae_pixels(canvas)); self._t("vae_encoder", t0)
        x = S["vae_scaling_factor"] * (mean + std * self.noise["vae_eps"])                     # sample the latent distribution
        a = S["latent_alpha_cumprod"]
        x = np.sqrt(a) * x + np.sqrt(1 - a) * self.noise["init_noise"]                           # img2img: noise to t=859
        x = x.astype(np.float32)
        t0 = time.time()
        for st in S["steps"]:
            tt = np.array([st["timestep"]], np.float32)
            e_u = self.unet.run(x, tt, uncond, self.ip_uncond)[0]       # inputs: sample, timestep, text_embeds, ip_tokens
            e_c = self.unet.run(x, tt, cond, ip)[0]
            eps = e_u + g * (e_c - e_u)                                                         # classifier-free guidance
            a_t = st["alpha_cumprod"]
            x0 = (x - np.sqrt(1 - a_t) * eps) / np.sqrt(a_t)                                    # LCM step (epsilon prediction)
            d = st["c_out"] * x0 + st["c_skip"] * x
            if st["noise"] is None:
                x = d
            else:
                ap = st["alpha_cumprod_prev"]
                x = np.sqrt(ap) * d + np.sqrt(1 - ap) * self.noise[st["noise"]]
            x = x.astype(np.float32)
        self._t("unet", t0)
        t0 = time.time(); img = self.vae_d.run(x)[0][0]; self._t("vae_decoder", t0)   # [3,512,512] in [0,1]
        return Image.fromarray(np.round(img.transpose(1, 2, 0) * 255).astype(np.uint8))

    # ---------- post-processing: MODNet matting (3a+), edge colour fix, passport framing ----------
    def modnet(self, img):
        if not hasattr(self, "_mod"): self._mod = Model(self.modnet_path, self.threads)
        x = (np.asarray(img.resize((512, 512), Image.BILINEAR), np.float32) / 127.5 - 1).transpose(2, 0, 1)[None]
        return self._mod.run(x)[0][0, 0]                                       # [512,512] alpha in [0,1]


def post(img, alpha, person_mask, face_box, S=512, FRAC=0.52, TOP=0.05):
    """img: 512 RGB generation. alpha: MODNet output. person_mask: selfie-segmenter person probability (app side, 512x512).
    face_box: (x0,y0,x1,y1) of the face landmarks (app side: ML Kit). Returns the framed RGBA."""
    from scipy import ndimage
    I = np.asarray(img, np.float32); h, w, _ = I.shape
    # 3a+: drop faint alpha, gate by the (dilated, blurred) person mask, keep the largest blob
    gate = ndimage.gaussian_filter(ndimage.binary_dilation(person_mask > 0.5, iterations=6).astype(np.float32), 2)
    al = np.clip((alpha - 0.06) / 0.9, 0, 1) * gate
    lab, k = ndimage.label(al > 0.5)
    if k > 1:
        keep = lab == 1 + np.argmax(ndimage.sum(np.ones_like(al), lab, range(1, k + 1)))
        al = al * ndimage.binary_dilation(keep, iterations=3)
    # edge colour fix: un-mix a smooth background (quadratic fit to the top/side border) from semi-transparent pixels
    yy, xx = np.mgrid[0:h, 0:w] / np.array([h, w], np.float32)[:, None, None]
    Bm = np.zeros((h, w), bool); Bm[:8] = True; Bm[:int(h * .55), :8] = True; Bm[:int(h * .55), -8:] = True
    X = np.stack([np.ones_like(xx), xx, yy, xx * xx, yy * yy, xx * yy], -1).astype(np.float64)
    bg = (X @ np.linalg.lstsq(X[Bm], I[Bm].astype(np.float64), rcond=None)[0]).astype(np.float32)   # 6 coefficients per channel
    A = np.clip(al, 0.15, 1)[..., None]
    F = np.where(al[..., None] < 0.999, np.clip((I - (1 - A) * bg) / A, 0, 255), I)
    rgba = Image.fromarray(F.astype(np.uint8)).convert("RGBA"); rgba.putalpha(Image.fromarray((al * 255).astype(np.uint8)))
    # framing: face height = FRAC of the square, horizontally centred on the face, hair top at TOP of the square
    x0, y0, x1, y1 = face_box; k = FRAC * S / (y1 - y0); cx = (x0 + x1) / 2
    top = np.nonzero((al * 255 > 25).any(1))[0].min()
    tx = S / 2 - cx * k; ty = TOP * S - top * k
    return rgba.transform((S, S), Image.AFFINE, (1 / k, 0, -tx / k, 0, 1 / k, -ty / k), Image.BICUBIC)


def app_side(img):
    """stand-ins for what the app already has: selfie segmenter person mask and face-landmark box (MediaPipe here)."""
    sys.path.insert(0, os.path.expanduser("~/Developer/face-sd-test/batch"))
    cwd = os.getcwd(); os.chdir(os.path.expanduser("~/Developer/face-sd-test/batch"))
    import neck_gen as NG, mediapipe as mp
    os.chdir(cwd)
    I = np.ascontiguousarray(np.asarray(img, np.uint8))
    r = NG.seg.segment(mp.Image(image_format=mp.ImageFormat.SRGB, data=I))
    p = 1 - np.asarray(Image.fromarray(r.confidence_masks[0].numpy_view().squeeze().astype(np.float32)).resize(img.size, Image.BILINEAR))
    P = NG.L(img); (x0, y0), (x1, y1) = P.min(0), P.max(0)
    return p, (x0, y0, x1, y1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--canvas", required=True); ap.add_argument("--ref", required=True)
    ap.add_argument("--prompt", default="person"); ap.add_argument("--out", required=True)
    ap.add_argument("--root", default=ROOT); ap.add_argument("--threads", type=int, default=0)
    for k in DEFAULTS: ap.add_argument("--" + k)
    ap.add_argument("--no-post", action="store_true")
    a = ap.parse_args()
    pl = Pipeline(a.root, a.threads, **{k: getattr(a, k) for k in DEFAULTS})
    t = time.time(); raw = pl.generate(Image.open(a.canvas).convert("RGB"), Image.open(a.ref).convert("RGB"), a.prompt)
    print("generate", round(time.time() - t, 2), "s", {k: round(v, 2) for k, v in pl.times.items()})
    raw.save(a.out + "_raw.png")
    if not a.no_post:
        t = time.time(); al = pl.modnet(raw); pm, fb = app_side(raw)
        post(raw, al, pm, fb).save(a.out + ".png"); print("post", round(time.time() - t, 2), "s")
