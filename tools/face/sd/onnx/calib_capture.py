"""Calibration data for int8: UNet inputs from extra runs of the slim pipeline (MPS) with mixed canvases / identity refs / prompt
variants, plus a public test face (scikit-image 'astronaut', NASA public domain). Together with the 4 reference runs in
work/ref_capture.pt. Output: work/calib_unet.npz (sample, timestep, text_embeds, ip_tokens), work/calib_enc.npz (pixel_values)
Usage: python calib_capture.py"""
import sys, os, math
import numpy as np, torch
from PIL import Image, ImageOps
H = os.path.dirname(os.path.abspath(__file__)); W = H + "/work"
B = os.path.expanduser("~/Developer/face-sd-test/batch"); sys.path.insert(0, B); sys.path.insert(0, H)
import slim, passport as PP
from real_run import OUT, SEED, STEPS
from ort_pipeline import Pipeline, f16


def astronaut_ref():
    from skimage import data
    im = Image.fromarray(data.astronaut())
    return im.crop((150, 20, 330, 220)).resize((256, 284))   # tight-ish face crop


REFS = {n: PP.ref(n) for n in (1, 2, 3, 4)}
REFS["astro"] = astronaut_ref(); REFS["astro"].save(W + "/calib_astronaut_ref.png")
RUNS = [(2, 1, "man_glasses"), (1, 3, "woman"), (3, "astro", "woman"), (4, 2, "woman_glasses"),
        (1, "astro", "woman"), (2, 4, "woman"), (3, 1, "man"), (4, "astro", "woman_glasses")]   # (canvas, ref, prompt)

pipe = slim.build(True, False)
CAP = []; proj = {}
pipe.unet.encoder_hid_proj.register_forward_hook(lambda m, i, o: proj.__setitem__("ip", o[0].detach().float().cpu()))
pipe.unet.register_forward_pre_hook(lambda m, a, k: CAP.append(
    dict(sample=a[0].detach().float().cpu(), t=float(a[1]), text=k["encoder_hidden_states"].detach().float().cpu())), with_kwargs=True)
pipe.unet.register_forward_hook(lambda m, a, k, o: CAP[-1].__setitem__("ip", proj["ip"]), with_kwargs=True)
for c, r, p in RUNS:
    pe = torch.from_numpy(f16(H, f"assets/prompts/{p}_cond.f16", (1, 77, 768))).half()
    ne = torch.from_numpy(f16(H, f"assets/prompts/{p}_uncond.f16", (1, 77, 768))).half()
    img = pipe(prompt_embeds=pe.to("mps"), negative_prompt_embeds=ne.to("mps"), guidance_scale=1.5,
               generator=torch.Generator("cpu").manual_seed(SEED), ip_adapter_image=REFS[r],
               image=Image.open(f"{OUT}/passport_in_p{c}.png"), strength=0.9, num_inference_steps=math.ceil(STEPS / 0.9)).images[0]
    img.save(f"{W}/calib_c{c}_r{r}_{p}.png"); print(c, r, p, flush=True)
ref = torch.load(W + "/ref_capture.pt")
for n in ref: CAP += ref[n]["cap"]
D = {k: [] for k in ["sample", "timestep", "text_embeds", "ip_tokens"]}
for c in CAP:
    for j in (0, 1):
        D["sample"].append(c["sample"][j:j + 1].numpy()); D["timestep"].append(np.array([c["t"]], np.float32))
        D["text_embeds"].append(c["text"][j:j + 1].numpy()); D["ip_tokens"].append(c["ip"][j:j + 1, 0].numpy())
np.savez(W + "/calib_unet.npz", **{k: np.stack(v) for k, v in D.items()})
print("unet calib samples", len(D["sample"]))
# image encoder: refs, mirrored refs, slight crops, and the zero image (unconditional)
E = []
for k, im in REFS.items():
    for v in (im, ImageOps.mirror(im), im.crop((im.width // 16, im.height // 16, im.width * 15 // 16, im.height * 15 // 16))):
        E.append(Pipeline.clip_pixels(v))
E.append(np.zeros((1, 3, 224, 224), np.float32))
np.savez(W + "/calib_enc.npz", pixel_values=np.stack(E)); print("enc calib samples", len(E))
