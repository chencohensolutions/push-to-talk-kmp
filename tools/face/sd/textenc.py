"""The CLIP text encoder of the face pipeline (the 50/50 blend of DisneyPixarCartoon768's and Realistic Vision 5.1's, as
onnx/assets.py made the stored prompts), for the phone's prompt box. Input: the tokens' embeddings [1,77,768] float32 (the app looks them up
in token_embeds.f16); output: last_hidden_state [1,77,768] float32.
Usage: python textenc.py build      -> work/text_encoder.pt (blended fp16 weights) and the check against person_cond.f16
       python textenc.py onnx       -> work/text_encoder.onnx (for QAIRT)
       python textenc.py tflite     -> work/text_encoder_f32.tflite, work/text_encoder_dyn8.tflite (dynamic int8)
       python textenc.py calib      -> ../qnn/calib/text_encoder/*.raw + text_encoder.txt
       python textenc.py check F    -> a .tflite against torch on prompts"""
import sys, os, json
import numpy as np, torch
H = os.path.dirname(os.path.abspath(__file__)); W = H + "/work"; os.makedirs(W, exist_ok=True)
ROOT = os.path.expanduser("~/Developer/face-sd-test")
torch.set_grad_enabled(False)
PROMPTS = json.load(open(ROOT + "/litert/assets/prompts/prompts.json"))
TOK = None


def tok():
    global TOK
    if TOK is None:
        from transformers import CLIPTokenizer
        TOK = CLIPTokenizer.from_pretrained("Yntec/DisneyPixarCartoon768", subfolder="tokenizer")
    return TOK


def ids(text):
    return torch.tensor(tok()(text, padding="max_length", max_length=77, truncation=True).input_ids, dtype=torch.float32)[None]


class TE(torch.nn.Module):
    """from the tokens' embeddings (looked up by the app in token_embeds.f16, so the graph has no gather or cast) to the
    last hidden state; the causal mask a constant (QAIRT has no Trilu)"""
    def __init__(self, te):
        super().__init__(); self.te = te
        te.config._attn_implementation = "eager"
        self.register_buffer("mask", torch.triu(torch.full((77, 77), -1e4), 1)[None, None])
        self.register_buffer("pos", te.embeddings.position_embedding.weight.detach()[None, :77].clone())

    def forward(self, tokens):
        h = tokens + self.pos
        for layer in self.te.encoder.layers:
            h = layer(h, self.mask)
            h = h[0] if isinstance(h, tuple) else h
        return self.te.final_layer_norm(h)

    def embeds(self, ids):
        return self.te.embeddings.token_embedding.weight.detach().half().float()[ids.long()]


def load():
    from transformers import CLIPTextModel
    p = W + "/text_encoder.pt"
    te = CLIPTextModel.from_pretrained("Yntec/DisneyPixarCartoon768", subfolder="text_encoder", torch_dtype=torch.float16)
    if os.path.exists(p):
        te.load_state_dict(torch.load(p))
    else:
        r = CLIPTextModel.from_pretrained("SG161222/Realistic_Vision_V5.1_noVAE", subfolder="text_encoder", torch_dtype=torch.float16)
        sd, ss = te.state_dict(), r.state_dict()
        te.load_state_dict({k: ((0.5) * sd[k].float() + 0.5 * ss[k].float()).to(sd[k].dtype) for k in sd})
        torch.save(te.state_dict(), p)
    return TE(te.float().eval())


def stored(name):
    return np.fromfile(f"{ROOT}/litert/assets/prompts/{name}_cond.f16", dtype="<f2").astype(np.float32).reshape(1, 77, 768)


if __name__ == "__main__":
    cmd = sys.argv[1]
    if cmd == "build":
        m = load()
        for name in ["person", "man", "woman_glasses"]:
            got = m(m.embeds(ids(PROMPTS[name]["prompt"]))).numpy(); ref = stored(name)
            print(name, "vs stored: max abs", float(np.abs(got - ref).max()), "mean", float(np.abs(got - ref).mean()))
    elif cmd == "onnx":
        m = load()
        torch.onnx.export(m, (m.embeds(ids(PROMPTS["person"]["prompt"])),), W + "/text_encoder.onnx", input_names=["tokens"],
                          output_names=["last_hidden_state"], opset_version=17, do_constant_folding=True, dynamo=False)
        print("onnx", os.path.getsize(W + "/text_encoder.onnx"))
    elif cmd == "tflite":
        import litert_torch
        m = load(); out = W + "/text_encoder_f32.tflite"
        litert_torch.convert(m, (m.embeds(ids(PROMPTS["person"]["prompt"])),)).export(out)
        print("tflite", os.path.getsize(out))
        sys.path.insert(0, ROOT + "/litert")
        os.chdir(ROOT + "/litert")
        import convert as CV
        CV.W = W; CV.quant("text_encoder")
    elif cmd == "calib":
        M = load(); d = ROOT + "/qnn/calib/text_encoder"; os.makedirs(d, exist_ok=True)
        subjects = ["a person", "a man", "a woman", "a man wearing glasses", "a woman with long red hair", "an old man with a beard",
                    "a smiling girl", "a boy with curly hair", "pixar style", "anime style", "oil painting", "wearing a suit",
                    "blonde hair", "a pirate", "astronaut helmet", "a superhero costume", "cyberpunk neon", "watercolor",
                    "wearing a red hoodie", "a cat ears headband", "with sunglasses", "bald head", "a chef hat", "punk rock"]
        names = []
        for i, s in enumerate(subjects):
            t = PROMPTS["person"]["prompt"].replace("a person", s) if i % 2 == 0 else f"passport photo, head and shoulders portrait, {s}"
            M.embeds(ids(t)).numpy().astype(np.float32).tofile(f"{d}/{i:02d}.raw"); names.append(f"text_encoder/{i:02d}.raw")
        open(ROOT + "/qnn/calib/text_encoder.txt", "w").write("\n".join(names) + "\n")
        print(len(names), "calibration inputs")
    elif cmd == "table":
        # the token table for the app: [49408, 768] float16, little-endian
        m = load(); w = m.te.embeddings.token_embedding.weight.detach().half().numpy().astype("<f2")
        w.tofile(W + "/token_embeds.f16"); print("table", w.shape, os.path.getsize(W + "/token_embeds.f16"))
    elif cmd == "check":
        from ai_edge_litert.interpreter import Interpreter
        it = Interpreter(model_path=sys.argv[2], num_threads=8); it.allocate_tensors()
        m = load()
        for t in [PROMPTS["person"]["prompt"], "passport photo, head centered, a woman with long red hair, pixar style"]:
            x = m.embeds(ids(t)); it.set_tensor(it.get_input_details()[0]["index"], x.numpy()); it.invoke()
            g = it.get_tensor(it.get_output_details()[0]["index"]); r = m(x).numpy()
            cos = (g * r).sum(-1) / np.linalg.norm(g, axis=-1) / np.linalg.norm(r, axis=-1)
            print("max abs", float(np.abs(g - r).max()), "mean", float(np.abs(g - r).mean()), "min cos/token", float(cos.min()))
