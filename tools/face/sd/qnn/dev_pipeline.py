"""The whole face pipeline with every network on the S25's NPU (QNN context binaries via qnn-net-run over adb); the scheduler
maths runs here, exactly as ort_pipeline.py. Compares with the CPU ONNX result (onnx/work/wo8_p*.png) and today's slim int8
result: mean |pixel diff| and face-sim. Usage: python dev_pipeline.py"""
import sys, os, json, time
import numpy as np
from PIL import Image
H = os.path.dirname(os.path.abspath(__file__)); O = os.path.expanduser("~/Developer/face-sd-test/onnx")
B = os.path.expanduser("~/Developer/face-sd-test/batch")
sys.path.insert(0, H); sys.path.insert(0, O); sys.path.insert(0, B)
import qnn_dev as Q
from ort_pipeline import Pipeline, f16

S = json.load(open(O + "/assets/scheduler.json"))
NZ = {n: f16(O, f"assets/noise/{n}.f16", (1, 4, 64, 64)) for n in ["vae_eps", "init_noise"] + [f"step_noise_{i}" for i in range(1, 6)]}
IPU = f16(O, "assets/ip_uncond.f16", (1, 257, 768))
L = (1, 4, 64, 64)


def generate(canvas, ref, prompt="person"):
    T = {}
    cond = f16(O, f"assets/prompts/{prompt}_cond.f16", (1, 77, 768)); unc = f16(O, f"assets/prompts/{prompt}_uncond.f16", (1, 77, 768))
    (r,), T["image_encoder"], _ = Q.run("image_encoder", [{"pixel_values": Pipeline.clip_pixels(ref)}], ["ip_tokens"], [(1, 257, 768)])
    ip = r["ip_tokens"]
    (r,), T["vae_encoder"], _ = Q.run("vae_encoder", [{"image": Pipeline.vae_pixels(canvas)}], ["mean", "std"], [L, L])
    x = S["vae_scaling_factor"] * (r["mean"] + r["std"] * NZ["vae_eps"]); a = S["latent_alpha_cumprod"]
    x = (np.sqrt(a) * x + np.sqrt(1 - a) * NZ["init_noise"]).astype(np.float32)
    T["unet"] = 0
    for st in S["steps"]:
        tt = np.array([st["timestep"]], np.float32)
        (ru, rc), el, _ = Q.run("unet", [dict(sample=x, timestep=tt, text_embeds=unc, ip_tokens=IPU),
                                        dict(sample=x, timestep=tt, text_embeds=cond, ip_tokens=ip)], ["noise_pred"], [L])
        T["unet"] += el
        eps = ru["noise_pred"] + S["guidance_scale"] * (rc["noise_pred"] - ru["noise_pred"])
        a_t = st["alpha_cumprod"]; x0 = (x - np.sqrt(1 - a_t) * eps) / np.sqrt(a_t); d = st["c_out"] * x0 + st["c_skip"] * x
        x = d if st["noise"] is None else np.sqrt(st["alpha_cumprod_prev"]) * d + np.sqrt(1 - st["alpha_cumprod_prev"]) * NZ[st["noise"]]
        x = x.astype(np.float32)
    (r,), T["vae_decoder"], _ = Q.run("vae_decoder", [{"latents": x}], ["image"], [(1, 3, 512, 512)])
    img = Image.fromarray(np.round(np.clip(r["image"][0], 0, 1).transpose(1, 2, 0) * 255).astype(np.uint8))
    return img, {k: round(v, 2) for k, v in T.items()}


if __name__ == "__main__":
    os.chdir(B)
    import passport as PP
    from verify import sim_fn
    sim = sim_fn(); R = {}
    for n in (1, 2, 3, 4):
        img, T = generate(Image.open(f"{B}/out/passport_in_p{n}.png").convert("RGB"), PP.ref(n))
        img.save(f"{H}/npu_p{n}.png")
        A = np.asarray(img, np.float32)
        cpu = np.asarray(Image.open(f"{O}/work/wo8_p{n}.png").convert("RGB"), np.float32)
        today = Image.open(f"{B}/out/slim/int8_nocn_p{n}.png").convert("RGB")
        R[n] = dict(diff_vs_cpu_onnx=round(float(np.abs(A - cpu).mean()), 2),
                    diff_vs_today=round(float(np.abs(A - np.asarray(today, np.float32)).mean()), 2),
                    sim=round(sim(img, PP.ref(n)), 3), sim_cpu_onnx=round(sim(Image.open(f"{O}/work/wo8_p{n}.png").convert("RGB"), PP.ref(n)), 3),
                    sim_today=round(sim(today, PP.ref(n)), 3), wall_s_incl_load=T)
        print(n, R[n], flush=True)
    json.dump(R, open(H + "/npu_verify.json", "w"), indent=1)
