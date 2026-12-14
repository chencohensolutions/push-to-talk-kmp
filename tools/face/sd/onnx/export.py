"""Export the slim face pipeline to ONNX (opset 17, batch 1, fixed shapes, fp32 graphs = slim int8 weights dequantised).
 unet          : merged RV5.1/DisneyPixar UNet, LCM-LoRA fused, IP-Adapter full-face attention processors (scale 1.0) baked in.
                 in  sample [1,4,64,64] f32, timestep [1] f32, text_embeds [1,77,768] f32, ip_tokens [1,257,768] f32
                 out noise_pred [1,4,64,64] f32
 image_encoder : CLIP ViT-H/14 vision tower up to the penultimate layer (= hidden_states[-2]) + the IP-Adapter full-face projection.
                 in  pixel_values [1,3,224,224] f32 (CLIP-normalised)   out ip_tokens [1,257,768] f32
 vae_encoder   : in image [1,3,512,512] f32 in [-1,1]   out mean [1,4,64,64], std [1,4,64,64] (unscaled latent distribution)
 vae_decoder   : in latents [1,4,64,64] (scaled, i.e. x 0.18215 space)   out image [1,3,512,512] f32 in [0,1]
Usage: python export.py unet|image_encoder|vae|check  (any combination)"""
import sys, os
import numpy as np, torch
from torch import nn

H = os.path.dirname(os.path.abspath(__file__)); W = H + "/work"; FP = W + "/fp32"; os.makedirs(FP, exist_ok=True)
B = os.path.expanduser("~/Developer/face-sd-test/batch"); sys.path.insert(0, B)
M = os.path.expanduser("~/Developer/face-sd-test/slim")
SCALE = 0.18215
torch.set_grad_enabled(False)


def deq32(q):
    """int8 + fp16 scale (prep_weights.qint8) -> the fp16-rounded dequantised weights, as float32"""
    sd = {}
    for k, v in q.items():
        if k.endswith(".q"):
            b = k[:-2]; s = q[b + ".s"]
            sd[b] = (v.float() * s.float().view(-1, *[1] * (v.ndim - 1))).half().float()
        elif not k.endswith(".s"):
            sd[k] = v.float() if v.is_floating_point() else v
    return sd


def ip_dict(repo, fname):
    """IP-Adapter safetensors -> the {"image_proj": ..., "ip_adapter": ...} dict diffusers' load_ip_adapter takes"""
    from huggingface_hub import hf_hub_download
    from safetensors.torch import load_file
    sd = {"image_proj": {}, "ip_adapter": {}}
    for k, v in load_file(hf_hub_download(repo, fname)).items():
        a, rest = k.split(".", 1); sd[a][rest] = v
    return sd


def load_unet():
    from diffusers import UNet2DConditionModel, StableDiffusionImg2ImgPipeline, LCMScheduler
    from safetensors.torch import load_file
    unet = UNet2DConditionModel.from_pretrained(f"{M}/unet_fp16", torch_dtype=torch.float32)
    unet.load_state_dict(deq32(load_file(f"{M}/unet_int8.safetensors")))
    # load the IP-Adapter the same way the pipeline does (processors + projection), then keep the projection aside
    pipe = StableDiffusionImg2ImgPipeline(vae=None, text_encoder=None, tokenizer=None, unet=unet, scheduler=LCMScheduler(),
                                          safety_checker=None, feature_extractor=None, image_encoder=None,
                                          requires_safety_checker=False)
    pipe.load_ip_adapter(ip_dict("h94/IP-Adapter", "models/ip-adapter-full-face_sd15.safetensors"),
                         subfolder=None, weight_name=None, image_encoder_folder=None)
    pipe.set_ip_adapter_scale(1.0)
    unet = pipe.unet.float().eval()
    proj = unet.encoder_hid_proj.image_projection_layers[0]
    return unet, proj


class PassThrough(nn.Module):
    def forward(self, x): return x


class UNetIP(nn.Module):
    def __init__(self, unet):
        super().__init__(); self.unet = unet; unet.encoder_hid_proj = PassThrough()   # projection lives in the image-encoder graph

    def forward(self, sample, timestep, text_embeds, ip_tokens):
        return self.unet(sample, timestep, encoder_hidden_states=text_embeds,
                         added_cond_kwargs={"image_embeds": [ip_tokens[:, None]]}, return_dict=False)[0]


class ImageEncIP(nn.Module):
    def __init__(self, vision, proj):
        super().__init__(); self.v = vision; self.proj = proj
        self.v.vision_model.encoder.layers = self.v.vision_model.encoder.layers[:-1]   # last layer unused (hidden_states[-2])

    def forward(self, pixel_values):
        h = self.v.vision_model(pixel_values=pixel_values).last_hidden_state   # [1,257,1280]
        return self.proj(h)                                                                        # [1,257,768]


