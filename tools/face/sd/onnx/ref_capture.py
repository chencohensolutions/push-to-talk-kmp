"""Step 0: re-run today's slim int8 / fixed prompt / no-ControlNet pipeline (slim.build(True, False), MPS fp16) for p1..p4 and record
everything the ONNX port needs: every random tensor the seeded generator produced (in order), the scheduler timesteps, and the
UNet inputs at every step (for int8 calibration and graph checks). Output: work/ref_capture.pt and work/ref_p{n}.png
Usage: python ref_capture.py"""
import sys, os, math, importlib
import numpy as np, torch
from PIL import Image
B = os.path.expanduser("~/Developer/face-sd-test/batch")
sys.path.insert(0, B)
import slim, passport as PP
from real_run import OUT, SEED, STEPS, DESC

W = os.path.join(os.path.dirname(os.path.abspath(__file__)), "work"); os.makedirs(W, exist_ok=True)
import diffusers.utils.torch_utils as TU
_orig = TU.randn_tensor
DRAWS = []


def rec(*a, **k):
    t = _orig(*a, **k); DRAWS.append(t.detach().float().cpu().clone()); return t


for mod in ["diffusers.pipelines.stable_diffusion.pipeline_stable_diffusion_img2img", "diffusers.schedulers.scheduling_lcm",
            "diffusers.models.autoencoders.vae"]:
    m = importlib.import_module(mod)
    if hasattr(m, "randn_tensor"): m.randn_tensor = rec

pipe = slim.build(True, False)
E = torch.load(f"{slim.M}/prompt_embeds.pt"); pe, ne = E["fixed"]
CAP = []
unet = pipe.unet
proj_out = {}
unet.encoder_hid_proj.register_forward_hook(lambda m, i, o: proj_out.__setitem__("ip", [x.detach().float().cpu() for x in o]))


def pre(m, args, kwargs):
    CAP.append(dict(sample=args[0].detach().float().cpu(), t=float(args[1]), text=kwargs["encoder_hidden_states"].detach().float().cpu()))


def post(m, args, kwargs, out):
    CAP[-1]["ip"] = proj_out["ip"][0]; CAP[-1]["noise_pred"] = out[0].detach().float().cpu()


unet.register_forward_pre_hook(pre, with_kwargs=True)
unet.register_forward_hook(post, with_kwargs=True)
res = {}
for n in DESC:
    DRAWS.clear(); CAP.clear()
    g = torch.Generator("cpu").manual_seed(SEED)
    img = pipe(prompt_embeds=pe.to("mps"), negative_prompt_embeds=ne.to("mps"), guidance_scale=1.5, generator=g,
               ip_adapter_image=PP.ref(n), image=Image.open(f"{OUT}/passport_in_p{n}.png"), strength=0.9,
               num_inference_steps=math.ceil(STEPS / 0.9)).images[0]
    img.save(f"{W}/ref_p{n}.png")
    a = np.asarray(img, np.float32); b = np.asarray(Image.open(f"{OUT}/slim/int8_nocn_p{n}.png").convert("RGB"), np.float32)
    print(n, "draws", [tuple(d.shape) for d in DRAWS], "timesteps", pipe.scheduler.timesteps.tolist(),
          "diff vs saved int8_nocn", np.abs(a - b).mean(), flush=True)
    res[n] = dict(draws=list(DRAWS), cap=list(CAP), timesteps=pipe.scheduler.timesteps.tolist())
torch.save(res, f"{W}/ref_capture.pt")
print("saved")
