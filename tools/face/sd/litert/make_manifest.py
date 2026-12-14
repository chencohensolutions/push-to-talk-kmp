"""manifest.json for the LiteRT set (this folder) and the QNN set (../qnn/out-SM8750/binary): every runtime file with bytes and
sha256; for each model its inputs/outputs (name, shape, dtype) in index order. Run with venv-litert.
Usage: python make_manifest.py litert|qnn"""
import os, sys, json, hashlib
import numpy as np

H = os.path.dirname(os.path.abspath(__file__)); Q = os.path.expanduser("~/Developer/face-sd-test/qnn")


def sha(p):
    h = hashlib.sha256()
    with open(p, "rb") as f:
        for b in iter(lambda: f.read(1 << 22), b""): h.update(b)
    return h.hexdigest()


def assets(root):
    out = []
    for rel in ["assets/scheduler.json", "assets/ip_uncond.f16", "assets/prompts/prompts.json"] + \
               sorted(f"assets/prompts/{f}" for f in os.listdir(root + "/assets/prompts") if f.endswith(".f16")) + \
               sorted(f"assets/noise/{f}" for f in os.listdir(root + "/assets/noise")):
        e = dict(file=rel, bytes=os.path.getsize(f"{root}/{rel}"), sha256=sha(f"{root}/{rel}"))
        if rel.endswith(".f16"):
            e["dtype"] = "float16 little-endian"
            e["shape"] = [1, 77, 768] if "prompts" in rel else [1, 257, 768] if "ip_uncond" in rel else [1, 4, 64, 64]
        out.append(e)
    return out


IO = {  # logical names, in the models' input/output index order (same for LiteRT and QNN)
    "unet": (["sample [1,4,64,64]", "timestep [1]", "text_embeds [1,77,768]", "ip_tokens [1,257,768]"], ["noise_pred [1,4,64,64]"]),
    "image_encoder": (["pixel_values [1,3,224,224]"], ["ip_tokens [1,257,768]"]),
    "vae_encoder": (["image [1,3,512,512]"], ["mean [1,4,64,64]", "std [1,4,64,64]"]),
    "vae_decoder": (["latents [1,4,64,64]"], ["image [1,3,512,512]"]),
    "modnet": (["input [1,3,512,512]"], ["output [1,1,512,512]"]),
}
NOTE_L = {
    "unet": "UNet (RV5.1/DisneyPixar 50/50 merge, LCM-LoRA fused, IP-Adapter full-face 1.0 baked in). Dynamic-range int8: int8 "
            "weights per channel, activations quantised at run time (XNNPACK).",
    "image_encoder": "CLIP ViT-H/14 to the penultimate layer + IP-Adapter full-face projection. Dynamic-range int8.",
    "vae_encoder": "SD VAE encoder, fp16 weights, float32 compute. Outputs the unscaled latent mean and std.",
    "vae_decoder": "SD VAE decoder, fp16 weights, float32 compute. Input: scaled latents. Output: RGB in [0,1].",
    "modnet": "MODNet portrait matting, float32.",
}
NOTE_Q = {
    "unet": "w8a16: 8-bit per-channel weights, 16-bit activations, calibrated on 32 UNet calls.",
    "image_encoder": "w8a16, calibrated on 16 identity crops.",
    "vae_encoder": "float16.", "vae_decoder": "float16.", "modnet": "float16.",
}


def litert():
    from ai_edge_litert.interpreter import Interpreter
    files = []
    for f in sorted(os.listdir(H + "/models")):
        p = f"{H}/models/{f}"; key = f.replace("_dyn_int8", "").replace(".tflite", "")
        it = Interpreter(model_path=p)
        ins = sorted(it.get_input_details(), key=lambda d: d["index"]); outs = it.get_output_details()
        io = lambda ds, names: [dict(name=n.split(" ")[0], tflite_name=d["name"], shape=[int(x) for x in d["shape"]],
                                     dtype=np.dtype(d["dtype"]).name) for d, n in zip(ds, names)]
        files.append(dict(file=f"models/{f}", bytes=os.path.getsize(p), sha256=sha(p), note=NOTE_L[key],
                          inputs=io(ins, IO[key][0]), outputs=io(outs, IO[key][1])))
        del it
    files += assets(H)
    m = dict(format="LiteRT (.tflite), CPU / XNNPACK; tested with ai-edge-litert 2.3.0 on macOS arm64. All model IO float32 NCHW.",
             reference="litert_pipeline.py", files=files, total_bytes=sum(e["bytes"] for e in files))
    json.dump(m, open(H + "/manifest.json", "w"), indent=1); show(m)


def qnn():
    B = Q + "/release"; files = []
    for f in sorted(x for x in os.listdir(B) if x.endswith(".bin")):
        key = f[:-4]; p = f"{B}/{f}"
        files.append(dict(file=f, bytes=os.path.getsize(p), sha256=sha(p), graph=key, note=NOTE_Q[key],
                          inputs=[dict(name=n.split(" ")[0], shape=json.loads(n.split(" ")[1]), dtype="float32") for n in IO[key][0]],
                          outputs=[dict(name=n.split(" ")[0], shape=json.loads(n.split(" ")[1]), dtype="float32") for n in IO[key][1]]))
    files += assets(B)
    m = dict(format="QNN HTP context binaries, Snapdragon 8 Elite (SM8750, Hexagon v79), QAIRT 2.40.0.251030 "
                    "(loads with the 2.40 and 2.52 runtimes). IO float32, NCHW (layout and datatype preserved). "
                    "Same assets and pipeline as the LiteRT set.", files=files, total_bytes=sum(e["bytes"] for e in files))
    json.dump(m, open(B + "/manifest.json", "w"), indent=1); show(m)


def show(m):
    for e in m["files"]: print(f'{e["bytes"]:>12,}  {e["sha256"][:16]}  {e["file"]}')
    print(f'{m["total_bytes"]:>12,}  total')


if __name__ == "__main__":
    {"litert": litert, "qnn": qnn}[sys.argv[1]]()