def load_image_encoder(proj):
    from transformers import CLIPVisionModelWithProjection
    from safetensors.torch import load_file
    enc = CLIPVisionModelWithProjection.from_pretrained(f"{M}/image_encoder_fp16", torch_dtype=torch.float32)
    enc.load_state_dict(deq32(load_file(f"{M}/image_encoder_int8.safetensors")))
    return ImageEncIP(enc.eval(), proj.float().eval()).eval()


class VaeEnc(nn.Module):
    def __init__(self, vae): super().__init__(); self.vae = vae

    def forward(self, image):
        h = self.vae.quant_conv(self.vae.encoder(image)) if self.vae.quant_conv is not None else self.vae.encoder(image)
        mean, logvar = torch.chunk(h, 2, dim=1)
        return mean, torch.exp(0.5 * torch.clamp(logvar, -30.0, 20.0))


class VaeDec(nn.Module):
    def __init__(self, vae): super().__init__(); self.vae = vae

    def forward(self, latents):
        z = latents / SCALE
        if self.vae.post_quant_conv is not None: z = self.vae.post_quant_conv(z)
        return (self.vae.decoder(z) / 2 + 0.5).clamp(0, 1)


def load_vae():
    from diffusers import AutoencoderKL
    return AutoencoderKL.from_pretrained(f"{M}/vae_fp16", torch_dtype=torch.float32).eval()


def export(model, args, path, inames, onames):
    import onnx, shutil, tempfile
    tmp = tempfile.mkdtemp(dir=W)                    # torch spills >2 GB weights into loose files: export there, re-save cleanly
    raw = tmp + "/m.onnx"
    torch.onnx.export(model, args, raw, input_names=inames, output_names=onames, opset_version=17,
                      do_constant_folding=True, dynamo=False)
    m = onnx.load(raw, load_external_data=True)
    big = sum(t.ByteSize() for t in m.graph.initializer) > 1.8e9
    onnx.save(m, path, save_as_external_data=big, all_tensors_to_one_file=True,
              location=os.path.basename(path) + ".data" if big else None, size_threshold=1024)
    shutil.rmtree(tmp)
    print("exported", path, flush=True)


def ex_unet():
    unet, proj = load_unet()
    m = UNetIP(unet).eval()
    a = (torch.randn(1, 4, 64, 64), torch.tensor([859.0]), torch.randn(1, 77, 768), torch.randn(1, 257, 768))
    d = FP + "/unet"; os.makedirs(d, exist_ok=True)
    export(m, a, d + "/unet.onnx", ["sample", "timestep", "text_embeds", "ip_tokens"], ["noise_pred"])


def ex_image_encoder():
    _, proj = load_unet()
    m = load_image_encoder(proj)
    d = FP + "/image_encoder"; os.makedirs(d, exist_ok=True)
    export(m, (torch.randn(1, 3, 224, 224),), d + "/image_encoder.onnx", ["pixel_values"], ["ip_tokens"])


def ex_vae():
    vae = load_vae()
    os.makedirs(FP + "/vae", exist_ok=True)
    export(VaeEnc(vae), (torch.randn(1, 3, 512, 512),), FP + "/vae/vae_encoder.onnx", ["image"], ["mean", "std"])
    export(VaeDec(vae), (torch.randn(1, 4, 64, 64),), FP + "/vae/vae_decoder.onnx", ["latents"], ["image"])


def check():
    """torch wrappers vs the captured MPS pipeline tensors, and ONNX (ORT CPU fp32) vs torch wrappers."""
    import onnxruntime as ort
    r = torch.load(W + "/ref_capture.pt")
    c = r[1]["cap"][0]
    unet, proj = load_unet(); m = UNetIP(unet).eval()
    for j in (0, 1):   # uncond, cond
        x = (c["sample"][j:j + 1], torch.tensor([c["t"]]), c["text"][j:j + 1], c["ip"][j:j + 1, 0])
        tq = m(*x)
        s = ort.InferenceSession(FP + "/unet/unet.onnx", providers=["CPUExecutionProvider"])
        o = s.run(None, {k: v.numpy() for k, v in zip(["sample", "timestep", "text_embeds", "ip_tokens"], x)})[0]
        print("unet", j, "torch32 vs mps16", float((tq - c["noise_pred"][j:j + 1]).abs().max()),
              "onnx vs torch32", float(np.abs(o - tq.numpy()).max()), "|ref|", float(tq.abs().max()))


if __name__ == "__main__":
    for a in sys.argv[1:]:
        {"unet": ex_unet, "image_encoder": ex_image_encoder, "vae": ex_vae, "check": check}[a]()
