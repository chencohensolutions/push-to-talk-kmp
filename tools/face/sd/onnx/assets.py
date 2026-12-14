"""Small runtime assets for the phone pipeline (all little-endian, NCHW / row-major):
 prompts/<name>_cond.f16, prompts/<name>_uncond.f16 : CLIP text embeddings [1,77,768] float16 for the prompt / negative prompt
     names: man, woman, man_glasses, woman_glasses (generic), person (= the fixed prompt the slim int8 results used)
 ip_uncond.f16      : IP tokens of the all-zero image [1,257,768] float16 (the unconditional IP input for classifier-free guidance)
 noise/*.f16        : the 7 random tensors the fixed seed (3) produces, in draw order, [1,4,64,64] float16
 scheduler.json     : LCM timesteps and per-step coefficients for 6 steps at strength 0.9
Usage: python assets.py text|rest"""
import sys, os, json, math
import numpy as np, torch

H = os.path.dirname(os.path.abspath(__file__)); W = H + "/work"; A = H + "/assets"
B = os.path.expanduser("~/Developer/face-sd-test/batch"); sys.path.insert(0, B)
M = os.path.expanduser("~/Developer/face-sd-test/slim")
VARIANTS = {"man": ("a man", "hat, glasses, "), "woman": ("a woman", "hat, glasses, "),
            "man_glasses": ("a man wearing glasses", "hat, "), "woman_glasses": ("a woman wearing glasses", "hat, ")}


def f16(path, t):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    a = t.detach().float().cpu().numpy().astype("<f2"); a.tofile(path); return list(a.shape)


def text():
    sys.path.insert(0, os.path.dirname(H)); import prep_weights as PP
    from prep_weights import blend
    from diffusers import StableDiffusionPipeline
    from transformers import CLIPTextModel
    DT = torch.float16
    pipe = StableDiffusionPipeline.from_pretrained("Yntec/DisneyPixarCartoon768", torch_dtype=DT, safety_checker=None,
                                                   requires_safety_checker=False, variant="fp16", unet=None, vae=None)
    R = "SG161222/Realistic_Vision_V5.1_noVAE"
    blend(pipe.text_encoder, CLIPTextModel.from_pretrained(R, subfolder="text_encoder", torch_dtype=DT), 0.5)
    pipe.to("mps")
    meta = {}
    E = torch.load(f"{M}/prompt_embeds.pt")
    # sanity: re-encoding the fixed prompt must give the stored embeddings (proves the same text encoder + LoRA state)
    pe, ne = pipe.encode_prompt(PP.PROMPT.format("a person"), "mps", 1, True, PP.NEGP)
    print("re-encode fixed vs stored:", float((pe.cpu() - E["fixed"][0]).abs().max()), float((ne.cpu() - E["fixed"][1]).abs().max()))
    for name, (desc, xneg) in VARIANTS.items():
        pr, ng = PP.PROMPT.format(desc), xneg + PP.NEGP
        pe, ne = pipe.encode_prompt(pr, "mps", 1, True, ng)
        f16(f"{A}/prompts/{name}_cond.f16", pe); f16(f"{A}/prompts/{name}_uncond.f16", ne)
        meta[name] = dict(prompt=pr, negative=ng)
    f16(f"{A}/prompts/person_cond.f16", E["fixed"][0]); f16(f"{A}/prompts/person_uncond.f16", E["fixed"][1])
    meta["person"] = dict(prompt=PP.PROMPT.format("a person"), negative=PP.NEGP)
    json.dump(meta, open(f"{A}/prompts/prompts.json", "w"), indent=1)
    print("prompts saved")


def rest():
    from diffusers import LCMScheduler
    import export as EX
    r = torch.load(W + "/ref_capture.pt")
    names = ["vae_eps", "init_noise"] + [f"step_noise_{i}" for i in range(1, 6)]
    for nm, d in zip(names, r[1]["draws"]): f16(f"{A}/noise/{nm}.f16", d)
    _, proj = EX.load_unet(); enc = EX.load_image_encoder(proj)
    with torch.no_grad(): u = enc(torch.zeros(1, 3, 224, 224))
    f16(f"{A}/ip_uncond.f16", u)
    # scheduler
    sch = LCMScheduler.from_pretrained("Yntec/DisneyPixarCartoon768", subfolder="scheduler")
    steps = math.ceil(6 / 0.9)
    sch.set_timesteps(steps, strength=0.9)
    ts = [int(t) for t in sch.timesteps]
    ac = sch.alphas_cumprod.double()
    t0 = ts[0]
    run = ts[1:] if len(r[1]["cap"]) == len(ts) - 1 else ts        # the pipeline denoises from timesteps[1:] when it adds noise at ts[0]?
    run = [int(c["t"]) for c in r[1]["cap"]]
    lat_t = run[0]
    S = []
    for i, t in enumerate(run):
        prev = run[i + 1] if i + 1 < len(run) else None
        a_t = float(ac[t]); a_p = float(ac[prev]) if prev is not None else None
        c_skip, c_out = sch.get_scalings_for_boundary_condition_discrete(t)
        S.append(dict(timestep=t, alpha_cumprod=a_t, prev_timestep=prev, alpha_cumprod_prev=a_p, c_skip=float(c_skip),
                      c_out=float(c_out), noise=(f"step_noise_{i + 1}" if prev is not None else None)))
    J = dict(scheduler="LCMScheduler", train_timesteps=1000, beta_schedule="scaled_linear", beta_start=0.00085, beta_end=0.012,
             num_inference_steps=steps, strength=0.9, guidance_scale=1.5, ip_adapter_scale=1.0, vae_scaling_factor=EX.SCALE,
             latent_timestep=lat_t, latent_alpha_cumprod=float(ac[lat_t]), seed=3, steps=S,
             formulas={"init": "latents = 0.18215*(mean + std*vae_eps); latents = sqrt(a)*latents + sqrt(1-a)*init_noise  (a = latent_alpha_cumprod)",
                       "cfg": "eps = eps_uncond + guidance_scale*(eps_cond - eps_uncond)",
                       "step": "x0 = (x - sqrt(1-a_t)*eps)/sqrt(a_t); d = c_out*x0 + c_skip*x; "
                               "x = sqrt(a_prev)*d + sqrt(1-a_prev)*noise  (last step: x = d)"},
             scheduler_timesteps=ts)
    json.dump(J, open(f"{A}/scheduler.json", "w"), indent=1)
    print(json.dumps(J, indent=1)[:1500])


if __name__ == "__main__":
    sys.path.insert(0, H)
    for a in sys.argv[1:]: {"text": text, "rest": rest}[a]()
